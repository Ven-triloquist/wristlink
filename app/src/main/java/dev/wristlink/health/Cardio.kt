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

    /** Uth et al. (2004): VO2 max ≈ 15.3 × highest ÷ resting heart rate. A rough first estimate. */
    fun fromResting(hrMax: Int, rest: Int) = 15.3 * hrMax / rest

    enum class Level { POOR, FAIR, AVERAGE, GOOD, VERY_GOOD, EXCELLENT }

    // Lower bounds of fair, average, good, very good and excellent, per 5-year age group from 20
    // (Shvartz & Reibold 1990, the table most fitness apps use). Under 20 uses 20–24, over 64 uses 60–65.
    private val MEN = listOf(
        intArrayOf(32, 38, 44, 51, 57), intArrayOf(31, 36, 43, 49, 54), intArrayOf(29, 35, 41, 46, 52),
        intArrayOf(28, 33, 39, 44, 49), intArrayOf(26, 32, 36, 42, 47), intArrayOf(25, 30, 35, 40, 44),
        intArrayOf(24, 28, 33, 37, 42), intArrayOf(22, 27, 31, 35, 40), intArrayOf(21, 25, 29, 33, 37),
    )
    private val WOMEN = listOf(
        intArrayOf(27, 32, 37, 42, 47), intArrayOf(26, 31, 36, 41, 45), intArrayOf(25, 30, 34, 38, 43),
        intArrayOf(24, 28, 32, 36, 41), intArrayOf(22, 26, 30, 34, 38), intArrayOf(21, 24, 28, 32, 36),
        intArrayOf(19, 23, 26, 30, 33), intArrayOf(18, 21, 24, 28, 31), intArrayOf(16, 19, 22, 25, 28),
    )

    fun level(vo2: Double, age: Int, female: Boolean): Level {
        val row = (if (female) WOMEN else MEN)[((age - 20) / 5).coerceIn(0, 8)]
        val i = row.indexOfLast { vo2 >= it }
        return Level.entries[i + 1]
    }

    /** Cardio load of one session, labelled light / moderate / hard / very hard. */
    fun loadLevel(load: Double) = when {
        load < 30 -> 0
        load < 70 -> 1
        load < 140 -> 2
        else -> 3
    }
}
