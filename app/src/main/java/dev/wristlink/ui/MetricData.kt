package dev.wristlink.ui

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.health.HealthDb
import dev.wristlink.health.HealthParser
import dev.wristlink.health.Water
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class Metric(@StringRes val title: Int, @DrawableRes val icon: Int, val sampleType: Int) {
    STEPS(R.string.steps, R.drawable.ic_steps, 0),
    HEART(R.string.heart_rate, R.drawable.ic_heart, HealthParser.HEART_RATE),
    SLEEP(R.string.sleep, R.drawable.ic_moon, 0),
    SPO2(R.string.blood_oxygen, R.drawable.ic_drop, HealthParser.SPO2),
    STRESS(R.string.stress, R.drawable.ic_bolt, HealthParser.STRESS),
    HRV(R.string.hrv_long, R.drawable.ic_wave, HealthParser.HRV),
    BREATHING(R.string.breathing_rate, R.drawable.ic_air, HealthParser.BREATHING),
    NOISE(R.string.noise, R.drawable.ic_volume, HealthParser.NOISE),
    ENERGY(R.string.energy, R.drawable.ic_battery, HealthParser.ENERGY),
    WATER(R.string.water, R.drawable.ic_glass, HealthParser.WATER);

    val color: Color get() = when (this) {
        STEPS -> MetricColors.steps; HEART -> MetricColors.heart; SLEEP -> MetricColors.sleep; SPO2 -> MetricColors.spo2
        STRESS -> MetricColors.stress; HRV -> MetricColors.hrv; BREATHING -> MetricColors.breathing; NOISE -> MetricColors.noise
        ENERGY -> MetricColors.energy; WATER -> MetricColors.water
    }
    val gradient: List<Color> get() = when (this) {
        STEPS -> Gradients.activity; HEART -> Gradients.heart; SLEEP -> Gradients.sleep; SPO2 -> Gradients.spo2
        STRESS -> Gradients.stress; HRV -> Gradients.hrv; BREATHING -> Gradients.breathing; NOISE -> Gradients.noise
        ENERGY -> Gradients.energy; WATER -> Gradients.water
    }
    /** Fixed chart scale, where it makes sense. */
    val fixedRange: Pair<Int, Int>? get() = when (this) {
        SPO2 -> 80 to 100; STRESS, ENERGY -> 0 to 100; else -> null
    }
}

enum class Period(val days: Int, @StringRes val label: Int) { DAY(1, R.string.period_day), WEEK(7, R.string.period_week), MONTH(30, R.string.period_month) }

/** One bar/point of the chart: an hour (day view) or a day (week and month view). */
class Bucket(
    val date: LocalDate, val hour: Int?, val value: Float?, val min: Int? = null, val max: Int? = null,
    val stages: List<Pair<Int, Int>>? = null,
)

enum class Tone { GOOD, INFO, WARN }

/** [urgent]: a reading to look at right away, shown in full at the top of Today. [discreet]: not for the home screen widget. */
class Insight(
    val text: String, val tone: Tone, val action: String? = null, val actionLabel: String? = null, val title: String? = null,
    val urgent: Boolean = false, val discreet: Boolean = false,
)

class Stat(val label: String, val value: String)

class MetricData(
    val headline: String,
    val unit: String,
    val caption: String,
    val stats: List<Stat>,
    val buckets: List<Bucket>,
    val samples: List<HealthParser.Sample>,
    val sleep: HealthParser.SleepSession?,
    val stressShares: IntArray?,
    val insights: List<Insight>,
    val empty: Boolean,
)

private val zone: ZoneId get() = ZoneId.systemDefault()
private fun dateOf(epochS: Long): LocalDate = Instant.ofEpochSecond(epochS).atZone(zone).toLocalDate()
private fun startOf(d: LocalDate) = d.atStartOfDay(zone).toEpochSecond()
private fun fmt(n: Int) = "%,d".format(n)
private fun hourRange(h: Int) = "%02d:00–%02d:00".format(h, (h + 1) % 24)
fun shortDay(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEE d MMM"))

/** Average of the lowest tenth of the readings: a simple estimate of resting heart rate. */
fun restingEstimate(values: List<Int>): Int? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    val n = (sorted.size / 10).coerceAtLeast(1)
    return sorted.take(n).average().roundToInt()
}

/** getString with or without format arguments, as one callable. */
private class Strings(private val ctx: Context) {
    // Always formats, so "%%" in a string without arguments still shows as "%".
    operator fun invoke(id: Int, vararg args: Any): String = ctx.getString(id, *args)
}

private fun pct(now: Double, before: Double) = if (before <= 0) null else ((now - before) / before * 100).roundToInt()

fun loadMetric(ctx: Context, metric: Metric, period: Period, end: LocalDate): MetricData {
    val db = HealthDb.get(ctx)
    val start = end.minusDays(period.days - 1L)
    val from = startOf(start)
    val to = startOf(end.plusDays(1))
    val prevFrom = startOf(start.minusDays(period.days.toLong()))
    val days = (0 until period.days).map { start.plusDays(it.toLong()) }
    return when (metric) {
        Metric.STEPS -> steps(ctx, db, period, end, days, from, to, prevFrom)
        Metric.SLEEP -> sleep(ctx, db, period, end, days, from, to, prevFrom)
        Metric.WATER -> water(ctx, db, period, end, days, from, to)
        else -> samples(ctx, db, metric, period, end, days, from, to, prevFrom)
    }
}

// ---------------- steps ----------------

private fun steps(ctx: Context, db: HealthDb, period: Period, end: LocalDate, days: List<LocalDate>, from: Long, to: Long, prevFrom: Long): MetricData {
    val slots = db.stepsBetween(from, to)
    val prev = db.stepsBetween(prevFrom, from)
    val goal = Prefs.stepGoal(ctx)
    val total = slots.sumOf { it.steps }
    val insights = mutableListOf<Insight>()
    val g = Strings(ctx)

    if (period == Period.DAY) {
        val hourly = IntArray(24).also { a -> slots.forEach { a[hourOf(it.time)] += it.steps } }
        val buckets = (0 until 24).map { h -> Bucket(end, h, hourly[h].toFloat()) }
        val km = slots.sumOf { it.distanceM } / 1000.0
        val kcal = slots.sumOf { it.kcal }
        val active = hourly.count { it >= 250 }
        if (total > 0) {
            val peak = hourly.indices.maxBy { hourly[it] }
            insights += Insight(g(R.string.ins_steps_peak, hourRange(peak), fmt(hourly[peak])), Tone.INFO)
            when {
                total >= goal -> insights += Insight(g(R.string.ins_steps_goal_reached, fmt(total - goal)), Tone.GOOD)
                end == LocalDate.now() -> insights += Insight(g(R.string.ins_steps_to_go, fmt(goal - total)), Tone.INFO)
                else -> insights += Insight(g(R.string.ins_steps_short, fmt(goal - total)), Tone.INFO)
            }
            // Longest stretch of daytime hours with hardly any steps.
            val lastHour = if (end == LocalDate.now()) java.time.LocalTime.now().hour - 1 else 20
            var best = 0; var bestStart = 0; var run = 0
            for (h in 8..lastHour.coerceAtMost(20)) {
                if (hourly[h] < 100) { run++; if (run > best) { best = run; bestStart = h - run + 1 } } else run = 0
            }
            if (best >= 3) insights += Insight(
                g(R.string.ins_steps_inactive, best, "%02d:00".format(bestStart), "%02d:00".format(bestStart + best)), Tone.WARN,
                "workout/desk_break", g(R.string.action_desk_break),
            )
            val before = prev.sumOf { it.steps }
            pct(total.toDouble(), before.toDouble())?.let { p ->
                if (abs(p) >= 5) insights += Insight(
                    if (p > 0) g(R.string.ins_more_than_yesterday, p) else g(R.string.ins_less_than_yesterday, -p),
                    if (p > 0) Tone.GOOD else Tone.INFO,
                )
            }
        }
        return MetricData(
            fmt(total), g(R.string.steps_unit), g(R.string.pct_of_goal, (100 * total / goal.coerceAtLeast(1)), fmt(goal)),
            listOf(Stat(g(R.string.distance), "%.2f km".format(km)), Stat(g(R.string.calories), "${fmt(kcal)} kcal"), Stat(g(R.string.active_hours), "$active")),
            buckets, emptyList(), null, null, insights, slots.isEmpty(),
        )
    }

    val perDay = slots.groupBy { dateOf(it.time) }.mapValues { e -> e.value.sumOf { it.steps } }
    val buckets = days.map { d -> Bucket(d, null, perDay[d]?.toFloat()) }
    val withData = perDay.filterKeys { it in days }
    val avg = if (withData.isEmpty()) 0 else withData.values.average().roundToInt()
    val goalDays = withData.count { it.value >= goal }
    val bestDay = withData.maxByOrNull { it.value }
    if (withData.isNotEmpty()) {
        insights += Insight(g(R.string.ins_goal_days, goalDays, withData.size),
            if (goalDays * 2 >= withData.size) Tone.GOOD else Tone.INFO)
        bestDay?.let { insights += Insight(g(R.string.ins_best_day, shortDay(it.key), fmt(it.value)), Tone.INFO) }
        val prevDays = prev.groupBy { dateOf(it.time) }.mapValues { e -> e.value.sumOf { it.steps } }
        if (prevDays.isNotEmpty()) pct(avg.toDouble(), prevDays.values.average())?.let { p ->
            if (abs(p) >= 5) insights += Insight(
                if (p > 0) g(R.string.ins_more_than_prev, p) else g(R.string.ins_less_than_prev, -p),
                if (p > 0) Tone.GOOD else Tone.INFO,
            )
        }
        if (avg < 5000) insights += Insight(g(R.string.ins_steps_low_avg), Tone.WARN, "workout/energizer", g(R.string.action_energizer))
    }
    return MetricData(
        fmt(avg), g(R.string.steps_unit), g(R.string.daily_average),
        listOf(
            Stat(g(R.string.total), fmt(withData.values.sum())),
            Stat(g(R.string.best_day), bestDay?.let { fmt(it.value) } ?: "–"),
            Stat(g(R.string.goal_reached), "$goalDays/${withData.size}"),
        ),
        buckets, emptyList(), null, null, insights, withData.isEmpty(),
    )
}

// ---------------- water ----------------

private fun water(ctx: Context, db: HealthDb, period: Period, end: LocalDate, days: List<LocalDate>, from: Long, to: Long): MetricData {
    val g = Strings(ctx)
    val s = db.samplesBetween(HealthParser.WATER, from, to)
    val goal = Prefs.waterGoal(ctx)
    val unit = g(R.string.litres_unit)
    fun litres(ml: Int) = g(R.string.litres_n, Water.litres(ml))
    if (period == Period.DAY) {
        val hourly = IntArray(24).also { a -> s.forEach { a[hourOf(it.time)] += it.value } }
        val total = hourly.sum()
        return MetricData(
            Water.litres(total), unit, g(R.string.pct_of_goal, 100 * total / goal, litres(goal)),
            if (s.isEmpty()) emptyList() else listOf(Stat(g(R.string.water_times), "${s.size}"), Stat(g(R.string.water_last), clock(s.last().time))),
            (0 until 24).map { h -> Bucket(end, h, hourly[h].toFloat()) }, emptyList(), null, null, emptyList(), s.isEmpty(),
        )
    }
    val perDay = s.groupBy { dateOf(it.time) }.mapValues { e -> e.value.sumOf { it.value } }
    // Only days you tracked: a day without taps says nothing about what you drank. Today counts once its target is reached.
    val done = perDay.filter { it.key != LocalDate.now() || it.value >= goal }
    val reached = done.count { it.value >= goal }
    val shown = done.ifEmpty { perDay }
    val insights = mutableListOf<Insight>()
    if (done.isNotEmpty()) insights += Insight(g(R.string.ins_water_days, reached, done.size), if (reached * 2 >= done.size) Tone.GOOD else Tone.INFO)
    if (done.size >= 3) done.minBy { it.value }.let { insights += Insight(g(R.string.ins_water_low, shortDay(it.key), litres(it.value)), Tone.INFO) }
    return MetricData(
        Water.litres(shown.values.let { if (it.isEmpty()) 0 else it.average().roundToInt() }), unit, g(R.string.water_average),
        listOf(Stat(g(R.string.water_days), "${perDay.size}"), Stat(g(R.string.goal_reached), "$reached/${shown.size}")),
        days.map { Bucket(it, null, perDay[it]?.toFloat()) }, emptyList(), null, null, insights, perDay.isEmpty(),
    )
}

// ---------------- heart rate, SpO2, stress, HRV, breathing ----------------

private fun samples(ctx: Context, db: HealthDb, metric: Metric, period: Period, end: LocalDate, days: List<LocalDate>, from: Long, to: Long, prevFrom: Long): MetricData {
    val g = Strings(ctx)
    val s = db.samplesBetween(metric.sampleType, from, to)
    val prev = db.samplesBetween(metric.sampleType, prevFrom, from)
    val values = s.map { it.value }
    val insights = mutableListOf<Insight>()

    val buckets = if (period == Period.DAY) {
        val byHour = s.groupBy { hourOf(it.time) }
        (0 until 24).map { h ->
            val v = byHour[h]?.map { it.value }
            Bucket(end, h, v?.average()?.toFloat(), v?.min(), v?.max())
        }
    } else {
        val byDay = s.groupBy { dateOf(it.time) }
        days.map { d ->
            val v = byDay[d]?.map { it.value }
            Bucket(d, null, v?.average()?.toFloat(), v?.min(), v?.max())
        }
    }
    val avg = if (values.isEmpty()) null else values.average().roundToInt()
    val unit = when (metric) {
        Metric.HEART -> "bpm"; Metric.SPO2 -> "%"; Metric.HRV -> "ms"; Metric.BREATHING -> g(R.string.per_min); Metric.NOISE -> "dB"; else -> ""
    }
    val last = s.lastOrNull()
    val headline: String
    val caption: String
    if (period == Period.DAY && last != null && metric in setOf(Metric.HEART, Metric.SPO2, Metric.STRESS, Metric.NOISE, Metric.ENERGY)) {
        headline = "${last.value}"
        caption = g(R.string.latest_at, clock(last.time))
    } else if (metric == Metric.HEART && period != Period.DAY) {
        headline = restingEstimate(values)?.toString() ?: "–"
        caption = g(R.string.resting_estimate)
    } else {
        headline = avg?.toString() ?: "–"
        caption = g(if (period == Period.DAY) R.string.average_today else R.string.average_period)
    }
    var shares: IntArray? = null
    val stats = mutableListOf<Stat>()

    if (values.isNotEmpty()) when (metric) {
        Metric.HEART -> {
            val rest = restingEstimate(values)!!
            stats += Stat(g(R.string.resting), "$rest bpm"); stats += Stat(g(R.string.average), "$avg bpm"); stats += Stat(g(R.string.highest), "${values.max()} bpm")
            insights += Insight(
                g(when { rest < 60 -> R.string.ins_hr_rest_low; rest <= 80 -> R.string.ins_hr_rest_normal; else -> R.string.ins_hr_rest_high }, rest),
                if (rest <= 80) Tone.GOOD else Tone.WARN,
            )
            restingEstimate(prev.map { it.value })?.let { before ->
                val d = rest - before
                // A few beats up is normal from day to day; from 4 on it's worth a look (as Coach.why does).
                if (d <= -2 || d >= 4) insights += Insight(
                    if (d < 0) g(R.string.ins_hr_rest_down, -d) else g(R.string.ins_hr_rest_up, d),
                    if (d < 0) Tone.GOOD else Tone.WARN,
                )
            }
        }
        Metric.SPO2 -> {
            val low = values.min()
            stats += Stat(g(R.string.average), "$avg%"); stats += Stat(g(R.string.lowest), "$low%"); stats += Stat(g(R.string.readings), "${values.size}")
            val under90 = values.count { it < 90 }
            insights += when {
                under90 > 0 -> Insight(g(R.string.ins_spo2_under90, under90), Tone.WARN)
                low < 95 -> Insight(g(R.string.ins_spo2_slightly_low, low), Tone.INFO)
                else -> Insight(g(R.string.ins_spo2_normal), Tone.GOOD)
            }
        }
        Metric.STRESS -> {
            val n = values.size.toFloat()
            shares = intArrayOf(
                (values.count { it < 30 } * 100 / n).roundToInt(), (values.count { it in 30..59 } * 100 / n).roundToInt(),
                (values.count { it in 60..79 } * 100 / n).roundToInt(), (values.count { it >= 80 } * 100 / n).roundToInt(),
            )
            stats += Stat(g(R.string.average), "$avg"); stats += Stat(g(R.string.highest), "${values.max()}"); stats += Stat(g(R.string.relaxed), "${shares[0]}%")
            insights += Insight(g(R.string.ins_stress_relaxed_share, shares[0]), if (shares[0] >= 40) Tone.GOOD else Tone.INFO)
            if (period == Period.DAY) {
                buckets.filter { it.value != null }.maxByOrNull { it.value!! }?.let { b ->
                    insights += Insight(g(R.string.ins_stress_peak_hour, hourRange(b.hour!!)), Tone.INFO)
                }
            } else {
                val withData = buckets.filter { it.value != null }
                if (withData.size >= 2) {
                    val calm = withData.minBy { it.value!! }; val busy = withData.maxBy { it.value!! }
                    insights += Insight(g(R.string.ins_stress_days, shortDay(calm.date), shortDay(busy.date)), Tone.INFO)
                }
            }
        }
        Metric.ENERGY -> {
            stats += Stat(g(R.string.average), "$avg"); stats += Stat(g(R.string.lowest), "${values.min()}"); stats += Stat(g(R.string.highest), "${values.max()}")
        }
        Metric.HRV -> {
            stats += Stat(g(R.string.average), "$avg ms"); stats += Stat(g(R.string.lowest), "${values.min()} ms"); stats += Stat(g(R.string.highest), "${values.max()} ms")
            val base = db.samplesBetween(HealthParser.HRV, from - 30L * 86_400, to).map { it.value }
            if (base.size >= 5 && avg != null) {
                val b = base.average().roundToInt()
                insights += when {
                    avg > b * Coach.HRV_HIGH -> Insight(g(R.string.ins_hrv_above, b), Tone.GOOD)
                    avg < b * Coach.HRV_LOW -> Insight(g(R.string.ins_hrv_below, b), Tone.WARN)
                    else -> Insight(g(R.string.ins_hrv_usual, b), Tone.INFO)
                }
            }
        }
        Metric.BREATHING -> {
            stats += Stat(g(R.string.average), "$avg"); stats += Stat(g(R.string.lowest), "${values.min()}"); stats += Stat(g(R.string.highest), "${values.max()}")
            val a = avg ?: 0
            insights += if (a in 12..20) Insight(g(R.string.ins_breathing_normal, a), Tone.GOOD)
            else Insight(g(R.string.ins_breathing_outside, a), Tone.INFO)
        }
        Metric.NOISE -> {
            // Readings come in pairs about every 15 minutes; count loud quarter-hours.
            val loudQuarters = s.filter { it.value >= 85 }.map { it.time / 900 }.distinct().size
            val loudest = s.maxBy { it.value }
            stats += Stat(g(R.string.average), "$avg dB"); stats += Stat(g(R.string.loudest), "${loudest.value} dB")
            stats += Stat(g(R.string.loud_time), duration(loudQuarters * 15))
            insights += if (loudQuarters > 0) Insight(g(R.string.ins_noise_loud, duration(loudQuarters * 15)), Tone.WARN)
            else Insight(g(R.string.ins_noise_ok), Tone.GOOD)
            val night = s.filter { hourOf(it.time) < 6 }.map { it.value }
            if (period == Period.DAY && night.size >= 4) {
                val n = night.average().roundToInt()
                insights += if (n <= 40) Insight(g(R.string.ins_noise_night_quiet, n), Tone.GOOD) else Insight(g(R.string.ins_noise_night_loud, n), Tone.INFO)
            }
        }
        else -> Unit
    }
    return MetricData(headline, unit, caption, stats, buckets, if (period == Period.DAY) s else emptyList(), null, shares, insights, values.isEmpty())
}

// ---------------- sleep ----------------

private fun sleep(ctx: Context, db: HealthDb, period: Period, end: LocalDate, days: List<LocalDate>, from: Long, to: Long, prevFrom: Long): MetricData {
    val g = Strings(ctx)
    val nights = db.sleepsBetween(from, to).groupBy { dateOf(it.end) }.mapValues { e -> e.value.maxBy { it.totalMin } }
    val prev = db.sleepsBetween(prevFrom, from).groupBy { dateOf(it.end) }.mapValues { e -> e.value.maxBy { it.totalMin } }
    val insights = mutableListOf<Insight>()

    fun share(part: Int, total: Int) = if (total <= 0) 0 else (100f * part / total).roundToInt()

    if (period == Period.DAY) {
        val s = nights[end]
        if (s != null) {
            val t = s.totalMin
            insights += when {
                t < 7 * 60 -> Insight(g(R.string.ins_sleep_short, duration(t)), Tone.WARN, "workout/wind_down", g(R.string.action_wind_down))
                t > 9 * 60 -> Insight(g(R.string.ins_sleep_long, duration(t)), Tone.INFO)
                else -> Insight(g(R.string.ins_sleep_ok, duration(t)), Tone.GOOD)
            }
            val deep = share(s.deepMin, t); val rem = share(s.remMin, t)
            insights += Insight(g(R.string.ins_sleep_deep, deep), if (deep in 13..23) Tone.GOOD else Tone.INFO)
            if (s.remMin > 0) insights += Insight(g(R.string.ins_sleep_rem, rem), if (rem in 20..25) Tone.GOOD else Tone.INFO)
            if (s.awakeMin >= 30) insights += Insight(g(R.string.ins_sleep_awake, duration(s.awakeMin)), Tone.INFO)
            insights += Insight(g(R.string.ins_sleep_times, clock(s.start), clock(s.end)), Tone.INFO)
        }
        val stats = if (s == null) emptyList() else listOfNotNull(
            Stat("${g(R.string.stage_deep)} · ${share(s.deepMin, s.totalMin)}%", duration(s.deepMin)),
            Stat("${g(R.string.stage_rem)} · ${share(s.remMin, s.totalMin)}%", duration(s.remMin)),
            if (s.score > 0) Stat(g(R.string.score), "${s.score}") else Stat(g(R.string.stage_awake), duration(s.awakeMin)),
        )
        return MetricData(
            s?.let { duration(it.totalMin) } ?: "–", "", s?.let { "${clock(it.start)} – ${clock(it.end)}" } ?: g(R.string.no_sleep),
            stats, emptyList(), emptyList(), s, null, insights, s == null,
        )
    }

    val buckets = days.map { d ->
        val n = nights[d]
        Bucket(d, null, n?.totalMin?.div(60f), stages = n?.let { listOf(3 to it.deepMin, 2 to it.lightMin, 4 to it.remMin, 1 to it.awakeMin) })
    }
    val list = nights.filterKeys { it in days }.values.toList()
    var headline = "–"
    val stats = mutableListOf<Stat>()
    if (list.isNotEmpty()) {
        val avg = list.map { it.totalMin }.average().roundToInt()
        headline = duration(avg)
        val enough = list.count { it.totalMin >= 7 * 60 }
        // bedtime as minutes from noon, so 23:30 and 00:30 are close together
        val bed = list.map { (Instant.ofEpochSecond(it.start).atZone(zone).let { z -> z.hour * 60 + z.minute } + 720) % 1440 }
        val bedAvg = bed.average()
        val sd = sqrt(bed.map { (it - bedAvg) * (it - bedAvg) }.average()).roundToInt()
        val bedClock = ((bedAvg.roundToInt() + 720) % 1440).let { "%02d:%02d".format(it / 60, it % 60) }
        val deepPct = share(list.sumOf { it.deepMin }, list.sumOf { it.totalMin })
        stats += Stat(g(R.string.avg_bedtime), bedClock)
        stats += Stat(g(R.string.nights_7h), "$enough/${list.size}")
        stats += Stat(g(R.string.stage_deep), "$deepPct%")
        insights += if (avg >= 7 * 60) Insight(g(R.string.ins_sleep_avg_ok, duration(avg)), Tone.GOOD)
        else Insight(g(R.string.ins_sleep_avg_short, duration(avg)), Tone.WARN, "breathe/relax", g(R.string.action_relax))
        insights += Insight(g(R.string.ins_sleep_nights, enough, list.size), if (enough * 2 >= list.size) Tone.GOOD else Tone.INFO)
        if (list.size >= 3) insights += if (sd > 60) Insight(g(R.string.ins_bedtime_varied, duration(sd)), Tone.WARN)
        else Insight(g(R.string.ins_bedtime_regular, bedClock), Tone.GOOD)
        val before = prev.values.map { it.totalMin }
        if (before.isNotEmpty()) {
            val d = avg - before.average().roundToInt()
            if (abs(d) >= 10) insights += Insight(
                if (d > 0) g(R.string.ins_sleep_more_prev, duration(d)) else g(R.string.ins_sleep_less_prev, duration(-d)),
                if (d > 0) Tone.GOOD else Tone.INFO,
            )
        }
    }
    return MetricData(headline, "", g(R.string.average_per_night), stats, buckets, emptyList(), null, null, insights, list.isEmpty())
}
