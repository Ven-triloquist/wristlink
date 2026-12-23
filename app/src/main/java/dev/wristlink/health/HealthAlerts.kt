package dev.wristlink.health

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.wristlink.PhoneNotify
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.WatchLink
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Checks newly synced readings against the user's limits and alerts on the phone and the watch.
 * Readings only arrive at a sync, so alerts can be up to one sync interval late.
 * Each kind waits [Kind.pauseH] hours before it alerts again. Not a medical device.
 *
 * STRESS_HIGH has no fixed limit: what counts as high differs per person, and a limit of 80 may never be
 * reached. It compares with your own last 14 days instead, see [stressLimit].
 */
object HealthAlerts {
    enum class Kind(
        val key: String, val defaultLimit: Int, val type: Int, val notificationId: Int,
        val defaultOn: Boolean = false, val pauseH: Int = 1, val route: String? = null,
    ) {
        HR_HIGH("hr_high", 120, HealthParser.HEART_RATE, 10),
        HR_LOW("hr_low", 45, HealthParser.HEART_RATE, 11),
        SPO2_LOW("spo2_low", 90, HealthParser.SPO2, 12),
        STRESS_HIGH("stress_calm", 60, HealthParser.STRESS, 13, defaultOn = true, pauseH = 2, route = "breathe/sigh"),
        ENERGY_LOW("energy_low", 30, HealthParser.ENERGY, 14, defaultOn = true, pauseH = 12, route = "metric/ENERGY"),
    }

    /** Alerts sent in the same second as the end of a sync were accepted but not seen on the watch; probably it was still busy. */
    private const val WATCH_DELAY_MS = 5_000L
    /** On the first check, ignore anything older than this so old history doesn't trigger alerts. */
    private const val MAX_AGE_S = 3 * 3600L

    private fun prefs(c: Context) = c.getSharedPreferences("health_alerts", Context.MODE_PRIVATE)

    /** Runs on a background thread after a sync stored new data. */
    fun check(ctx: Context) {
        val now = System.currentTimeMillis() / 1000
        val db = HealthDb.get(ctx)
        val p = prefs(ctx)
        val main = Handler(Looper.getMainLooper())
        var sent = 0
        for (kind in Kind.entries) {
            if (!Prefs.alertOn(ctx, kind.key, kind.defaultOn)) continue
            val limit = if (kind == Kind.STRESS_HIGH) stressLimit(db, now) else Prefs.alertLimit(ctx, kind.key, kind.defaultLimit)
            val since = maxOf(p.getLong("checked_${kind.key}", 0), now - MAX_AGE_S)
            val fresh = samplesSince(db, kind.type, since)
            if (fresh.isEmpty()) continue
            p.edit().putLong("checked_${kind.key}", fresh.maxOf { it.time }).apply()

            val hits = when (kind) {
                Kind.HR_HIGH -> fresh.filter { it.value > limit && resting(db, it.time) }
                Kind.HR_LOW -> fresh.filter { it.value < limit }
                Kind.SPO2_LOW -> fresh.filter { it.value < limit }
                Kind.STRESS_HIGH -> fresh.filter { it.value > limit && resting(db, it.time) }
                Kind.ENERGY_LOW -> fresh.takeLast(1).filter { it.value < limit }
            }
            if (hits.isEmpty()) continue
            // Advice, not a warning: no reason to wake anyone for it.
            if ((kind == Kind.STRESS_HIGH || kind == Kind.ENERGY_LOW) && Prefs.isQuietNow(ctx)) continue
            if (now - p.getLong("alerted_${kind.key}", 0) < kind.pauseH * 3600L) continue
            p.edit().putLong("alerted_${kind.key}", now).apply()

            val worst = if (kind == Kind.HR_HIGH || kind == Kind.STRESS_HIGH) hits.maxBy { it.value } else hits.minBy { it.value }
            val time = Instant.ofEpochSecond(worst.time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
            val (title, text) = when (kind) {
                Kind.HR_HIGH -> ctx.getString(R.string.alert_hr_high_title) to ctx.getString(R.string.alert_hr_high_text, worst.value, time, limit)
                Kind.HR_LOW -> ctx.getString(R.string.alert_hr_low_title) to ctx.getString(R.string.alert_hr_low_text, worst.value, time, limit)
                Kind.SPO2_LOW -> ctx.getString(R.string.alert_spo2_title) to ctx.getString(R.string.alert_spo2_text, worst.value, time, limit)
                Kind.STRESS_HIGH -> ctx.getString(R.string.alert_stress_title) to ctx.getString(R.string.alert_stress_text, worst.value, time, limit)
                Kind.ENERGY_LOW -> ctx.getString(R.string.alert_energy_title) to ctx.getString(R.string.alert_energy_text, worst.value)
            }
            WatchLink.log("Health alert: $title, $text")
            PhoneNotify.show(ctx, PhoneNotify.CHANNEL_ALERTS, kind.notificationId, title, text, kind.route)
            // Syncs now also run at night: during quiet hours the watch stays still, the phone keeps the message.
            if (!Prefs.isQuietNow(ctx)) main.postDelayed({
                WatchLink.forward(ctx.getString(R.string.app_name), title, text, Prefs.defaultIcon(ctx))
            }, WATCH_DELAY_MS * ++sent)
        }
    }

    /** Higher than 95 of 100 readings of your last 14 days; 60 until there are enough to tell. */
    private fun stressLimit(db: HealthDb, now: Long): Int {
        val v = db.samplesBetween(HealthParser.STRESS, now - 14 * 86_400L, now).map { it.value }.sorted()
        return if (v.size < 50) Kind.STRESS_HIGH.defaultLimit else v[v.size * 95 / 100].coerceIn(40, 80)
    }

    private fun samplesSince(db: HealthDb, type: Int, since: Long): List<HealthParser.Sample> {
        val today = LocalDate.now()
        return (db.samples(type, today.minusDays(1)) + db.samples(type, today)).filter { it.time > since }
    }

    /** "At rest" = fewer than 150 steps in the 15-minute slot of the reading. */
    private fun resting(db: HealthDb, time: Long): Boolean {
        val day = Instant.ofEpochSecond(time).atZone(ZoneId.systemDefault()).toLocalDate()
        val slot = db.steps(day).lastOrNull { it.time <= time && time < it.time + 15 * 60 } ?: return true
        return slot.steps < 150
    }
}
