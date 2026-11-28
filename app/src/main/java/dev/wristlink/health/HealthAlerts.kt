package dev.wristlink.health

import android.content.Context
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
 * At most one alert per kind per hour. Not a medical device.
 */
object HealthAlerts {
    enum class Kind(val key: String, val defaultLimit: Int, val type: Int, val notificationId: Int) {
        HR_HIGH("hr_high", 120, HealthParser.HEART_RATE, 10),
        HR_LOW("hr_low", 45, HealthParser.HEART_RATE, 11),
        SPO2_LOW("spo2_low", 90, HealthParser.SPO2, 12),
        STRESS_HIGH("stress_high", 80, HealthParser.STRESS, 13),
    }

    private const val RATE_LIMIT_S = 3600L
    /** On the first check, ignore anything older than this so old history doesn't trigger alerts. */
    private const val MAX_AGE_S = 3 * 3600L

    private fun prefs(c: Context) = c.getSharedPreferences("health_alerts", Context.MODE_PRIVATE)

    /** Runs on a background thread after a sync stored new data. */
    fun check(ctx: Context) {
        val now = System.currentTimeMillis() / 1000
        val db = HealthDb.get(ctx)
        val p = prefs(ctx)
        for (kind in Kind.entries) {
            if (!Prefs.alertOn(ctx, kind.key)) continue
            val limit = Prefs.alertLimit(ctx, kind.key, kind.defaultLimit)
            val since = maxOf(p.getLong("checked_${kind.key}", 0), now - MAX_AGE_S)
            val fresh = samplesSince(db, kind.type, since)
            if (fresh.isEmpty()) continue
            p.edit().putLong("checked_${kind.key}", fresh.maxOf { it.time }).apply()

            val hits = when (kind) {
                Kind.HR_HIGH -> fresh.filter { it.value > limit && resting(db, it.time) }
                Kind.HR_LOW -> fresh.filter { it.value < limit }
                Kind.SPO2_LOW -> fresh.filter { it.value < limit }
                Kind.STRESS_HIGH -> fresh.filter { it.value > limit }
            }
            if (hits.isEmpty()) continue
            if (now - p.getLong("alerted_${kind.key}", 0) < RATE_LIMIT_S) continue
            p.edit().putLong("alerted_${kind.key}", now).apply()

            val worst = if (kind == Kind.HR_HIGH || kind == Kind.STRESS_HIGH) hits.maxBy { it.value } else hits.minBy { it.value }
            val time = Instant.ofEpochSecond(worst.time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
            val (title, text) = when (kind) {
                Kind.HR_HIGH -> ctx.getString(R.string.alert_hr_high_title) to ctx.getString(R.string.alert_hr_high_text, worst.value, time, limit)
                Kind.HR_LOW -> ctx.getString(R.string.alert_hr_low_title) to ctx.getString(R.string.alert_hr_low_text, worst.value, time, limit)
                Kind.SPO2_LOW -> ctx.getString(R.string.alert_spo2_title) to ctx.getString(R.string.alert_spo2_text, worst.value, time, limit)
                Kind.STRESS_HIGH -> ctx.getString(R.string.alert_stress_title) to ctx.getString(R.string.alert_stress_text, worst.value, time, limit)
            }
            WatchLink.log("Health alert: $title, $text")
            PhoneNotify.show(ctx, PhoneNotify.CHANNEL_ALERTS, kind.notificationId, title, text)
            WatchLink.forward(ctx.getString(R.string.app_name), title, text, Prefs.defaultIcon(ctx))
        }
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
