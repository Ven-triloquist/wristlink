package dev.wristlink.health

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.wristlink.WatchLink
import dev.wristlink.widget.Kind
import dev.wristlink.widget.Widgets
import java.time.LocalDate
import java.util.concurrent.Executors

/**
 * Pulls health data from the watch, the way the official app does (V3 0x0005 + 0x0004):
 *   0x0005 with "what I already have" per type, then per type:
 *   00 <type> <flag> <offset u16>  → exactly one reply (seen in all 3,892 requests in past logs)
 *   01 <type> <flag> 00 00         → "done with this type"
 * Offsets count today's records already received. The last byte of the "done" reply says
 * whether older days are still stored. Those are fetched one at a time with flag 0
 * (00 <type> 00 00 00, then 01 <type> 00 00 00) until the watch says none are left, as the
 * official app does. Leaving them there fills the watch's memory ("memory full").
 */
@SuppressLint("StaticFieldLeak")
object HealthSync {
    const val CMD_DATA = 0x0004
    const val CMD_START = 0x0005

    /** Order and flags as used by the official app. Types without an offset use flag 0. */
    private val ORDER = listOf(0x01, 0x02, 0x04, 0x06, 0x07, 0x08, 0x09, 0x0D, 0x0E, 0x0F, 0x10, 0x03)
    private val NO_OFFSET = setOf(0x04, 0x06, 0x07, 0x0D)
    /**
     * Workouts (04) never came back when asked with flag 0 and left out of the 0x0005 list, though the
     * watch did record walks. So they are listed in 0x0005 (offset 0) and asked with flag 1; if that gives
     * nothing, once more with flag 0. Sleep (07) does come back with flag 0, as in the first versions.
     */
    private val TRY_BOTH = setOf(0x04)
    private val FLAG0_ONLY = NO_OFFSET - TRY_BOTH
    private val SUMMARY = ORDER.filter { it !in FLAG0_ONLY }
    /** Flag used for the current type's "today" request, items seen for it, and whether flag 0 was tried. */
    private var flagNow = 1
    private var gotItems = 0
    private var triedFlag0 = false
    /** Types whose replies only make sense from midnight on (no start time in the reply). */
    private val FULL_DAY = setOf(HealthParser.NOISE)

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val queue = ArrayDeque<Int>()
    private var current = -1
    private var requestedOffset = 0
    private var stored = 0
    /** The watch answered at least one request of this sync. */
    private var answered = false
    /** True while fetching older days of [current] (flag 0). */
    private var history = false
    private var historyDays = 0
    private var pastDaysTotal = 0
    private const val MAX_HISTORY_DAYS = 45

    private val runningValue = androidx.compose.runtime.mutableStateOf(false)
    var running: Boolean
        get() = runningValue.value
        private set(v) { runningValue.value = v }

    private var startedAt = 0L
    /** Called once when this sync ends, whatever the outcome (for the background alarm). */
    private var onEnd: (() -> Unit)? = null
    private fun ended() { val f = onEnd; onEnd = null; f?.invoke(); Widgets.update(app) }

    /** Called after a sync finished and data was stored. */
    var onUpdated: (() -> Unit)? = null

    private fun prefs() = app.getSharedPreferences("health_sync", Context.MODE_PRIVATE)

    fun lastSync(ctx: Context): Long = ctx.getSharedPreferences("health_sync", Context.MODE_PRIVATE).getLong("last", 0)

    private fun offset(type: Int): Int {
        if (type in NO_OFFSET || type in FULL_DAY) return 0
        val p = prefs()
        return if (p.getLong("day_$type", -1) == LocalDate.now().toEpochDay()) p.getInt("off_$type", 0) else 0
    }

    fun start(ctx: Context, onEnd: (() -> Unit)? = null) {
        app = ctx.applicationContext
        if (running) { onEnd?.invoke(); return }
        if (WatchLink.state != WatchLink.State.CONNECTED) { WatchLink.log("Health sync skipped: watch not connected"); onEnd?.invoke(); return }
        running = true
        this.onEnd = onEnd
        startedAt = SystemClock.elapsedRealtime()
        stored = 0
        answered = false
        pastDaysTotal = 0
        queue.clear(); queue.addAll(ORDER)
        WatchLink.log("Health sync started")
        Widgets.update(app, Kind.WATCH)
        WatchLink.checkClock()
        // 32 slots of (type, offset u32); unused slots stay zero.
        val summary = ByteArray(160)
        SUMMARY.forEachIndexed { i, t ->
            val o = offset(t)
            summary[5 * i] = t.toByte()
            summary[5 * i + 1] = (o and 0xFF).toByte()
            summary[5 * i + 2] = (o shr 8).toByte()
        }
        WatchLink.sendV3(CMD_START, summary, "health sync")
        armTimeout()
    }

    /** V3 replies routed here by WatchLink. */
    fun onReply(cmd: Int, p: ByteArray) {
        if (!running) return
        when {
            cmd == CMD_START -> if (current == -1) next()
            // A late answer for a type already skipped must not move the current one along.
            cmd == CMD_DATA && p.size > 1 && p[1].toInt() and 0xFF != current -> Unit
            cmd == CMD_DATA && p.isNotEmpty() && p[0] == 0.toByte() -> onData(p)
            cmd == CMD_DATA && p.isNotEmpty() && p[0] == 1.toByte() -> onDone(p)
        }
    }

    /** The watch confirmed "done"; its last byte is 1 while older days are still stored. */
    private fun onDone(p: ByteArray) {
        val more = p.size >= 6 && p[1].toInt() and 0xFF == current && p.last() == 1.toByte()
        when {
            !more && current in TRY_BOTH && !history && gotItems == 0 && !triedFlag0 -> {
                triedFlag0 = true
                flagNow = 0
                WatchLink.log("Health sync: type %02x gave nothing with flag 1, asking with flag 0".format(current))
                WatchLink.sendV3(CMD_DATA, byteArrayOf(0, current.toByte(), 0, 0, 0), "health %02x flag 0".format(current))
                armTimeout()
            }
            !more -> next()
            historyDays >= MAX_HISTORY_DAYS -> {
                WatchLink.log("Health sync: type %02x still has older days after $historyDays, next sync continues".format(current))
                next()
            }
            else -> {
                history = true
                historyDays++
                pastDaysTotal++
                requestedOffset = 0
                WatchLink.sendV3(CMD_DATA, byteArrayOf(0, current.toByte(), 0, 0, 0), "health %02x older day".format(current))
                armTimeout()
            }
        }
    }

    private fun next() {
        if (history && historyDays > 0) WatchLink.log("Health sync: type %02x, fetched $historyDays older day(s)".format(current))
        history = false
        historyDays = 0
        val t = queue.removeFirstOrNull() ?: return finish()
        current = t
        requestedOffset = offset(t)
        val flag = if (t in FLAG0_ONLY) 0 else 1
        flagNow = flag
        gotItems = 0
        triedFlag0 = false
        WatchLink.sendV3(CMD_DATA, byteArrayOf(0, t.toByte(), flag.toByte(), (requestedOffset and 0xFF).toByte(), (requestedOffset shr 8).toByte()), "health %02x".format(t))
        armTimeout()
    }

    private fun onData(p: ByteArray) {
        answered = true
        if ((current in TRY_BOTH || current == HealthParser.SLEEP) && p.size >= 7 && p[1].toInt() and 0xFF == current) {
            val n = (p[5].toInt() and 0xFF) or ((p[6].toInt() and 0xFF) shl 8)
            // Workouts come with a count of 0 and the data length in bytes 9-12 instead.
            val bytes = if (p.size >= 13) (p[9].toInt() and 0xFF) or ((p[10].toInt() and 0xFF) shl 8) or
                ((p[11].toInt() and 0xFF) shl 16) or ((p[12].toInt() and 0xFF) shl 24) else 0
            gotItems += maxOf(n, if (bytes > 0) 1 else 0)
            WatchLink.log("Health sync: type %02x with flag %d: %d record(s), %d bytes%s".format(current, flagNow, n, bytes, if (history) ", older day" else ""))
        }
        if (current == WatchWorkouts.TYPE) return onWorkout(p)
        val r = HealthParser.parse(p)
        if (r != null && r.type == current) {
            // Remember how far today's records go (once they are stored), so the next sync only gets new ones.
            val type = current
            val newOffset = if (!history && type !in NO_OFFSET && r.day == LocalDate.now())
                (if (type == HealthParser.STEPS) r.count else requestedOffset + r.count) else null
            storeThenAck {
                HealthDb.get(app).store(r).also {
                    if (newOffset != null) prefs().edit().putInt("off_$type", newOffset).putLong("day_$type", r.day!!.toEpochDay()).apply()
                }
            }
        } else ack()
    }

    /** One finished workout from the watch; empty replies (no workouts stored) are skipped. */
    private fun onWorkout(p: ByteArray) {
        val w = WatchWorkouts.parse(p)
        if (w != null) {
            WatchLink.log("Watch workout: type %d, %d min, %d steps, %d kcal, %d m, HR %d/%d".format(
                w.sport, w.seconds / 60, w.steps, w.kcal, w.distanceM, w.avgHr, w.maxHr))
            storeThenAck { HealthDb.get(app).addWorkout(w); 1 }
            return
        }
        if (p.size >= 15 && p[14] != 0.toByte()) {
            // A record in a layout WristLink doesn't decode yet: keep its head in the log to add it.
            WatchLink.log("Watch workout in an unknown layout, head: " + p.copyOfRange(0, minOf(p.size, 110)).joinToString(" ") { "%02x".format(it) })
        }
        ack()
    }

    /** The watch may delete its copy after "done", so that only goes out once the data is stored. */
    private fun storeThenAck(store: () -> Int) {
        val t = current
        armTimeout()
        io.execute {
            // Not stored (phone full): no "done", so the watch keeps its copy for the next sync.
            val rows = try { store() } catch (e: Exception) { WatchLink.log("Health sync: couldn't store type %02x: ${e.message}".format(t)); null }
            main.post { stored += rows ?: 0; if (running && current == t) { if (rows != null) ack() else next() } }
        }
    }

    private fun ack() {
        val flag = if (history) 0 else flagNow
        WatchLink.sendV3(CMD_DATA, byteArrayOf(1, current.toByte(), flag.toByte(), 0, 0), "health %02x done".format(current))
        armTimeout()
    }

    private fun armTimeout() {
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, 8_000)
    }

    private val timeout = Runnable {
        WatchLink.log("Health sync: no answer for type %02x, skipping".format(current))
        next()
    }

    private fun finish() {
        main.removeCallbacks(timeout)
        running = false
        current = -1
        val took = (SystemClock.elapsedRealtime() - startedAt) / 1000f
        io.execute {
            try { Energy.update(app) } catch (e: Exception) { WatchLink.log("Energy level failed: ${e.message}") }
            try { HealthAlerts.check(app) } catch (e: Exception) { WatchLink.log("Health alert check failed: ${e.message}") }
            Backup.autoIfDue(app)
            main.post {
                if (answered) prefs().edit().putLong("last", System.currentTimeMillis()).apply()
                val past = if (pastDaysTotal > 0) ", $pastDaysTotal older day(s) fetched" else ""
                WatchLink.log((if (answered) "Health sync done" else "Health sync failed, no answers") + " ($stored records$past) in %.1f s".format(took))
                onUpdated?.invoke()
                ended()
            }
        }
    }

    fun cancel() {
        if (!running) return
        main.removeCallbacks(timeout)
        queue.clear()
        current = -1
        history = false
        historyDays = 0
        running = false
        ended()
    }
}
