package dev.wristlink.health

import kotlin.math.roundToInt

/**
 * Train hard, normal day or take it easy: last night and yesterday against your own earlier nights. No score:
 * a number would look more exact than this is. The limits are rules of thumb, not a medical judgement.
 */
object Readiness {
    enum class Level { TRAIN, NORMAL, EASY, /** fewer than [MIN_NIGHTS] earlier nights */ LEARNING, /** watch not worn last night, or not synced */ NO_NIGHT }
    enum class Sign { REST_UP, HRV_LOW, SLEEP_SHORT, TRAINED }

    /** Resting heart rate and average HRV of one night. */
    class Night(val rest: Int, val hrv: Double?)

    class Result(val level: Level, val signs: Set<Sign> = emptySet(), val rest: Int = 0, val usualRest: Int = 0, val nightsLeft: Int = 0)

    const val MIN_NIGHTS = 3
    /** A night runs from midnight to this hour. */
    const val NIGHT_END_H = 8

    /** Null when the watch was off: readings needed in at least 4 of the 6 hours after midnight. */
    fun night(hr: List<HealthParser.Sample>, hrv: List<HealthParser.Sample>, hourOf: (Long) -> Int): Night? {
        if (hr.map { hourOf(it.time) }.filter { it < 6 }.distinct().size < 4) return null
        val low = hr.map { it.value }.sorted()
        return Night(low.take((low.size / 10).coerceAtLeast(1)).average().roundToInt(), hrv.takeIf { it.size >= 2 }?.map { it.value }?.average())
    }

    /** [trained] = a hard cardio load yesterday; [sleepMin] is null when the watch gave no sleep. */
    fun judge(last: Night?, before: List<Night>, sleepMin: Int?, trained: Boolean): Result {
        if (last == null) return Result(Level.NO_NIGHT)
        if (before.size < MIN_NIGHTS) return Result(Level.LEARNING, nightsLeft = MIN_NIGHTS - before.size)
        val usual = before.map { it.rest }.sorted()[before.size / 2]
        val up = last.rest - usual
        val usualHrv = before.mapNotNull { it.hrv }.takeIf { it.size >= MIN_NIGHTS }?.average()
        val signs = buildSet {
            if (up >= 6) add(Sign.REST_UP)
            if (last.hrv != null && usualHrv != null && last.hrv < usualHrv * 0.9) add(Sign.HRV_LOW)
            if (sleepMin != null && sleepMin < 6 * 60) add(Sign.SLEEP_SHORT)
            if (trained) add(Sign.TRAINED)
        }
        val level = when {
            signs.size >= 2 || up >= 10 || (sleepMin != null && sleepMin < 5 * 60) -> Level.EASY
            // Without sleep there is no telling whether the night was long enough for a hard workout.
            signs.isEmpty() && up <= 2 && sleepMin != null && sleepMin >= 6 * 60 + 30 -> Level.TRAIN
            else -> Level.NORMAL
        }
        return Result(level, signs, last.rest, usual)
    }
}
