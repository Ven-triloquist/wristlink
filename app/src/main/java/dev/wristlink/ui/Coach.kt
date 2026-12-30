package dev.wristlink.ui

import android.content.Context
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.health.Cardio
import dev.wristlink.health.HealthDb
import dev.wristlink.health.HealthParser
import dev.wristlink.health.Readiness
import dev.wristlink.health.WalkAnalysis
import dev.wristlink.health.Water
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.pow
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

    /** HRV below or above your own average by this much means something; in between is normal variation. */
    const val HRV_LOW = 0.9
    const val HRV_HIGH = 1.05

    /** At most three things worth doing now, the most important first. */
    fun now(ctx: Context, day: DayHealth, week: ExerciseWeek): List<Insight> {
        val db = HealthDb.get(ctx)
        val h = LocalTime.now().hour
        val out = ArrayList<Insight>()

        if (values(db, HealthParser.SPO2, 1).count { it.value < 90 } >= 2)
            out += Insight(ctx.getString(R.string.now_spo2), Tone.WARN, "metric/SPO2", ctx.getString(R.string.now_look), ctx.getString(R.string.now_spo2_title), urgent = true)

        // A fast heart without a reason in the last two hours: say it while it matters.
        val sessions = loadActivities(ctx).filter { !it.breathing }.map { it.start..it.end }
        day.heartRate.filter { it.time > now() - 2 * 3600 && it.value >= 100 && around(it.time, sessions, day.steps) == Around.STILL }
            .maxByOrNull { it.value }?.let {
                out += Insight(ctx.getString(R.string.now_hr_still, it.value, clock(it.time)), Tone.WARN, "breathe/sigh", ctx.getString(R.string.action_sigh),
                    ctx.getString(R.string.now_hr_still_title), urgent = true)
            }

        // From breakfast to the evening: the day's answer first, then what's left to do.
        val ready = if (h in 6..20) readiness(ctx) else null
        val known = ready?.takeIf { it.level != Readiness.Level.NO_NIGHT && it.level != Readiness.Level.LEARNING }
        val easy = known?.level == Readiness.Level.EASY
        known?.let { out += it.insight }

        val energy = day.energy.lastOrNull()?.takeIf { it.time > now() - 3 * 3600 }?.value
        val restNow = Cardio.restingHr(ctx, days = 2)
        val restUsual = Cardio.restingHr(ctx)
        val tired = when {
            energy != null && energy < 30 && !easy && (known == null || h >= 12) ->
                Insight(ctx.getString(R.string.now_energy_low, energy), Tone.WARN, "breathe/sigh", ctx.getString(R.string.action_sigh), ctx.getString(R.string.now_energy_low_title))
            known == null && restNow != null && restUsual != null && restNow >= restUsual + 6 ->
                Insight(ctx.getString(R.string.now_rest_high, restNow, restUsual), Tone.WARN, "metric/HEART", ctx.getString(R.string.now_look), ctx.getString(R.string.now_rest_high_title), discreet = true)
            else -> null
        }
        tired?.let { out += it }

        val peak = stressPeak(db)
        if (peak != null && (h == peak || h == peak - 1))
            out += Insight(ctx.getString(R.string.now_stress, "%02d:00".format(peak)), Tone.INFO, "breathe/sigh", ctx.getString(R.string.action_sigh),
                ctx.getString(R.string.now_stress_title, "%02d:00".format(peak)), discreet = true)

        if (h >= 21 || h < 5) out += Insight(ctx.getString(R.string.now_evening), Tone.INFO, "breathe/relax", ctx.getString(R.string.action_relax), ctx.getString(R.string.now_evening_title))
        else if (tired == null && !easy) {
            val left = Prefs.exerciseGoal(ctx) - week.weekMin
            val days = 8 - LocalDate.now().dayOfWeek.value
            val perDay = ceil(left / days.toDouble()).toInt()
            val plan = ctx.getString(R.string.now_plan)
            fun walk(min: String) = ctx.getString(R.string.now_walk_title, min)
            out += when {
                left <= 0 -> Insight(ctx.getString(R.string.now_week_done, week.weekMin), Tone.GOOD, "fitness", plan, ctx.getString(R.string.now_week_done_title))
                perDay > 45 -> Insight(ctx.getString(R.string.now_week_behind, left), Tone.INFO, "fitness", plan, walk("20–30"))
                days == 1 -> Insight(ctx.getString(R.string.now_week_last, left), Tone.INFO, "fitness", plan, walk("$left"))
                else -> Insight(ctx.getString(R.string.now_week, left, days, perDay), Tone.INFO, "fitness", plan, walk("$perDay"))
            }
            val steps = Prefs.stepGoal(ctx) - day.totalSteps
            if (h >= 15 && day.totalSteps > 0 && steps in 1..4000)
                out += Insight(ctx.getString(R.string.now_steps, "%,d".format(steps), ceil(steps / 100.0).toInt()), Tone.INFO,
                    title = ctx.getString(R.string.now_steps_title, "%,d".format(steps)))
        }
        // Why there is no answer today only matters in the morning, and only if there's room.
        if (known == null && h < 12) ready?.let { out += it.insight }
        return out.take(3)
    }

    /** Today's advice: [text] gives the reasons and what to do, [watchText] only what to do. */
    class Ready(val level: Readiness.Level, val title: String, val text: String, val watchText: String, val insight: Insight)

    fun readiness(ctx: Context): Ready {
        val db = HealthDb.get(ctx)
        val z = ZoneId.systemDefault()
        val today = LocalDate.now()
        fun night(d: LocalDate): Readiness.Night? {
            val a = d.atStartOfDay(z).toEpochSecond(); val b = d.atTime(Readiness.NIGHT_END_H, 0).atZone(z).toEpochSecond()
            return Readiness.night(db.samplesBetween(HealthParser.HEART_RATE, a, b), db.samplesBetween(HealthParser.HRV, a, b), ::hour)
        }
        val profile = Cardio.profile(ctx)
        val yesterday = today.minusDays(1).atStartOfDay(z).toEpochSecond()..<today.atStartOfDay(z).toEpochSecond()
        val loads = loadActivities(ctx).filter { it.hasDetail && it.start in yesterday }
            .mapNotNull { a -> WalkAnalysis.analyse(a.route, a.workout, a.start, a.end, profile).cardioLoad?.let { a.title to it } }
        val trained = Cardio.loadLevel(loads.sumOf { it.second }) >= 2
        val sleep = db.sleep(today)?.totalMin?.takeIf { it > 0 }
        val r = Readiness.judge(night(today), (1L..30L).mapNotNull { night(today.minusDays(it)) }, sleep, trained)

        val why = r.signs.map {
            when (it) {
                Readiness.Sign.REST_UP -> ctx.getString(R.string.ready_why_rest, r.rest, r.usualRest)
                Readiness.Sign.HRV_LOW -> ctx.getString(R.string.ready_why_hrv)
                Readiness.Sign.SLEEP_SHORT -> ctx.getString(R.string.ready_why_sleep, duration(sleep ?: 0))
                Readiness.Sign.TRAINED -> ctx.getString(R.string.ready_why_trained, loads.maxBy { l -> l.second }.first)
            }
        }
        fun ready(title: Int, reasons: List<String>, todo: String, tone: Tone, action: String? = null, label: Int = 0): Ready {
            val t = ctx.getString(title); val text = (reasons + todo).joinToString(" ")
            return Ready(r.level, t, text, todo, Insight(text, tone, action, if (label != 0) ctx.getString(label) else null, t))
        }
        return when (r.level) {
            Readiness.Level.TRAIN -> ready(R.string.ready_train_title, listOf(ctx.getString(R.string.ready_why_rested, r.rest)), ctx.getString(R.string.ready_train), Tone.GOOD, "fitness", R.string.now_plan)
            Readiness.Level.NORMAL -> ready(R.string.ready_normal_title, why.ifEmpty {
                listOf(when {
                    sleep == null -> ctx.getString(R.string.ready_why_no_sleep)
                    sleep < 6 * 60 + 30 -> ctx.getString(R.string.ready_why_sleep_bit, duration(sleep))
                    else -> ctx.getString(R.string.ready_why_rest_bit, r.rest, r.usualRest)
                })
            }, ctx.getString(R.string.ready_normal), Tone.INFO)
            Readiness.Level.EASY -> ready(R.string.ready_easy_title, why, ctx.getString(R.string.ready_easy), Tone.WARN, "breathe/coherent", R.string.action_coherent)
            Readiness.Level.LEARNING -> ready(R.string.ready_learning_title, emptyList(), ctx.getString(R.string.ready_learning, r.nightsLeft), Tone.INFO)
            Readiness.Level.NO_NIGHT -> ready(R.string.ready_none_title, emptyList(), ctx.getString(R.string.ready_none), Tone.INFO)
        }
    }

    /** Up and about: 200 steps since 4:00. A trip to the bathroom is far less. */
    fun isUp(ctx: Context) = HealthDb.get(ctx)
        .stepsBetween(LocalDate.now().atTime(4, 0).atZone(ZoneId.systemDefault()).toEpochSecond(), now() + 1).sumOf { it.steps } >= 200

    /** What was going on around a reading. */
    enum class Around { EXERCISE, MOVING, STILL }

    /** A session counts until 20 minutes after it, while the heart is still settling. Steps come per 15 minutes. */
    fun around(t: Long, sessions: List<LongRange>, steps: List<HealthParser.StepSlot>): Around = when {
        sessions.any { t >= it.first - 300 && t <= it.last + 1200 } -> Around.EXERCISE
        steps.filter { it.time > t - 1800 && it.time <= t + 300 }.sumOf { it.steps } >= 150 -> Around.MOVING
        else -> Around.STILL
    }

    /** A heart rate of 100 or more in the last day without a workout or walking around it. */
    private fun highWhileStill(ctx: Context, db: HealthDb): Boolean {
        val high = values(db, HealthParser.HEART_RATE, 1).filter { it.value >= 100 }
        if (high.isEmpty()) return false
        val sessions = loadActivities(ctx).filter { !it.breathing }.map { it.start..it.end }
        val steps = db.stepsBetween(now() - DAY - 1800, now() + 1)
        return high.any { around(it.time, sessions, steps) == Around.STILL }
    }

    /** How many minutes a day ears can take at this level: 8 hours at 85 dB, half as long for every 3 dB more (NIOSH). */
    fun safeNoiseMinutes(db: Int): Int = (480 / 2.0.pow((db - 85) / 3.0)).roundToInt().coerceAtLeast(1)

    /** What the number is and what is normal. */
    fun meaning(metric: Metric): Int = when (metric) {
        Metric.STEPS -> R.string.mean_steps
        Metric.HEART -> R.string.mean_heart
        Metric.SLEEP -> R.string.mean_sleep
        Metric.SPO2 -> R.string.mean_spo2
        Metric.STRESS -> R.string.mean_stress
        Metric.HRV -> R.string.mean_hrv
        Metric.BREATHING -> R.string.mean_breathing
        Metric.NOISE -> R.string.mean_noise
        Metric.ENERGY -> R.string.mean_energy
        Metric.WATER -> R.string.mean_water
    }

    /** Why the number looks the way it does in this period, from what else was measured then. */
    fun why(ctx: Context, metric: Metric, period: Period, end: LocalDate): List<String> {
        val db = HealthDb.get(ctx)
        val z = ZoneId.systemDefault()
        val from = end.minusDays(period.days - 1L).atStartOfDay(z).toEpochSecond()
        val to = end.plusDays(1).atStartOfDay(z).toEpochSecond()
        val s = if (metric.sampleType != 0) db.samplesBetween(metric.sampleType, from, to) else emptyList()
        if (metric.sampleType != 0 && s.isEmpty()) return emptyList()
        val steps = db.stepsBetween(from - 1800, to)
        val done = loadActivities(ctx).filter { !it.breathing }
        val sessions = done.map { it.start..it.end }
        val out = ArrayList<String>()
        fun g(id: Int, vararg args: Any) = ctx.getString(id, *args)
        fun at(t: Long) = if (period == Period.DAY) clock(t)
            else shortDay(Instant.ofEpochSecond(t).atZone(z).toLocalDate()) + " " + clock(t)
        fun titleAt(t: Long) = done.first { t >= it.start - 300 && t <= it.end + 1200 }.title
        fun average(type: Int, a: Long, b: Long) = db.samplesBetween(type, a, b).takeIf { it.size >= 5 }?.map { it.value }?.average()
        /** This period's stress against the four weeks before it, only when clearly higher. */
        fun stressUp(): String? {
            val here = average(HealthParser.STRESS, from, to) ?: return null
            val usual = average(HealthParser.STRESS, from - 28 * DAY, from) ?: return null
            return if (here >= usual + 6) g(R.string.why_stress_up, here.roundToInt(), usual.roundToInt()) else null
        }

        when (metric) {
            Metric.STEPS -> {
                val month = db.stepsBetween(to - 28 * DAY, minOf(to, LocalDate.now().atStartOfDay(z).toEpochSecond()))
                    .groupBy { Instant.ofEpochSecond(it.time).atZone(z).toLocalDate() }.mapValues { d -> d.value.sumOf { it.steps } }
                val perWeekday = month.entries.groupBy { it.key.dayOfWeek }.filter { it.value.size >= 2 }.mapValues { d -> d.value.map { it.value }.average() }
                val low = perWeekday.minByOrNull { it.value }
                if (perWeekday.size >= 5 && low != null && low.value < month.values.average() * 0.8)
                    out += g(R.string.why_steps_weekday, low.key.getDisplayName(TextStyle.FULL, Locale.getDefault()), "%,d".format(low.value.roundToInt()),
                        "%,d".format(month.values.average().roundToInt()))
            }
            Metric.HEART -> {
                val peak = s.maxBy { it.value }
                val where = around(peak.time, sessions, steps)
                when (where) {
                    Around.EXERCISE -> out += g(R.string.why_hr_exercise, peak.value, at(peak.time), titleAt(peak.time))
                    Around.MOVING -> out += g(R.string.why_hr_moving, peak.value, at(peak.time))
                    Around.STILL -> if (peak.value < 100) out += g(R.string.why_hr_calm, peak.value, at(peak.time))
                }
                s.filter { it.value >= 100 && around(it.time, sessions, steps) == Around.STILL }.maxByOrNull { it.value }?.let { high ->
                    out += g(R.string.why_hr_still, high.value, at(high.time))
                    db.samplesBetween(HealthParser.STRESS, high.time - 900, high.time + 900).maxOfOrNull { it.value }?.takeIf { it >= 60 }
                        ?.let { out += g(R.string.why_hr_stress, it) }
                }
                val until = minOf(to, now())
                val rest = Cardio.restingHr(ctx, until, 2)
                val usual = Cardio.restingHr(ctx, until - 2 * DAY)
                if (rest != null && usual != null && rest >= usual + 4) {
                    out += g(R.string.why_rest_up, rest, usual)
                    done.filter { it.end in until - 2 * DAY..until && it.seconds >= 20 * 60 }.maxByOrNull { it.end }?.let { out += g(R.string.why_trained, it.title) }
                }
            }
            Metric.SPO2 -> {
                val low = s.filter { it.value < 95 }
                val night = low.count { hour(it.time) < 7 || hour(it.time) >= 23 }
                if (low.isNotEmpty()) out += if (night * 2 > low.size) g(R.string.why_spo2_night, night, low.size) else g(R.string.why_spo2_day, low.size)
            }
            Metric.STRESS -> {
                val peak = s.maxBy { it.value }
                out += if (peak.value < 60) g(R.string.why_stress_calm, peak.value, at(peak.time))
                    else if (around(peak.time, sessions, steps) == Around.STILL) g(R.string.why_stress_still, peak.value, at(peak.time))
                    else g(R.string.why_stress_moving, peak.value, at(peak.time))
                stressUp()?.let { out += it }
            }
            Metric.HRV -> {
                val here = s.map { it.value }.average()
                val usual = average(HealthParser.HRV, from - 30 * DAY, from)
                if (usual != null && here < usual * HRV_LOW) {
                    done.filter { it.end in from - DAY..to && it.seconds >= 20 * 60 }.maxByOrNull { it.end }?.let { out += g(R.string.why_trained, it.title) }
                    stressUp()?.let { out += it }
                    out += g(if (out.isEmpty()) R.string.why_hrv_low else R.string.why_hrv_also)
                }
            }
            Metric.BREATHING -> {
                val a = s.map { it.value }.average().roundToInt()
                if (a > 20) out += g(R.string.why_breathing_high) else if (a < 12) out += g(R.string.why_breathing_low)
            }
            Metric.NOISE -> {
                val loudest = s.maxBy { it.value }
                out += if (loudest.value >= 85) g(R.string.why_noise_loud, loudest.value, at(loudest.time), duration(safeNoiseMinutes(loudest.value)))
                    else g(R.string.why_noise_ok, loudest.value, at(loudest.time))
            }
            Metric.ENERGY -> if (period == Period.DAY) {
                s.firstOrNull { hour(it.time) >= 6 }?.takeIf { hour(it.time) < 10 && it.value < 60 }?.let { out += g(R.string.why_energy_night, it.value) }
                val min = done.filter { it.start in from until to }.sumOf { it.seconds } / 60
                if (min >= 20) out += g(R.string.why_energy_exercise, min)
                stressUp()?.let { out += it }
                if (out.isEmpty()) out += g(R.string.why_energy_normal)
            }
            Metric.SLEEP, Metric.WATER -> Unit
        }
        return out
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
            Metric.HEART -> if (highWhileStill(ctx, db)) act(R.string.do_hr_still, Tone.WARN, "breathe/sigh", R.string.action_sigh)
            else Cardio.restingHr(ctx)?.let { r ->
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
                    recent.average() < usual.average() * HRV_LOW -> act(R.string.do_hrv_low, Tone.WARN, "breathe/coherent", R.string.action_coherent)
                    recent.average() > usual.average() * HRV_HIGH -> act(R.string.do_hrv_high, Tone.GOOD, "fitness", R.string.now_plan)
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
            Metric.WATER -> Water.today(ctx).let { ml ->
                val left = Prefs.waterGoal(ctx) - ml
                if (left <= 0) say(R.string.do_water_done, Tone.GOOD)
                else say(R.string.do_water_left, Tone.INFO, Water.litres(left), ceil(left / Prefs.waterSize(ctx).toDouble()).toInt(), Prefs.waterSize(ctx))
            }
            Metric.SLEEP -> act(R.string.do_sleep, Tone.INFO, "workout/wind_down", R.string.action_wind_down)
        }
    }
}
