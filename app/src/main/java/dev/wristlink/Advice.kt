package dev.wristlink

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import dev.wristlink.health.HealthSync
import dev.wristlink.health.Readiness
import dev.wristlink.ui.Coach
import dev.wristlink.ui.loadWeekReview
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.Executors

/** Two messages on the phone and the watch: how hard to go today (every morning) and how the week went (Sunday). */
object Advice {
    private const val ACTION_MORNING = "dev.wristlink.MORNING_ADVICE"
    private const val ACTION_WEEK = "dev.wristlink.WEEK_REVIEW"
    /** The morning message waits until you’re up and the night is synced, at most this long. */
    private const val WINDOW_H = 5L
    private const val RETRY_MIN = 30L
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val io = Executors.newSingleThreadExecutor()

    /** (Re)plans both alarms; call at start-up, after a restart or update, and when a setting changes. */
    fun schedule(ctx: Context) {
        val now = LocalDateTime.now()
        plan(ctx, 2, ACTION_MORNING, nextMorning(now, Prefs.morningAt(ctx), Prefs.morningDone(ctx) == now.toLocalDate().toEpochDay()).takeIf { Prefs.morningOn(ctx) })
        plan(ctx, 3, ACTION_WEEK, nextWeek(now, Prefs.weekAt(ctx), Prefs.weekDone(ctx) >= lastSunday(now.toLocalDate()).toEpochDay()).takeIf { Prefs.weekOn(ctx) })
    }

    private fun plan(ctx: Context, code: Int, action: String, at: LocalDateTime?) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(ctx, code, Intent(ctx, Receiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.cancel(pi)
        if (at != null) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pi)
    }

    /** The chosen time, then every half hour while today's message hasn't gone out, then tomorrow. */
    internal fun nextMorning(now: LocalDateTime, atMin: Int, done: Boolean): LocalDateTime {
        val first = now.toLocalDate().atStartOfDay().plusMinutes(atMin.toLong())
        if (done) return first.plusDays(1)
        var t = first
        while (!t.isAfter(now)) t = t.plusMinutes(RETRY_MIN)
        return if (t.isAfter(first.plusHours(WINDOW_H))) first.plusDays(1) else t
    }

    private fun lastSunday(d: LocalDate) = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))

    /** Sunday at the chosen time. A missed one ([done] is false: phone off, say) still comes until the end of Monday, not at night. */
    internal fun nextWeek(now: LocalDateTime, atMin: Int, done: Boolean): LocalDateTime {
        val sunday = lastSunday(now.toLocalDate())
        if (!done && !now.isBefore(sunday.atStartOfDay().plusMinutes(atMin.toLong())) && now.toLocalDate() <= sunday.plusDays(1))
            return if (now.toLocalDate() == sunday) now.plusMinutes(2) else maxOf(now.plusMinutes(2), sunday.plusDays(1).atTime(8, 0))
        val t = now.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).atStartOfDay().plusMinutes(atMin.toLong())
        return if (t.isAfter(now)) t else t.plusWeeks(1)
    }

    /** Is the week's review ready to show on Today: from Sunday's time until the end of Monday. */
    fun reviewDay(ctx: Context): LocalDate? {
        val today = LocalDate.now()
        return when {
            !Prefs.weekOn(ctx) -> null
            today.dayOfWeek == DayOfWeek.MONDAY -> today.minusDays(1)
            today.dayOfWeek == DayOfWeek.SUNDAY && LocalTime.now().toSecondOfDay() / 60 >= Prefs.weekAt(ctx) -> today
            else -> null
        }
    }

    /** Background thread. Sends this morning's advice once, when you’re up and there is a night to judge. */
    private fun morning(ctx: Context) {
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val from = today.atStartOfDay().plusMinutes(Prefs.morningAt(ctx).toLong())
        if (!Prefs.morningOn(ctx) || now.isBefore(from) || Prefs.morningDone(ctx) == today.toEpochDay()) return
        if (now.isBefore(from.plusHours(2)) && !Coach.isUp(ctx)) return
        val a = Coach.readiness(ctx)
        if (a.level == Readiness.Level.NO_NIGHT || a.level == Readiness.Level.LEARNING) {
            // Nothing to say. Once the watch was read after the chosen time, that won't change today.
            if (HealthSync.lastSync(ctx) >= from.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()) Prefs.setMorningDone(ctx, today.toEpochDay())
            return
        }
        Prefs.setMorningDone(ctx, today.toEpochDay())
        send(ctx, 30, a.title, a.text, a.watchText)
    }

    private fun week(ctx: Context) {
        val day = reviewDay(ctx) ?: return
        if (Prefs.weekDone(ctx) == day.toEpochDay()) return
        Prefs.setWeekDone(ctx, day.toEpochDay())
        val r = loadWeekReview(ctx, day) ?: return
        send(ctx, 31, ctx.getString(R.string.review_title), (r.lines + r.tip.text).joinToString("\n"), r.tip.text)
    }

    /** A watch message holds about 150 characters, so it gets its own short text. */
    private fun send(ctx: Context, id: Int, title: String, text: String, watchText: String) {
        WatchLink.log("Advice sent: $title")
        PhoneNotify.show(ctx, PhoneNotify.CHANNEL_ADVICE, id, title, text, MainActivity.ROUTE_TODAY)
        // A moment after the sync: the watch doesn't show messages while it is still busy (see HealthAlerts).
        if (!Prefs.isQuietNow(ctx)) main.postDelayed({
            WatchLink.forward(ctx.getString(R.string.app_name), title, watchText, Prefs.defaultIcon(ctx))
        }, 5_000)
    }

    class Receiver : BroadcastReceiver() {
        /** Same as WatchLink.SyncReceiver: goAsync keeps the phone awake for the sync and the messages after it. */
        override fun onReceive(context: Context, intent: Intent) {
            val ctx = context.applicationContext
            val pending = goAsync()
            var open = true
            fun close() { if (open) { open = false; pending.finish() } }
            main.postDelayed({ close() }, 50_000)
            fun after() = io.execute {
                try { if (intent.action == ACTION_MORNING) morning(ctx) else week(ctx) } catch (e: Exception) { WatchLink.log("Advice failed: ${e.message}") }
                schedule(ctx)
                main.postDelayed({ close() }, 8_000)
            }
            main.post {
                WatchLink.init(ctx)
                if (Prefs.syncInterval(ctx) > 0) HealthSync.start(ctx) { after() } else after()
            }
        }
    }
}
