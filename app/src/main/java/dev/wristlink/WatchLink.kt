package dev.wristlink

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import dev.wristlink.health.HealthSync
import dev.wristlink.widget.Kind
import dev.wristlink.widget.Widgets
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * App-wide link to the watch, shared by the screen, the background service and the
 * notification listener. Keeps a log, tracks state and reconnects when asked to.
 * All state changes happen on the main thread. Fields the screens show are Compose state,
 * so every screen that reads them redraws when they change.
 */
@SuppressLint("StaticFieldLeak", "MissingPermission")
object WatchLink {
    enum class State { DISCONNECTED, CONNECTING, CONNECTED }

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private var conn: WatchConnection? = null
    private val listeners = mutableSetOf<() -> Unit>()
    private val lines = ArrayDeque<String>()
    private val fmt = DateTimeFormatter.ofPattern("HH:mm:ss")
    private var retryMs = RETRY_MIN
    private var reconnecting = false
    private var v3Buffer: ByteArray? = null

    private val stateValue = mutableStateOf(State.DISCONNECTED)
    var state: State
        get() = stateValue.value
        private set(v) { stateValue.value = v }

    private val batteryValue = mutableStateOf<Int?>(null)
    var battery: Int?
        get() = batteryValue.value
        private set(v) {
            val new = batteryValue.value != v
            batteryValue.value = v
            if (new && ::app.isInitialized) Widgets.update(app, Kind.WATCH)
        }

    /** Notification icon IDs (IDO notify_type) the watch reported, in the watch's order. */
    private val iconsValue = mutableStateOf<List<Int>>(emptyList())
    var icons: List<Int>
        get() = iconsValue.value
        private set(v) { iconsValue.value = v }

    /** Icon IDs the watch listed but has no picture for. */
    private val missingValue = mutableStateOf<Set<Int>>(emptySet())
    var missingIcons: Set<Int>
        get() = missingValue.value
        private set(v) { missingValue.value = v }

    /** Raise-to-wake setting as last read from the watch; null until read. */
    private val raiseValue = mutableStateOf<Ido.RaiseWake?>(null)
    var raiseWake: Ido.RaiseWake?
        get() = raiseValue.value
        private set(v) { raiseValue.value = v }

    /** Automatic workout detection switches (9 bytes, aa = on) as last read; null until read. */
    private val autoSportValue = mutableStateOf<ByteArray?>(null)
    var autoSport: ByteArray?
        get() = autoSportValue.value
        private set(v) { autoSportValue.value = v }

    /** The watch's 10 alarm slots as last read; null until read. */
    private val alarmsValue = mutableStateOf<List<IdoV3.Alarm>?>(null)
    var alarms: List<IdoV3.Alarm>?
        get() = alarmsValue.value
        private set(v) { alarmsValue.value = v }

    fun readAlarms() = main.post { conn?.sendV3(IdoV3.CMD_ALARMS_GET, byteArrayOf(0), "read alarms") }

    /** Writes all 10 slots, then reads them back. */
    fun saveAlarms(list: List<IdoV3.Alarm>) = main.post {
        if (conn == null || state != State.CONNECTED) { log("Alarms not saved: watch not connected"); return@post }
        alarms = list
        conn?.sendV3(IdoV3.CMD_ALARMS_SET, IdoV3.alarmsPayload(list), "alarms")
        main.postDelayed({ conn?.sendV3(IdoV3.CMD_ALARMS_GET, byteArrayOf(0), "read alarms") }, 600)
    }

    /** Watch pages (tiles) as last read; null until read. */
    private val pagesValue = mutableStateOf<Ido.Pages?>(null)
    var pages: Ido.Pages?
        get() = pagesValue.value
        private set(v) { pagesValue.value = v }

    fun readPages() = main.post { conn?.send(Ido.getPages(), "read watch pages") }

    fun savePages(shownIds: List<Int>, all: List<Int>) = main.post {
        if (conn == null || state != State.CONNECTED || shownIds.isEmpty()) return@post
        pages = Ido.Pages(shownIds + all.filter { it !in shownIds }, shownIds.size)
        pagesWanted = shownIds
        startSave(R.string.watch_pages)
        conn?.send(Ido.setPages(shownIds), "watch pages")
        main.postDelayed({ conn?.send(Ido.getPages(), "read watch pages") }, 500)
    }

    /** Watch face in use and the installed ones (file names); null until read. */
    private val facesValue = mutableStateOf<Pair<String, List<String>>?>(null)
    var faces: Pair<String, List<String>>?
        get() = facesValue.value
        private set(v) { facesValue.value = v }

    fun readFaces() = main.post { conn?.sendV3(IdoV3.CMD_FACES, ByteArray(0), "read watch faces") }

    fun setFace(name: String) = main.post {
        if (conn == null || state != State.CONNECTED) return@post
        faces = faces?.let { name to it.second }
        faceWanted = name
        startSave(R.string.watch_face)
        conn?.sendV3(IdoV3.CMD_FACE_SET, IdoV3.setFace(name), "watch face")
        main.postDelayed({ conn?.sendV3(IdoV3.CMD_FACES, ByteArray(0), "read watch faces") }, 800)
    }

    /** Sends a whole settings packet (health monitoring, language); false when not connected. */
    fun sendSetting(data: ByteArray, label: String): Boolean {
        if (state != State.CONNECTED) { log("Not sent (watch not connected): $label"); return false }
        send(data, label)
        return true
    }

    fun autoSportOn(i: Int) = autoSport?.getOrNull(i) == 0xAA.toByte()

    /** Last time we saw watch replies to another app (usually VeryFit); 0 = never. */
    private val otherAppValue = mutableLongStateOf(0L)
    var otherAppSeenAt: Long
        get() = otherAppValue.longValue
        private set(v) { otherAppValue.longValue = v }
    val otherAppActive get() = otherAppSeenAt != 0L && SystemClock.elapsedRealtime() - otherAppSeenAt < 3 * 60_000
    private var lastStatusSentAt = 0L
    private var statusPending = false
    private var lastOtherAppWarning = 0L
    private var lastVeryFitNotice = 0L

    /** When true (background forwarding on), the link reconnects by itself after a drop. */
    var keepConnected = false
        set(v) { field = v; if (!v) main.removeCallbacks(retry) }

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        // Exported because Bluetooth's broadcast doesn't come from the system's own user id; only Android can send these.
        app.registerReceiver(phoneEvents, IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        }, Context.RECEIVER_EXPORTED)
    }

    /**
     * Bluetooth going off doesn't always end a pending connection with a callback, so the old one is closed here
     * and a new one made once Bluetooth is back. The watch has no time zone of its own: it gets the new time.
     */
    private val phoneEvents = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_DATE_CHANGED) { Widgets.update(app); return } // a new day starts at zero
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) { sendClock(); return }
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_OFF -> conn?.let { log("Bluetooth was switched off"); it.close() }
                BluetoothAdapter.STATE_ON -> if (keepConnected) { retryMs = RETRY_MIN; ensureConnected() }
            }
        }
    }

    private var clockOffset: ZoneOffset? = null
    private fun sendClock() {
        if (state != State.CONNECTED) return
        clockOffset = ZonedDateTime.now().offset
        conn?.send(Ido.setTime(), "set time")
    }

    /** Before a sync: summer time started or ended since the watch last got the time (Android doesn't announce that). */
    fun checkClock() { if (clockOffset != ZonedDateTime.now().offset) sendClock() }

    // ---- observers / log ----

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun changed() = main.post { listeners.toList().forEach { it() } }

    fun log(msg: String) {
        val line = "${LocalTime.now().format(fmt)}  $msg"
        synchronized(lines) {
            lines.addLast(line)
            while (lines.size > MAX_LOG_LINES) lines.removeFirst()
        }
        changed()
    }

    fun logText(lastLines: Int = Int.MAX_VALUE): String = synchronized(lines) {
        lines.toList().takeLast(lastLines).joinToString("\n")
    }

    /** The last [n] log entries, oldest first (an entry may span several lines). */
    fun recentEntries(n: Int): List<String> = synchronized(lines) { lines.toList().takeLast(n) }

    fun clearLog() { synchronized(lines) { lines.clear() }; changed() }

    fun hasPermission() =
        app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    // ---- connection ----

    fun connect() = main.post {
        if (conn != null) return@post
        if (!hasPermission()) { log("No Bluetooth permission. Open WristLink and allow it."); return@post }
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            log("Bluetooth is off.")
            if (keepConnected) scheduleRetry()
            return@post
        }
        // The watch is found by name among the paired devices; its address is remembered on this phone only.
        val bonded = adapter.bondedDevices ?: emptySet()
        val saved = Prefs.watchAddress(app)
        val device = bonded.firstOrNull { saved.isNotEmpty() && it.address.equals(saved, true) }
            ?: bonded.firstOrNull { it.name?.contains(Ido.DEVICE_NAME, true) == true }
            ?: saved.takeIf { android.bluetooth.BluetoothAdapter.checkBluetoothAddress(it) }?.let { adapter.getRemoteDevice(it) }
        if (device == null) {
            log("No ${Ido.DEVICE_NAME} watch is paired. Pair it in the phone's Bluetooth settings first.")
            if (keepConnected) scheduleRetry()
            return@post
        }
        if (!device.address.equals(saved, true)) Prefs.setWatchAddress(app, device.address)
        updateState(State.CONNECTING)
        conn = WatchConnection(app, ::log, ::onReady, ::onClosed, ::onValue)
            .also { it.connect(device, autoConnect = reconnecting) }
    }

    /** Background mode: stay connected, and connect now if nothing is connected or pending. */
    fun ensureConnected() = main.post {
        keepConnected = true
        if (conn == null) {
            main.removeCallbacks(retry)
            connect()
        }
    }

    fun disconnect(reason: String) = main.post {
        if (conn != null) log("Disconnecting: $reason")
        keepConnected = false
        reconnecting = false
        stopIconTour()
        conn?.close() ?: updateState(State.DISCONNECTED)
    }

    private fun onReady() {
        log("Ready.")
        updateState(State.CONNECTED)
        retryMs = RETRY_MIN
        reconnecting = false
        sendClock()
        sendStatus()
        conn?.sendV3(IdoV3.CMD_ICON_LIST, IdoV3.ICON_LIST_REQUEST, "icon list")
        readWatchSettings()
        MusicBridge.attach(app) // also tells the watch the phone's volume
        Reminders.pushMoveReminder(app)
        WatchSetup.pushAll(app)
        readLive()
        if (workoutSince != null) { pauseUnsure = WorkoutGps.isPaused; expectProgress(SILENCE_MS) }
        main.removeCallbacks(poll)
        main.postDelayed(poll, POLL_MS)
        main.removeCallbacks(healthTimer)
        main.postDelayed(healthTimer, 4_000) // let the connect burst finish first
    }

    /** Health data sync shortly after connecting, then at the interval chosen in Settings. */
    private val healthTimer = Runnable {
        val asked = syncAsked
        syncAsked = null
        if (asked != null) { HealthSync.start(app, asked); scheduleNextSync() } else scheduledSync(null)
    }

    /** A sync asked for while the watch wasn't connected (the widget's button): runs once it is, also with "manual only". */
    private var syncAsked: (() -> Unit)? = null

    /** Syncs now, connecting first if needed. [done] runs once: after the sync, or when the watch isn't found in time. */
    fun connectAndSync(ctx: Context, done: () -> Unit) = main.post {
        init(ctx)
        var open = true
        val once = { if (open) { open = false; done() } }
        if (state == State.CONNECTED) HealthSync.start(app, once)
        else {
            syncAsked = once
            if (Prefs.forwarding(app)) WatchService.ensureRunning(app) else connect()
        }
        main.postDelayed({ if (syncAsked === once) syncAsked = null; once() }, 45_000)
    }

    private fun scheduledSync(onEnd: (() -> Unit)?) {
        if (Prefs.syncInterval(app) > 0) HealthSync.start(app, onEnd) else onEnd?.invoke() // "manual only" skips automatic syncs
        scheduleNextSync()
    }

    /** An alarm, not a Handler: a Handler stands still while the phone sleeps, so nights had no syncs for hours. */
    private fun scheduleNextSync() {
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(app, 0, Intent(app, SyncReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.cancel(pi)
        val minutes = Prefs.syncInterval(app)
        if (minutes > 0 && state == State.CONNECTED)
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + minutes * 60_000L, pi)
    }

    class SyncReceiver : BroadcastReceiver() {
        /** goAsync keeps the phone awake for the sync and the alerts sent just after it; Android allows about a minute. */
        override fun onReceive(ctx: Context, intent: Intent) {
            val pending = goAsync()
            var open = true
            fun close() { if (open) { open = false; pending.finish() } }
            main.postDelayed({ close() }, 45_000)
            main.post { init(ctx); scheduledSync { main.postDelayed({ close() }, 12_000) } }
        }
    }

    /** Call after the interval setting changed. */
    fun rescheduleSync() = main.post { scheduleNextSync() }

    fun syncHealthNow() = main.post { HealthSync.start(app) }

    /** When the app opens: only sync if the background sync has fallen behind. */
    fun syncIfStale(ctx: Context, maxAgeMs: Long = Prefs.syncInterval(ctx) * 60_000L) = main.post {
        init(ctx)
        if (state == State.CONNECTED && !HealthSync.running && Prefs.syncInterval(app) > 0 &&
            System.currentTimeMillis() - HealthSync.lastSync(app) > maxAgeMs
        ) HealthSync.start(app)
    }

    private fun onClosed() {
        log("Watch disconnected")
        conn = null
        v3Buffer = null
        main.removeCallbacks(poll)
        stopIconTour()
        MusicBridge.detach()
        main.removeCallbacks(healthTimer) // the alarm may still fire; it skips itself while disconnected
        HealthSync.cancel()
        raiseWake = null
        autoSport = null
        alarms = null
        pages = null
        faces = null
        updateState(State.DISCONNECTED)
        if (keepConnected) scheduleRetry()
    }

    /** Events the watch sends on its own around connecting; harmless, acked automatically. */
    private val routineEvents = setOf<Byte>(0x18, 0x37, 0x38, 0x39, 0x3A)

    // ---- Find phone and battery saver ----

    /** Battery saver switched on (0x23) / off (0x24), with 0x41, 0x43, 0x44 (log 7 Dec). Logged only. */
    private val saverEvents = setOf<Byte>(0x23, 0x24, 0x41, 0x43, 0x44)
    private const val EVENT_MEMORY_FULL: Byte = 0x0F // IDO: "2000 more steps, please sync"
    // 07 40 data types (IDO C SDK protocol.h)
    private const val EVENT_REMINDER_DELETED: Byte = 0x0A
    private const val EVENT_WEATHER_WANTED: Byte = 0x0E
    private const val EVENT_FIND_WATCH_ENDED: Byte = 0x22
    private const val EVENT_BATTERY_CHANGED: Byte = 0x3A
    // Seen right when the charger went on (0x56) and off (0x57), log 9 Dec.
    private const val EVENT_CHARGER_ON: Byte = 0x56
    private const val EVENT_CHARGER_OFF: Byte = 0x57

    /** Find phone in the watch menu: 07 02 00 = start ringing, 07 02 01 = stop. */
    private fun onFindPhone(start: Boolean) {
        log(if (start) "Watch: Find phone started" else "Watch: Find phone stopped")
        when {
            start && !FindPhone.ringing -> FindPhone.toggle(app)
            !start && FindPhone.ringing -> FindPhone.stop()
        }
    }

    private fun onBatterySaverEvent(code: Byte) {
        when (code) {
            0x23.toByte() -> log("Watch: battery saver switched on")
            0x24.toByte() -> log("Watch: battery saver switched off")
        }
    }

    // ---- the watch's own button shortcut ----

    private var shortcutWanted: Int? = null

    /** Sets the watch's shortcut (0 off, 1 camera, 2 workouts, 3 do not disturb); the watch's reply confirms it. */
    fun setShortcut(type: Int) = main.post {
        if (conn == null || state != State.CONNECTED) {
            lastSave = SaveStatus(R.string.watch_shortcut, Save.OFFLINE); log("Button shortcut not sent: watch not connected"); return@post
        }
        shortcutWanted = type
        startSave(R.string.watch_shortcut)
        conn?.send(Ido.setShortcut(type), "button shortcut $type")
    }

    private fun onShortcutReply() {
        val want = shortcutWanted ?: return
        shortcutWanted = null
        // Set replies differ per setting (03 28 00, 03 49, 03 e3 01…), so any 03 13 reply counts as
        // "the watch took it"; the raw reply is in the log line above for checking.
        Prefs.setWatchShortcut(app, want)
        confirm(R.string.watch_shortcut, true)
    }

    // ---- workouts started on the watch ----

    /** When the watch last started a workout (elapsedRealtime), null when none is running. */
    private var workoutSince: Long? = null
    private var lastGpsAsk = ""
    private var workoutBegun = ""
    private var heardAt = 0L

    /** The "ended" message can get lost when the link drops; without it the GPS would go on for hours. */
    private const val SILENCE_MS = 10 * 60_000L
    /** The phone's distance when the watch was last heard. */
    private var heardM = 0
    /** Metres in one silent stretch: less = standing still, more = in a car. In between you’re still at it. */
    internal val STILL_GOING = 200..5000
    /** The watch wants phone GPS for this workout. */
    private var outdoor = false
    /** The link dropped during a pause, so the watch's "resumed" may have been lost. */
    private var pauseUnsure = false
    private const val MAX_PAUSE_MS = 60 * 60_000L
    private val workoutSilent = Runnable {
        if (workoutSince == null) return@Runnable
        if (WorkoutGps.isPaused && SystemClock.elapsedRealtime() - heardAt < MAX_PAUSE_MS) {
            expectProgress(SILENCE_MS)
            return@Runnable
        }
        val m = WorkoutGps.distanceIfRecording() ?: 0
        if (m - heardM in STILL_GOING) {
            log("Watch: silent about the workout, but you’re still moving (%d m), so the phone keeps recording".format(m - heardM))
            heardM = m
            expectProgress(SILENCE_MS)
            return@Runnable
        }
        log("Watch: nothing heard about the workout any more, ending it on the phone")
        endWorkout()
    }
    private fun expectProgress(ms: Long) {
        main.removeCallbacks(workoutSilent)
        main.postDelayed(workoutSilent, ms)
    }
    private fun endWorkout() {
        main.removeCallbacks(workoutSilent)
        workoutSince = null
        WorkoutGps.stop(app)
    }

    /**
     * The watch started a workout. Always answer "OK" (as IDO's own apps do), so it starts at once.
     * operate 1 = it wants phone GPS (outdoor): the phone records the route and sends its distance.
     */
    private fun onWorkoutStart(w: Ido.WorkoutStart) {
        conn?.send(Ido.workoutStartReply(w.operate), "workout start OK")
        val key = "%d %d %d %d".format(w.day, w.hour, w.minute, w.operate)
        val now = SystemClock.elapsedRealtime()
        // A new workout while the last one never ended: don't add it to that route.
        val begun = "%d %d %d".format(w.day, w.hour, w.minute)
        if (workoutSince != null && begun != workoutBegun && now - heardAt > 60_000) endWorkout()
        heardAt = now
        // The same workout again after a restart of the app: go on with its route.
        if (workoutSince == null && Prefs.openWorkout(app)?.begun == begun) goOnWithWorkout()
        workoutBegun = begun
        expectProgress(SILENCE_MS)
        if (workoutSince == null) {
            workoutSince = now
            sentM = 0
            heardM = 0
            replies = 0
            phoneBase = null
            outdoor = false
            Prefs.setOpenWorkout(app, null)
            log("Watch: workout started (type %d, operate %d)".format(w.sport, w.operate))
        }
        if (w.operate == 1 && key != lastGpsAsk) {
            lastGpsAsk = key
            outdoor = true
            WorkoutGps.start(app)
            rememberWorkout()
        }
    }

    private fun rememberWorkout() = Prefs.setOpenWorkout(app, Prefs.OpenWorkout(workoutBegun, WorkoutGps.routeStart, sentM))

    /** The app restarted, or ended the workout itself after a long silence, while the watch is still at it. */
    private fun goOnWithWorkout() {
        val w = Prefs.openWorkout(app) ?: return
        log("Watch: the workout is still running, going on with its route")
        workoutSince = SystemClock.elapsedRealtime()
        workoutBegun = w.begun
        outdoor = true
        sentM = w.sentM
        replies = 0
        phoneBase = null
        WorkoutGps.start(app, w.route)
        heardM = WorkoutGps.recordedM ?: 0
    }

    /** Distance last sent to the watch in this workout; it never goes down. */
    private var sentM = 0
    /** Distance already sent when the phone got its first GPS fix; the phone's distance adds to it. */
    private var phoneBase: Int? = null
    private var replies = 0

    /**
     * Every 16 s during a workout: answer with the phone's GPS distance, or the watch's own until the
     * phone has a fix. The phone's distance continues from what was sent before the fix: dropping
     * back to 0 m (the phone starts counting at its first fix, 40-60 s in) made the watch show
     * "GPS lost".
     */
    private fun onWorkoutProgress(v: ByteArray) {
        heardAt = SystemClock.elapsedRealtime()
        if (workoutSince == null && PhoneWorkout.status.phase == PhoneWorkout.Phase.IDLE) goOnWithWorkout()
        if (pauseUnsure && WorkoutGps.isPaused) { log("Watch: workout goes on after the pause"); WorkoutGps.resume() }
        pauseUnsure = false
        expectProgress(SILENCE_MS)
        if (WorkoutGps.problem != null) WorkoutGps.start(app) // location may be switched on by now
        val watchM = Ido.workoutProgressDistance(v)
        val phoneM = WorkoutGps.distanceIfRecording()
        phoneM?.let { heardM = it }
        val m = if (phoneM == null) watchM else {
            val base = phoneBase ?: (sentM - phoneM).coerceAtLeast(0).also {
                phoneBase = it
                log("Phone GPS: first fix, sending the phone's distance from %d m on (watch had %d m)".format(it, watchM))
            }
            base + phoneM
        }
        sentM = maxOf(sentM, m)
        conn?.send(Ido.workoutProgressReply(sentM), "workout distance", quiet = true)
        if (outdoor && workoutSince != null) rememberWorkout()
        // The first 4 minutes in full (that is when the watch says "GPS lost"), then about once every 3 minutes.
        if (replies++ < 15 || replies % 10 == 0)
            log("Workout distance: watch %d m, phone %s, sent %d m".format(watchM, phoneM?.let { "$it m" } ?: "no GPS fix yet", sentM))
    }

    private fun onWorkoutEnd() {
        conn?.send(Ido.workoutOk(0x13), "workout end OK")
        log("Watch: workout ended")
        Prefs.setOpenWorkout(app, null)
        endWorkout()
    }

    private fun onValue(v: ByteArray) {
        when {
            v.size >= 8 && v[0] == 0x02.toByte() && v[1] == 0x01.toByte() -> {
                battery = v[7].toInt() and 0xFF
                // A status reply we didn't ask for: another app polled the watch. The watch sometimes
                // answers ours 5 s late, so a reply while ours is still open counts as ours.
                val ours = statusPending && SystemClock.elapsedRealtime() - lastStatusSentAt < 30_000
                statusPending = false
                if (!ours) otherAppSeen()
                changed()
            }
            Ido.parseRaiseWake(v) != null -> {
                val r = Ido.parseRaiseWake(v)!!
                raiseWanted?.let { w ->
                    raiseWanted = null
                    val same = r.on == w.on && (!w.on || (r.ranged == w.ranged && (!w.ranged || (r.startMin == w.startMin && r.endMin == w.endMin))))
                    confirm(R.string.raise_wake, same)
                }
                raiseWake = r
            }
            Ido.parseAutoSport(v) != null -> {
                val s = Ido.parseAutoSport(v)!!
                sportWanted?.let { w ->
                    sportWanted = null
                    val bikeOnly = w[Ido.AUTO_BIKE] == 0xAA.toByte() && s[Ido.AUTO_BIKE] != w[Ido.AUTO_BIKE] &&
                        s[Ido.AUTO_WALK] == w[Ido.AUTO_WALK] && s[Ido.AUTO_RUN] == w[Ido.AUTO_RUN]
                    if (bikeOnly) {
                        // VeryFit sends exactly the same command (capture 30 Nov), so the watch itself ignores it.
                        main.removeCallbacks(noAnswer); pendingSave = null
                        lastSave = SaveStatus(R.string.auto_bike, Save.NOT_SUPPORTED)
                        log("⚠ Watch won't keep cycling detection on (it saved walk/run, but byte 3 stays 55)")
                    } else confirm(R.string.auto_workouts, s.copyOf(3).contentEquals(w.copyOf(3)))
                }
                autoSport = s
            }
            Ido.parsePages(v) != null -> {
                val p = Ido.parsePages(v)!!
                pagesWanted?.let { w ->
                    pagesWanted = null
                    confirm(R.string.watch_pages, p.shown == w.size && p.ids.take(p.shown) == w)
                }
                pages = p
            }
            v.size >= 2 && v[0] == 0x03.toByte() && v[1] == 0x13.toByte() -> onShortcutReply()
            Ido.parseWorkoutStart(v) != null -> onWorkoutStart(Ido.parseWorkoutStart(v)!!)
            Ido.isWorkoutProgress(v) -> onWorkoutProgress(v)
            Ido.isWorkoutEnd(v) -> onWorkoutEnd()
            Ido.isWorkoutPause(v) -> {
                conn?.send(Ido.workoutOk(0x14), "workout pause OK"); log("Watch: workout paused"); WorkoutGps.pause()
                pauseUnsure = false; heardAt = SystemClock.elapsedRealtime()
            }
            Ido.isWorkoutResume(v) -> {
                conn?.send(Ido.workoutOk(0x15), "workout resume OK"); log("Watch: workout resumed"); WorkoutGps.resume()
                if (workoutSince != null) expectProgress(SILENCE_MS)
            }
            v[0] == 0x10.toByte() && PhoneWorkout.onWatch(v) -> Unit
            Ido.isWorkoutMessage(v) -> log("Watch: workout message (not handled yet)")
            Ido.isFindPhone(v) -> onFindPhone(Ido.findPhoneStarts(v))
            Ido.isMusicButton(v) -> onWatchButton(v)
            Ido.isQuickReplyPick(v) -> onQuickReplyPick(v)
            Ido.parseBattery(v) != null -> {
                batteryInfo = Ido.parseBattery(v); battery = batteryInfo?.level; changed()
            }
            Ido.parseLive(v) != null -> { live = Ido.parseLive(v); changed() }
            Ido.isBrightnessNotice(v) -> Unit // button press / battery saver changed the screen; nothing to do
            Ido.isEvent(v) && v[2] == EVENT_WEATHER_WANTED -> Weather.onWatchAsks(app)
            Ido.isEvent(v) && v[2] == EVENT_REMINDER_DELETED -> EventReminders.read()
            Ido.isEvent(v) && v[2] == EVENT_FIND_WATCH_ENDED -> { findingWatch = false; main.removeCallbacks(stopFindWatch) }
            Ido.isEvent(v) && v[2] == EVENT_BATTERY_CHANGED -> readLive()
            Ido.isEvent(v) && (v[2] == EVENT_CHARGER_ON || v[2] == EVENT_CHARGER_OFF) -> {
                log(if (v[2] == EVENT_CHARGER_ON) "Watch: charger connected" else "Watch: charger removed")
                readLive()
            }
            Ido.isEvent(v) && v[2] == Ido.EVENT_ICON_MISSING -> Unit // explained in the line above
            Ido.isEvent(v) && v[2] in routineEvents -> Unit
            Ido.isEvent(v) && v[2] in saverEvents -> onBatterySaverEvent(v[2])
            Ido.isEvent(v) && v[2] == EVENT_MEMORY_FULL -> {
                log("Watch: 2000 more steps counted (0x0f), syncing")
                main.postDelayed({ HealthSync.start(app) }, 1_000)
            }
            Ido.isSettingChanged(v) -> main.postDelayed({ readWatchSettings() }, 500)
            // Other "something changed" events, and unknown ones: read the switch block again, so the
            // log shows which byte a change on the watch itself flipped.
            Ido.isEvent(v) && v[2] == 0x00.toByte() -> main.postDelayed({ readSwitches() }, 500)
            Ido.isEvent(v) -> {
                log("WATCH EVENT 0x%02x (unknown so far; note what you just did on the watch)".format(v[2]))
                main.postDelayed({ readSwitches() }, 500)
            }
            v.isNotEmpty() && v[0] == 0x33.toByte() -> collectV3(v)
        }
    }

    // ---- watch settings ----

    fun readSwitches() = main.post { conn?.send(Ido.getSwitches(), "read watch switches") }

    /** Status request from the Advanced screen; marked as ours so it isn't mistaken for VeryFit. */
    fun requestStatus() = main.post { sendStatus() }

    private fun readWatchSettings() {
        conn?.send(Ido.getRaiseWake(), "read raise to wake")
        conn?.send(Ido.getAutoSport(), "read auto workout detection")
        Ido.GET_HEALTH_SETTINGS.forEach { conn?.send(it, "read health alert settings") }
        readSwitches()
        conn?.sendV3(IdoV3.CMD_ALARMS_GET, byteArrayOf(0), "read alarms")
    }

    /** Outcome of the last change to a setting on the watch, shown under the switches. */
    enum class Save { SAVING, SAVED, REFUSED, NO_ANSWER, OFFLINE, NOT_SUPPORTED }
    data class SaveStatus(val what: Int, val result: Save)
    private val saveValue = mutableStateOf<SaveStatus?>(null)
    var lastSave: SaveStatus?
        get() = saveValue.value
        private set(v) { saveValue.value = v }
    private var raiseWanted: Ido.RaiseWake? = null
    private var sportWanted: ByteArray? = null
    private var pagesWanted: List<Int>? = null
    private var faceWanted: String? = null
    /** The setting we're waiting on the watch to confirm (for the "no answer" message). */
    private var pendingSave: Int? = null

    private fun startSave(what: Int) {
        lastSave = SaveStatus(what, Save.SAVING)
        pendingSave = what
        main.removeCallbacks(noAnswer)
        main.postDelayed(noAnswer, 4_000)
    }

    private fun confirm(what: Int, same: Boolean) {
        main.removeCallbacks(noAnswer)
        pendingSave = null
        lastSave = SaveStatus(what, if (same) Save.SAVED else Save.REFUSED)
        log(if (same) "Watch confirmed: ${app.getString(what)}" else "⚠ Watch kept its old setting: ${app.getString(what)}")
    }

    private val noAnswer = Runnable {
        val what = pendingSave ?: return@Runnable
        pendingSave = null
        raiseWanted = null; sportWanted = null; pagesWanted = null; faceWanted = null; shortcutWanted = null
        lastSave = SaveStatus(what, Save.NO_ANSWER)
        log("⚠ Watch didn't answer after changing: ${app.getString(what)}")
    }

    fun setRaiseWake(r: Ido.RaiseWake) = main.post {
        if (conn == null || state != State.CONNECTED) {
            lastSave = SaveStatus(R.string.raise_wake, Save.OFFLINE); log("Raise to wake not sent: watch not connected"); return@post
        }
        raiseWake = r
        raiseWanted = r
        startSave(R.string.raise_wake)
        conn?.send(Ido.setRaiseWake(r), "raise to wake " + (if (r.on) "on" else "off") +
            if (r.on && r.ranged) ", works %s–%s".format(Setup.hm(r.startMin), Setup.hm(r.endMin)) else "")
        main.postDelayed({ conn?.send(Ido.getRaiseWake(), "read raise to wake") }, 600)
        main.removeCallbacks(noAnswer)
        main.postDelayed(noAnswer, 4_000)
    }

    fun setAutoSport(index: Int, on: Boolean) = main.post {
        val cur = autoSport
        if (cur == null || conn == null || state != State.CONNECTED) {
            lastSave = SaveStatus(R.string.auto_workouts, Save.OFFLINE); log("Workout detection not sent: watch not connected"); return@post
        }
        val next = cur.copyOf().also { it[index] = (if (on) 0xAA else 0x55).toByte() }
        autoSport = next
        sportWanted = next
        startSave(R.string.auto_workouts)
        conn?.send(Ido.setAutoSport(next), "auto workout detection")
        main.postDelayed({ conn?.send(Ido.getAutoSport(), "read auto workout detection") }, 600)
        main.removeCallbacks(noAnswer)
        main.postDelayed(noAnswer, 4_000)
    }

    fun sendV3(command: Int, payload: ByteArray, label: String, quiet: Boolean = false) = main.post {
        conn?.sendV3(command, payload, label, quiet)
    }

    private fun sendStatus() {
        lastStatusSentAt = SystemClock.elapsedRealtime()
        statusPending = true
        conn?.send(Ido.getStatus(), "status")
    }

    private fun otherAppSeen() {
        val now = SystemClock.elapsedRealtime()
        otherAppSeenAt = now
        Prefs.setVeryFitSeenAt(app, System.currentTimeMillis())
        if (now - lastOtherAppWarning > 10 * 60_000) {
            lastOtherAppWarning = now
            log("⚠ Another app (probably VeryFit) is also using the watch. Force-stop VeryFit and turn off " +
                "its notification access, or notifications arrive twice.")
        }
        // Phone notification with Stop / Uninstall buttons, at most once an hour.
        if (now - lastVeryFitNotice > 60 * 60_000) {
            lastVeryFitNotice = now
            Setup.notifyVeryFitConnected(app)
        }
        changed()
    }

    /** Reassembles V3 frames that arrive split over several notifications. */
    private fun collectV3(v: ByteArray) {
        val buf = if (v.size >= 3 && v[1] == 0xDA.toByte() && v[2] == 0xAD.toByte()) v.copyOfRange(3, v.size)
        else (v3Buffer ?: return) + v.copyOfRange(1, v.size)
        if (buf.size < 5) { v3Buffer = buf; return }
        val len = (buf[3].toInt() and 0xFF) or ((buf[4].toInt() and 0xFF) shl 8)
        if (buf.size < len) { v3Buffer = buf; return }
        v3Buffer = null
        val frame = buf.copyOfRange(0, len)
        if (len < 11) return
        val cmd = (frame[5].toInt() and 0xFF) or ((frame[6].toInt() and 0xFF) shl 8)
        val seq = (frame[7].toInt() and 0xFF) or ((frame[8].toInt() and 0xFF) shl 8)
        val payload = frame.copyOfRange(9, len - 2)
        // Replies carry the request's sequence number; one far from ours answers another app.
        val distance = (seq - IdoV3.lastSeq) and 0xFFFF
        val ours = distance == 0 || distance > 0xFFFF - 50
        if (!ours) { otherAppSeen(); return }
        HealthSync.onReply(cmd, payload)
        if (cmd == IdoV3.CMD_FACES) IdoV3.parseFaces(payload)?.let { f ->
            faceWanted?.let { w -> faceWanted = null; confirm(R.string.watch_face, f.first == w) }
            faces = f
        }
        if (cmd == EventReminders.CMD) EventReminders.onReply(payload)
        if (cmd == IdoV3.CMD_ALARMS_GET) IdoV3.parseAlarms(payload)?.let { list ->
            alarms = list
            log("Watch alarms: " + list.filter { it.used }.joinToString { "%02d:%02d%s".format(it.hour, it.minute, if (it.on) "" else " (off)") }
                .ifEmpty { "none" })
        }
        if (cmd == IdoV3.CMD_ICON_LIST) {
            val list = IdoV3.parseIconList(payload)
            if (list != null) {
                icons = list.map { it.id }
                missingIcons = list.filter { it.missing }.map { it.id }.toSet()
                log("Watch knows ${list.size} notification icons: " + list.joinToString(" ") {
                    "%04x".format(it.id) + if (it.missing) "*" else ""
                } + "\n     * = listed, but the watch has no picture for it")
                changed()
            }
        }
    }

    private val retry = Runnable { reconnecting = true; connect() }

    private fun scheduleRetry() {
        main.removeCallbacks(retry)
        log("Reconnecting in ${retryMs / 1000} s")
        main.postDelayed(retry, retryMs)
        retryMs = (retryMs * 2).coerceAtMost(RETRY_MAX)
    }

    /** Status poll every few minutes: keeps the battery reading fresh and the link alive. */
    private val poll = object : Runnable {
        override fun run() {
            sendStatus()
            readLive()
            main.postDelayed(this, POLL_MS)
        }
    }

    private fun updateState(s: State) { state = s; changed(); if (::app.isInitialized) Widgets.update(app, Kind.WATCH) }

    // ---- sending ----

    fun send(data: ByteArray, label: String) = main.post {
        conn?.send(data, label) ?: log("Not connected")
    }

    /** Routine repeats (workout progress) that would push everything else out of the log. */
    fun sendQuiet(data: ByteArray) = main.post { conn?.send(data, "", quiet = true) }

    /** Forwards one phone notification. Returns false if the watch isn't connected right now. */
    fun forward(appName: String, title: String, text: String, iconId: Int, msgId: Int = 0): Boolean {
        if (state != State.CONNECTED) { log("Not forwarded (watch not connected): $appName"); return false }
        log("Forwarding from $appName (icon %04x)".format(iconId) + if (msgId != 0) ", quick reply possible" else "")
        main.post {
            conn?.sendV3(IdoV3.CMD_NOTIFICATION, IdoV3.notification(appName, title, text, iconId, msgId), "notification")
        }
        return true
    }

    // ---- calls ----

    /** Shows the watch's own call screen. False when the watch isn't connected. */
    fun incomingCall(number: String, name: String): Boolean {
        if (state != State.CONNECTED) { log("Call not shown (watch not connected)"); return false }
        log("Incoming call → watch call screen")
        main.post {
            Ido.callChunks(number, name).forEachIndexed { i, c ->
                main.postDelayed({ conn?.send(c, "incoming call ${i + 1}", secret = true) }, i * 150L)
            }
        }
        return true
    }

    fun stopCallRinging(why: String) = main.post {
        conn?.send(Ido.callStop(), "stop call ringing ($why)")
    }

    private fun onWatchButton(v: ByteArray) {
        when (v[2]) {
            Ido.CALL_ANSWER -> Calls.onWatchButton(app, true)
            Ido.CALL_REJECT -> Calls.onWatchButton(app, false)
            Ido.CAMERA_SHOT, Ido.CAMERA_BURST -> CameraRemote.onShutter(app)
            Ido.CAMERA_OPEN -> CameraRemote.onWatchOpened(app)
            Ido.CAMERA_CLOSE -> CameraRemote.onWatchClosed()
            else -> MusicBridge.onWatchButton(v)
        }
    }

    private fun onQuickReplyPick(v: ByteArray) {
        val id = Ido.quickReplyMsgId(v)
        val choice = Ido.quickReplyChoice(v)
        log("Watch: quick reply %d picked for message %d".format(choice, id))
        val ok = choice != 0 && QuickReplies.send(app, id, choice)
        conn?.send(Ido.quickReplyAck(v, ok), "quick reply " + if (ok) "sent" else "failed")
    }

    /** Puts the quick replies on the watch (after connecting, and when the list changes). */
    fun pushQuickReplies() = main.post {
        if (conn == null || state != State.CONNECTED) return@post
        val on = QuickReplies.enabled(app)
        conn?.send(Ido.quickReplySwitch(on), "quick replies " + if (on) "on" else "off")
        if (on) conn?.sendV3(IdoV3.CMD_QUICK_REPLIES, IdoV3.quickReplies(0, QuickReplies.list(app)), "quick reply list")
    }

    // ---- phone → watch tools ----

    private val findWatchValue = mutableStateOf(false)
    var findingWatch: Boolean
        get() = findWatchValue.value
        private set(v) { findWatchValue.value = v }
    private val stopFindWatch = Runnable { if (findingWatch) findWatch(false) }

    fun findWatch(start: Boolean): Boolean = main.post {
        if (conn == null || state != State.CONNECTED) { log("Find watch: watch not connected"); return@post }
        findingWatch = start
        conn?.send(Ido.findWatch(start), if (start) "find watch" else "stop find watch")
        main.removeCallbacks(stopFindWatch)
        if (start) main.postDelayed(stopFindWatch, 30_000)
    }

    fun cameraOnWatch(open: Boolean) = main.post {
        conn?.send(Ido.cameraScreen(open), if (open) "camera remote on watch" else "close camera remote on watch")
    }

    /** Exact battery (02 05) and live steps / heart rate (02 a0). */
    private val liveValue = mutableStateOf<Ido.Live?>(null)
    var live: Ido.Live?
        get() = liveValue.value
        private set(v) { liveValue.value = v }
    private val batteryInfoValue = mutableStateOf<Ido.Battery?>(null)
    var batteryInfo: Ido.Battery?
        get() = batteryInfoValue.value
        private set(v) { batteryInfoValue.value = v }

    fun readLive() = main.post {
        if (state != State.CONNECTED) return@post
        conn?.send(Ido.getLive(), "live data", quiet = true)
        conn?.send(Ido.getBattery(), "battery", quiet = true)
    }

    // ---- icon tour ----

    private val tourValue = mutableIntStateOf(-1)
    private var tourIndex: Int
        get() = tourValue.intValue
        set(v) { tourValue.intValue = v }
    val tourRunning get() = tourIndex >= 0

    /** Sends one test notification per icon the watch knows, a few seconds apart, labelled with its ID. */
    fun startIconTour() {
        if (icons.isEmpty()) { log("Icon list not received yet. Reconnect and try again."); return }
        if (state != State.CONNECTED) { log("Not connected"); return }
        tourIndex = 0
        log("Icon tour: ${icons.size} icons, one every ${TOUR_STEP_MS / 1000} s. Note which ID shows which app.")
        main.post(tourStep)
        changed()
    }

    fun stopIconTour() {
        if (tourIndex < 0) return
        tourIndex = -1
        main.removeCallbacks(tourStep)
        log("Icon tour stopped")
        changed()
    }

    private val tourStep = object : Runnable {
        override fun run() {
            val i = tourIndex
            if (i < 0) return
            if (i >= icons.size) { tourIndex = -1; log("Icon tour finished"); changed(); return }
            val id = icons[i]
            val note = if (id in missingIcons) ", watch says no picture" else ""
            forward("Icon tour", "Icon %04x".format(id), "Icon %04x (%d of %d%s)".format(id, i + 1, icons.size, note), id)
            tourIndex = i + 1
            main.postDelayed(this, TOUR_STEP_MS)
        }
    }

    private const val RETRY_MIN = 5_000L
    private const val RETRY_MAX = 60_000L
    private const val POLL_MS = 5 * 60_000L
    private const val TOUR_STEP_MS = 6_000L
    private const val MAX_LOG_LINES = 3000
}
