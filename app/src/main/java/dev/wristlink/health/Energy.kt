package dev.wristlink.health

import android.content.Context
import dev.wristlink.Prefs
import java.time.Instant
import java.time.Year
import java.time.ZoneId
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Energy level (0–100) worked out from heart rate and stress, per quarter of an hour: calm sleep charges it,
 * being up drains it, and effort or more stress than usual drains it faster. The idea is that of Garmin's
 * Body Battery; the rates are WristLink's own estimate, picked so that a good night ends near full and an
 * ordinary day ends around a third to a half. An indication, nothing medical.
 */
object Energy {
    private const val SLOT_S = 900L
    private const val DAYS = 7
    private const val MIN = 5.0

    /** Recalculates the last days after a sync. The first day only settles the starting level, so it isn't stored. */
    fun update(ctx: Context) {
        val db = HealthDb.get(ctx)
        val now = System.currentTimeMillis() / 1000
        val from = (now - DAYS * 86_400L) / SLOT_S * SLOT_S
        val year = Prefs.birthYear(ctx)
        val out = simulate(
            hr = db.samplesBetween(HealthParser.HEART_RATE, from, now + 1),
            stress = db.samplesBetween(HealthParser.STRESS, from, now + 1),
            rest = Cardio.restingHr(ctx) ?: return,
            hrMax = if (year > 0) WalkAnalysis.maxHrFor(Year.now().value - year) else 185,
            hourOf = { Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).hour },
        )
        val first = (out.firstOrNull() ?: return).time + 86_400
        val keep = out.filter { it.time >= first }.ifEmpty { out }
        db.store(HealthParser.Result(HealthParser.ENERGY, null, keep.size, samples = keep))
    }

    fun simulate(
        hr: List<HealthParser.Sample>, stress: List<HealthParser.Sample>, rest: Int, hrMax: Int, hourOf: (Long) -> Int,
    ): List<HealthParser.Sample> {
        if (hr.isEmpty()) return emptyList()
        val pulse = hr.groupBy { it.time / SLOT_S }.mapValues { e -> e.value.map { it.value }.average() }
        val tense = stress.groupBy { it.time / SLOT_S }.mapValues { e -> e.value.map { it.value }.average() }
        val usual = stress.map { it.value }.sorted().let { it.getOrNull(it.size / 2) } ?: 0
        val out = ArrayList<HealthParser.Sample>()
        var level = 50.0
        for (slot in pulse.keys.min()..pulse.keys.max()) {
            val hour = hourOf(slot * SLOT_S)
            val bpm = pulse[slot]
            val asleep = if (bpm == null) hour < 7 // no readings at night: the watch was off, you most likely slept
                else (hour >= 22 || hour < 9) && bpm <= rest * 1.15
            level += when {
                asleep -> 5.3 * (1 - level / 110)
                bpm == null -> 0.0
                else -> {
                    val effort = ((bpm - rest) / (hrMax - rest).coerceAtLeast(1)).coerceIn(0.0, 1.0)
                    -(0.5 + 10 * effort.pow(1.5) + 0.03 * ((tense[slot] ?: 0.0) - usual).coerceAtLeast(0.0))
                }
            }
            level = level.coerceIn(MIN, 100.0)
            if (bpm != null) out += HealthParser.Sample(HealthParser.ENERGY, slot * SLOT_S, level.roundToInt())
        }
        return out
    }
}
