package dev.wristlink.ui

import android.content.Context
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.health.Cardio
import dev.wristlink.health.HealthDb
import dev.wristlink.health.HealthParser
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Turns the readings into something to do: a few things for now (Today), and one per measurement page. */
object Coach {
    private const val DAY = 86_400L
    private fun now() = System.currentTimeMillis() / 1000
    private fun hour(t: Long) = Instant.ofEpochSecond(t).atZone(ZoneId.systemDefault()).hour

    private fun values(db: HealthDb, type: Int, days: Int) = now().let { db.samplesBetween(type, it - days * DAY, it + 1) }

    /** The hour your stress is usually highest over the last 14 days; null when no hour stands out. */
    private fun stressPeak(db: HealthDb): Int? {
        val s = values(db, HealthParser.STRESS, 14)
        if (s.size < 50) return null
        val usual = s.map { it.value }.average()
        return s.groupBy { hour(it.time) }.filter { it.value.size >= 4 }.mapValues { e -> e.value.map { it.value }.average() }
            .filter { it.value >= usual + 5 }.maxByOrNull { it.value }?.key
    }

    /** Average steps a day over the last seven full days with data. */
    private fun usualSteps(db: HealthDb): Int? {
        val z = ZoneId.systemDefault()
        val today = LocalDate.now()
        return db.stepsBetween(today.minusDays(7).atStartOfDay(z).toEpochSecond(), today.atStartOfDay(z).toEpochSecond())
            .groupBy { Instant.ofEpochSecond(it.time).atZone(z).toLocalDate() }.values.map { d -> d.sumOf { it.steps } }
            .takeIf { it.isNotEmpty() }?.average()?.roundToInt()
    }

    /** At most three things worth doing now, the most important first. */
    fun now(ctx: Context, day: DayHealth, week: ExerciseWeek): List<Insight> {
        val db = HealthDb.get(ctx)
        val h = LocalTime.now().hour
        val out = ArrayList<Insight>()

        if (values(db, HealthParser.SPO2, 1).count { it.value < 90 } >= 2)
            out += Insight(ctx.getString(R.string.now_spo2), Tone.WARN, "metric/SPO2", ctx.getString(R.string.now_look))

        val energy = day.energy.lastOrNull()?.takeIf { it.time > now() - 3 * 3600 }?.value
        val restNow = Cardio.restingHr(ctx, days = 2)
        val restUsual = Cardio.restingHr(ctx)
        val tired = when {
            energy != null && energy < 30 ->
                Insight(ctx.getString(R.string.now_energy_low, energy), Tone.WARN, "breathe/sigh", ctx.getString(R.string.action_sigh))
            restNow != null && restUsual != null && restNow >= restUsual + 6 ->
                Insight(ctx.getString(R.string.now_rest_high, restNow, restUsual), Tone.WARN, "metric/HEART", ctx.getString(R.string.now_look))
            else -> null
        }
        tired?.let { out += it }

        val peak = stressPeak(db)
        if (peak != null && (h == peak || h == peak - 1))
            out += Insight(ctx.getString(R.string.now_stress, "%02d:00".format(peak)), Tone.INFO, "breathe/sigh", ctx.getString(R.string.action_sigh))

        if (h >= 21 || h < 5) out += Insight(ctx.getString(R.string.now_evening), Tone.INFO, "breathe/relax", ctx.getString(R.string.action_relax))
        else if (tired == null) {
            val left = Prefs.exerciseGoal(ctx) - week.weekMin
            val days = 8 - LocalDate.now().dayOfWeek.value
            val perDay = ceil(left / days.toDouble()).toInt()
            val plan = ctx.getString(R.string.now_plan)
            out += when {
                left <= 0 -> Insight(ctx.getString(R.string.now_week_done, week.weekMin), Tone.GOOD, "fitness", plan)
                perDay > 45 -> Insight(ctx.getString(R.string.now_week_behind, left), Tone.INFO, "fitness", plan)
                days == 1 -> Insight(ctx.getString(R.string.now_week_last, left), Tone.INFO, "fitness", plan)
                else -> Insight(ctx.getString(R.string.now_week, left, days, perDay), Tone.INFO, "fitness", plan)
            }
            val steps = Prefs.stepGoal(ctx) - day.totalSteps
            if (h >= 15 && day.totalSteps > 0 && steps in 1..4000)
                out += Insight(ctx.getString(R.string.now_steps, "%,d".format(steps), ceil(steps / 100.0).toInt()), Tone.INFO)
        }
        return out.take(3)
    }

    /** What to do with this measurement, from your recent readings. Null when there is nothing to go on. */
    fun forMetric(ctx: Context, metric: Metric): Insight? {
        val db = HealthDb.get(ctx)
        fun say(id: Int, tone: Tone, vararg args: Any) = Insight(ctx.getString(id, *args), tone)
        fun act(id: Int, tone: Tone, route: String, label: Int, vararg args: Any) = Insight(ctx.getString(id, *args), tone, route, ctx.getString(label))
        return when (metric) {
            Metric.STEPS -> usualSteps(db)?.let { avg ->
                val goal = Prefs.stepGoal(ctx)
                if (avg >= goal) act(R.string.do_steps_goal, Tone.GOOD, "fitness", R.string.now_plan, "%,d".format(avg))
                else {
                    val next = minOf(goal, (avg + 1500) / 500 * 500)
                    say(R.string.do_steps_more, Tone.INFO, "%,d".format(avg), "%,d".format(next), ceil((next - avg) / 100.0).toInt())
                }
            }
            Metric.HEART -> Cardio.restingHr(ctx)?.let { r ->
                act(when { r > 80 -> R.string.do_hr_high; r >= 60 -> R.string.do_hr_normal; else -> R.string.do_hr_low },
                    if (r > 80) Tone.WARN else Tone.GOOD, "fitness", R.string.now_plan, r)
            }
            Metric.SPO2 -> values(db, HealthParser.SPO2, 7).takeIf { it.isNotEmpty() }?.let { s ->
                if (s.count { it.value < 90 } >= 2) say(R.string.do_spo2_low, Tone.WARN) else say(R.string.do_spo2_ok, Tone.GOOD)
            }
            Metric.STRESS -> stressPeak(db)?.let {
                act(R.string.do_stress_peak, Tone.INFO, "breathe/sigh", R.string.action_sigh, "%02d:00".format(it))
            } ?: act(R.string.do_stress, Tone.INFO, "breathe/sigh", R.string.action_sigh)
            Metric.HRV -> {
                val usual = values(db, HealthParser.HRV, 30).map { it.value }
                val recent = values(db, HealthParser.HRV, 2).map { it.value }
                if (usual.size < 5 || recent.isEmpty()) null
                else when {
                    recent.average() < usual.average() * 0.9 -> act(R.string.do_hrv_low, Tone.WARN, "breathe/coherent", R.string.action_coherent)
                    recent.average() > usual.average() * 1.05 -> act(R.string.do_hrv_high, Tone.GOOD, "fitness", R.string.now_plan)
                    else -> say(R.string.do_hrv_usual, Tone.GOOD)
                }
            }
            Metric.BREATHING -> values(db, HealthParser.BREATHING, 7).map { it.value }.takeIf { it.isNotEmpty() }?.let {
                if (it.average().roundToInt() in 12..20) say(R.string.do_breathing_ok, Tone.GOOD) else say(R.string.do_breathing_out, Tone.INFO)
            }
            Metric.NOISE -> values(db, HealthParser.NOISE, 7).takeIf { it.isNotEmpty() }?.let { s ->
                if (s.any { it.value >= 85 }) say(R.string.do_noise_loud, Tone.WARN) else say(R.string.do_noise_ok, Tone.GOOD)
            }
            Metric.ENERGY -> values(db, HealthParser.ENERGY, 1).lastOrNull()?.let {
                when {
                    it.value < 30 -> act(R.string.ins_energy_low, Tone.WARN, "breathe/sigh", R.string.action_sigh)
                    it.value < 60 -> say(R.string.ins_energy_mid, Tone.INFO)
                    else -> act(R.string.ins_energy_high, Tone.GOOD, "fitness", R.string.now_plan)
                }
            }
            Metric.SLEEP -> act(R.string.do_sleep, Tone.INFO, "workout/wind_down", R.string.action_wind_down)
        }
    }
}
