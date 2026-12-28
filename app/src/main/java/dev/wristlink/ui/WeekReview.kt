package dev.wristlink.ui

import android.content.Context
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.health.Cardio
import dev.wristlink.health.HealthDb
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.roundToInt

/** The week in a few lines, and the one thing that helps most next week. */
class WeekReview(val title: String, val lines: List<String>, val tip: Insight)

internal enum class WeekTip { REST, SLEEP, EXERCISE, STEPS, WEAR, KEEP }

/** The most important first: signs of tiredness, too little sleep, then moving more. */
internal fun weekTip(min: Int, goal: Int, sleepAvg: Int?, nights: Int, restChange: Int?, steps: Int?, stepGoal: Int): WeekTip = when {
    restChange != null && restChange >= 4 -> WeekTip.REST
    sleepAvg != null && nights >= 3 && sleepAvg < 7 * 60 -> WeekTip.SLEEP
    min < goal -> WeekTip.EXERCISE
    steps != null && steps < stepGoal * 0.8 -> WeekTip.STEPS
    nights < 3 -> WeekTip.WEAR
    else -> WeekTip.KEEP
}

/** The review of the week [day] is in; null when nothing was measured. */
fun loadWeekReview(ctx: Context, day: LocalDate): WeekReview? {
    val db = HealthDb.get(ctx)
    val z = ZoneId.systemDefault()
    val monday = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    fun at(d: LocalDate) = d.atStartOfDay(z).toEpochSecond()
    val from = at(monday); val to = at(monday.plusDays(7)); val before = at(monday.minusDays(7))
    fun stepsPerDay(a: Long, b: Long) = db.stepsBetween(a, b).groupBy { Instant.ofEpochSecond(it.time).atZone(z).toLocalDate() }
        .values.map { d -> d.sumOf { it.steps } }.filter { it > 0 }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
    val week = loadExerciseWeek(ctx, day)
    val steps = stepsPerDay(from, to)
    if (steps == null && week.weekMin == 0) return null
    val stepsBefore = stepsPerDay(before, from)
    // One night per day: an afternoon nap is not a night.
    val nights = db.sleepsBetween(from, to).groupBy { Instant.ofEpochSecond(it.end).atZone(z).toLocalDate() }.values.map { d -> d.maxOf { it.totalMin } }.filter { it >= 120 }
    val sleepAvg = nights.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
    val rest = Cardio.restingHr(ctx, minOf(to, System.currentTimeMillis() / 1000), 7)
    val restBefore = Cardio.restingHr(ctx, from, 7)
    val goal = Prefs.exerciseGoal(ctx)
    val stepGoal = Prefs.stepGoal(ctx)

    val lines = listOfNotNull(
        ctx.getString(if (week.weekMin >= goal) R.string.review_exercise_done else R.string.review_exercise, week.weekMin, goal),
        steps?.let {
            val d = if (stepsBefore == null) 0 else it - stepsBefore
            ctx.getString(when { stepsBefore == null || abs(d) < 500 -> R.string.review_steps; d > 0 -> R.string.review_steps_more; else -> R.string.review_steps_less },
                "%,d".format(it), "%,d".format(abs(d)))
        },
        if (sleepAvg != null) ctx.getString(R.string.review_sleep, duration(sleepAvg), nights.size) else ctx.getString(R.string.review_sleep_none),
        rest?.let {
            val d = if (restBefore == null) 0 else it - restBefore
            ctx.getString(when { restBefore == null || abs(d) < 2 -> R.string.review_rest; d > 0 -> R.string.review_rest_up; else -> R.string.review_rest_down }, it, abs(d))
        },
    )
    // On Monday the reviewed week is last week, and the tip is for the week that just began.
    val over = LocalDate.now() >= monday.plusDays(7)
    fun withWeek(id: Int, vararg a: Any) = ctx.getString(if (over) R.string.review_for_this else R.string.review_for_next, ctx.getString(id, *a))
    val tip = when (weekTip(week.weekMin, goal, sleepAvg, nights.size, if (rest != null && restBefore != null) rest - restBefore else null, steps, stepGoal)) {
        WeekTip.REST -> Insight(withWeek(R.string.review_tip_rest), Tone.WARN)
        WeekTip.SLEEP -> Insight(withWeek(R.string.review_tip_sleep), Tone.WARN, "workout/wind_down", ctx.getString(R.string.action_wind_down))
        WeekTip.EXERCISE -> {
            // A step up from this week, in three goes, not the whole goal at once.
            val next = minOf(goal, week.weekMin + 45)
            Insight(withWeek(R.string.review_tip_exercise, next, (next + 2) / 3), Tone.INFO, "fitness", ctx.getString(R.string.now_plan))
        }
        WeekTip.STEPS -> Insight(withWeek(R.string.review_tip_steps, "%,d".format(minOf(stepGoal, ((steps ?: 0) + 1500) / 500 * 500))), Tone.INFO)
        WeekTip.WEAR -> Insight(withWeek(R.string.review_tip_wear), Tone.INFO)
        WeekTip.KEEP -> Insight(withWeek(R.string.review_tip_keep), Tone.GOOD)
    }
    return WeekReview(ctx.getString(if (over) R.string.review_title_last else R.string.review_title), lines, tip)
}
