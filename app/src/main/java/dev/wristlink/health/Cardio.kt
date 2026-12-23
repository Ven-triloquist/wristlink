package dev.wristlink.health

import android.content.Context
import dev.wristlink.Prefs
import java.time.Year
import kotlin.math.roundToInt

/**
 * Heart-and-lungs numbers WristLink works out itself, the way sports apps do: resting heart rate
 * from the all-day readings, and cardio fitness (VO2 max, ml of oxygen per kg per minute) either
 * from brisk walks (see WalkAnalysis) or, until there are some, from resting and highest heart rate.
 */
object Cardio {
    /** Used for cardio load until there are enough all-day readings to estimate yours. */
    const val DEFAULT_REST = 65

    /** Average of the lowest tenth of the last 14 days' heart-rate readings (as on the heart-rate page). */
    fun restingHr(ctx: Context, untilS: Long = System.currentTimeMillis() / 1000, days: Int = 14): Int? {
        val values = HealthDb.get(ctx).samplesBetween(HealthParser.HEART_RATE, untilS - days * 86_400L, untilS).map { it.value }
        if (values.size < 50) return null
        val sorted = values.sorted()
        return sorted.take((sorted.size / 10).coerceAtLeast(1)).average().roundToInt()
    }

    /** Your details plus the resting heart rate, for WalkAnalysis. */
    fun profile(ctx: Context): WalkAnalysis.Profile {
        val year = Prefs.birthYear(ctx)
        return WalkAnalysis.Profile(
            age = year.takeIf { it > 0 }?.let { Year.now().value - it },
            weightKg = Prefs.weight10(ctx).takeIf { it > 0 }?.let { it / 10.0 },
            female = when (Prefs.sex(ctx)) { "f" -> true; "m" -> false; else -> null },
            restHr = restingHr(ctx),
        )
    }

    /** Uth et al. (2004, 2005): VO2 max ≈ 15.3 (men) or 14.5 (women) × highest ÷ resting heart rate. A rough first estimate. */
    fun fromResting(hrMax: Int, rest: Int, female: Boolean) = (if (female) 14.5 else 15.3) * hrMax / rest

    enum class Level { VERY_LOW, LOW, BELOW_AVERAGE, AVERAGE, GOOD, VERY_GOOD, EXCELLENT }

    // Lower bounds of every level from LOW up, per 5-year age group from 20 (Shvartz & Reibold 1990, as printed
    // in Casio's G-Shock manual 3475). Under 20 uses 20–24, over 64 uses 60–64. Until 0.24.0 the labels sat one
    // level too high.
    private val MEN = listOf(
        intArrayOf(32, 38, 44, 51, 57, 63), intArrayOf(31, 36, 43, 49, 54, 60), intArrayOf(29, 35, 41, 46, 52, 57),
        intArrayOf(28, 33, 39, 44, 49, 55), intArrayOf(26, 32, 36, 42, 47, 52), intArrayOf(25, 30, 35, 40, 44, 49),
        intArrayOf(24, 28, 33, 37, 42, 47), intArrayOf(22, 27, 31, 35, 40, 44), intArrayOf(21, 25, 29, 33, 37, 41),
    )
    private val WOMEN = listOf(
        intArrayOf(27, 32, 37, 42, 47, 52), intArrayOf(26, 31, 36, 41, 45, 50), intArrayOf(25, 30, 34, 38, 43, 47),
        intArrayOf(24, 28, 32, 36, 41, 45), intArrayOf(22, 26, 30, 34, 38, 42), intArrayOf(21, 24, 28, 32, 36, 39),
        intArrayOf(19, 23, 26, 30, 33, 37), intArrayOf(18, 21, 24, 28, 31, 34), intArrayOf(16, 19, 22, 25, 28, 31),
    )

    /** From which VO2 max each level starts, for this age and sex: LOW, BELOW_AVERAGE, … EXCELLENT. */
    fun bounds(age: Int, female: Boolean): IntArray = (if (female) WOMEN else MEN)[((age - 20) / 5).coerceIn(0, 8)]

    fun level(vo2: Int, age: Int, female: Boolean): Level = Level.entries[bounds(age, female).indexOfLast { vo2 >= it } + 1]

    /** What helps most now, from the average week: get going, do more, add hard minutes, or keep it up. */
    enum class Step { START, BUILD, ADD_HARD, KEEP }

    fun nextStep(moderatePerWeek: Int, hardPerWeek: Int): Step {
        val counted = moderatePerWeek + 2 * hardPerWeek // as the weekly goal counts them
        return when {
            counted < 75 -> Step.START
            counted < 150 -> Step.BUILD
            hardPerWeek < 15 -> Step.ADD_HARD
            else -> Step.KEEP
        }
    }

    /** Heart rates for a moderate (40–59% of the heart-rate reserve) and a hard effort (60–85%), as ACSM does. */
    fun moderateRange(hrMax: Int, rest: Int) = at(hrMax, rest, 0.40)..at(hrMax, rest, 0.60) - 1
    fun hardRange(hrMax: Int, rest: Int) = at(hrMax, rest, 0.60)..at(hrMax, rest, 0.85)
    private fun at(hrMax: Int, rest: Int, share: Double) = (rest + share * (hrMax - rest)).roundToInt()

    /** Cardio load of one session, labelled light / moderate / hard / very hard. */
    fun loadLevel(load: Double) = when {
        load < 30 -> 0
        load < 70 -> 1
        load < 140 -> 2
        else -> 3
    }
}
