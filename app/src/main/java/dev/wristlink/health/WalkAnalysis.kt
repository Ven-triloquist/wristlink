package dev.wristlink.health

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * WristLink's own numbers for a walk, worked out from raw readings only: the phone's GPS points
 * (with their times, since 0.21.0) and the watch's heart rate and step rhythm, one reading per
 * 5 s, plus its step count. The watch's own totals (calories, zones, pace) aren't used: they rest
 * on what the watch guesses about you and on the distance the phone sent it.
 */
object WalkAnalysis {
    /** The watch takes one heart-rate and one step-rhythm reading every 5 seconds. */
    const val SAMPLE_S = 5
    /** About 100 steps a minute is where walking becomes moderate exercise (Tudor-Locke et al.). */
    const val BRISK_CADENCE = 100
    /** Brisk walking speed when there is no step rhythm: 4.8 km/h. */
    private const val BRISK_MS = 1.33
    /** Without a resting heart rate: moderate from 64% and hard from 77% of your highest heart rate (ACSM). */
    private const val MODERATE_HR = 0.64
    private const val HARD_HR = 0.77
    /** A gap between GPS points longer than this means you stood still (seconds). */
    private const val STILL_GAP_S = 20
    private const val SPEED_BIN_S = 30

    class Profile(val age: Int?, val weightKg: Double?, val female: Boolean?, val restHr: Int? = null)

    /** Jogging pace; GPS time faster than this counts as vigorous (7 km/h). */
    private const val FAST_MS = 1.94

    class Split(val number: Int, val meters: Int, val seconds: Int) {
        /** Seconds per km. */
        val pace get() = if (meters > 0) (seconds * 1000.0 / meters).roundToInt() else 0
    }

    /** Out of 100: length (40, full at 30 min), brisk (40, share of moving time), kept moving (20). */
    class Score(val total: Int, val length: Int, val brisk: Int, val steady: Int)

    /** Walking sums only hold for walking: a run costs about twice as much per metre, a ride far less. */
    enum class Kind { WALK, RUN, RIDE, OTHER }
    /** From the watch's sport number (WatchSetup.sportName); a route without a watch workout counts as a walk. */
    fun kindOf(sport: Int?) = when (sport) {
        null, 1, 4, 52, 53 -> Kind.WALK
        2, 48, 49 -> Kind.RUN
        3, 50, 51 -> Kind.RIDE
        else -> Kind.OTHER
    }

    enum class Kcal { FROM_SPEED, FROM_HR, NEED_WEIGHT, NEED_DETAILS, NONE }

    class Result(
        val distanceM: Int, val seconds: Int, val movingSeconds: Int?,
        /** Seconds per km over the moving time when known, else over the whole time. */
        val avgPace: Int?,
        val splits: List<Split>,
        /** km/h per 30 s, from the GPS times; empty for older walks. */
        val speed: List<Float>,
        val steps: Int?, val strideCm: Int?,
        val cadence: List<Int>, val avgCadence: Int?, val maxCadence: Int?,
        val hr: List<Int>, val avgHr: Int?, val maxHr: Int?, val minHr: Int?,
        /** The highest heart rate the zones are based on (208 − 0.7 × age), null without a birth year. */
        val hrMax: Int?,
        /** Seconds in the zones 50–60, 60–70, 70–80, 80–90 and 90+ % of hrMax. */
        val zones: List<Int>?,
        val kcal: Int?, val kcalHow: Kcal,
        val briskSeconds: Int?, val score: Score?,
        /** Share of the walk at a brisk rhythm or heart rate (0..1); from the watch's readings, else the GPS speed. */
        val briskShare: Double?,
        /** Share of the heart-rate readings at moderate effort or more ([moderateAt] and up). */
        val hrModerateShare: Double?,
        val kind: Kind,
        /** Heart rates where moderate and hard effort start (effortFrom); null without a birth year. */
        val moderateAt: Int?, val hardAt: Int?,
        /** Minutes at moderate and at vigorous effort (heart-rate reserve 40% / 60%, or brisk steps or speed). */
        val moderateMin: Double, val vigorousMin: Double,
        /** Banister's training impulse over the heart-rate readings; null without a birth year or readings. */
        val cardioLoad: Double?,
        /** Cardio fitness (VO2 max) from the brisk stretches of this walk; null when there were too few. */
        val fitness: Double?,
    ) {
        /** Intensity minutes, counted like Garmin and Fitbit do: moderate once, vigorous twice. */
        val intensityMin get() = (moderateMin + 2 * vigorousMin).roundToInt()

        /** km/h over the moving time when known, else over the whole time (stops included). */
        val kmh get() = if (distanceM > 0) distanceM / maxOf(movingSeconds ?: seconds, 1).toDouble() * 3.6 else 0.0
    }

    /** The heart rates where moderate and hard effort start, from the resting heart rate when it is known. */
    fun effortFrom(hrMax: Int, rest: Int?): Pair<Int, Int> =
        if (rest != null && hrMax > rest) Cardio.moderateRange(hrMax, rest).first to Cardio.hardRange(hrMax, rest).first
        else (hrMax * MODERATE_HR).roundToInt() to (hrMax * HARD_HR).roundToInt()

    fun maxHrFor(age: Int) = (208 - 0.7 * age).roundToInt()

    private fun meters(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val r = 6_371_000.0
        val la1 = Math.toRadians(a.first); val la2 = Math.toRadians(b.first)
        val dLa = la2 - la1; val dLo = Math.toRadians(b.second - a.second)
        val h = sin(dLa / 2).let { it * it } + cos(la1) * cos(la2) * sin(dLo / 2).let { it * it }
        return 2 * r * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    fun analyse(route: HealthDb.Route?, w: WatchWorkouts.Workout?, start: Long, end: Long, p: Profile): Result {
        val seconds = w?.seconds?.takeIf { it > 0 } ?: (end - start).toInt().coerceAtLeast(0)
        val distance = route?.distance ?: w?.distanceM ?: 0
        val kind = kindOf(w?.sport)

        // ---- GPS timing: moving time, splits per km, speed ----
        var gpsMoving: Int? = null
        var gpsBrisk: Int? = null
        var gpsFast = 0
        val splits = ArrayList<Split>()
        var speed = emptyList<Float>()
        val pts = route?.points.orEmpty()
        val times = route?.times
        if (times != null && pts.size >= 2) {
            var cum = 0.0; var moving = 0; var brisk = 0; var fast = 0
            var nextKm = 1000.0; var splitT = 0.0; var splitD = 0.0
            val bins = DoubleArray(times.last() / SPEED_BIN_S + 1)
            for (i in 1 until pts.size) {
                val d = meters(pts[i - 1], pts[i])
                val t0 = times[i - 1]; val dt = times[i] - t0
                if (dt in 1..STILL_GAP_S) {
                    moving += dt
                    if (d / dt >= BRISK_MS) brisk += dt
                    if (d / dt >= FAST_MS) fast += dt
                    bins[times[i] / SPEED_BIN_S] += d
                }
                while (d > 0 && cum + d >= nextKm) {
                    val t = t0 + (nextKm - cum) / d * dt
                    splits += Split(splits.size + 1, 1000, (t - splitT).roundToInt())
                    splitT = t; splitD = nextKm; nextKm += 1000.0
                }
                cum += d
            }
            val rest = cum - splitD
            if (rest >= 100) splits += Split(splits.size + 1, rest.roundToInt(), (times.last() - splitT).roundToInt())
            gpsMoving = moving; gpsBrisk = brisk; gpsFast = fast
            speed = bins.map { (it / SPEED_BIN_S * 3.6).toFloat() }
        }

        // ---- watch readings: heart rate and step rhythm ----
        val hr = w?.hr.orEmpty()
        val cadence = w?.cadence.orEmpty()
        val validHr = hr.filter { it in 30..230 }
        val hrMax = p.age?.let { maxHrFor(it) }
        val rest = p.restHr
        val (moderateAt: Int?, hardAt: Int?) = hrMax?.let { effortFrom(it, rest) } ?: (null to null)
        val zones = if (hrMax != null && validHr.isNotEmpty()) {
            val z = IntArray(5)
            validHr.forEach { v ->
                val i = ((v.toDouble() / hrMax - 0.5) * 10).toInt()
                if (v >= hrMax * 0.5) z[i.coerceIn(0, 4)] += SAMPLE_S
            }
            z.toList()
        } else null
        // A step-rhythm reading of 0 is often a missed reading rather than standing still (the readings
        // add up to far fewer steps than the watch counted), so moving time comes from the GPS, and
        // the rhythm only says how brisk the steps you took were.
        val moves = cadence.filter { it > 0 }
        val watchBriskShare: Double? = if (kind == Kind.WALK && moves.isNotEmpty()) cadence.indices.count { i ->
            val c = cadence[i]; val h = hr.getOrElse(i) { 0 }
            c >= BRISK_CADENCE || (c > 0 && moderateAt != null && h in 30..230 && h >= moderateAt)
        }.toDouble() / moves.size else null

        val moving = gpsMoving
        val brisk = when {
            kind != Kind.WALK -> null
            moving != null && watchBriskShare != null -> (moving * watchBriskShare).roundToInt()
            else -> gpsBrisk
        }
        val steps = w?.steps?.takeIf { it > 0 }
        val avgPace = if (distance >= 100) ((moving?.takeIf { it > 0 } ?: seconds) * 1000.0 / distance).roundToInt() else null

        // ---- calories ----
        var kcal: Int? = null
        val how: Kcal
        val kg = p.weightKg
        if (kg == null) how = if (route != null || validHr.isNotEmpty()) Kcal.NEED_WEIGHT else Kcal.NONE
        else if (route != null && distance > 0 && seconds > 0 && (kind == Kind.WALK || kind == Kind.RUN)) {
            // ACSM equations: oxygen use 3.5 + 0.1 (walking) or 0.2 (running) × speed (m/min) ml/kg/min, 5 kcal per litre.
            val mv = (moving?.takeIf { it > 0 } ?: seconds).toDouble()
            val run = kind == Kind.RUN
            val mPerMin = (distance / mv * 60).coerceIn(0.0, if (run) 350.0 else 120.0)
            val still = (seconds - mv).coerceAtLeast(0.0)
            kcal = ((mv / 60 * (3.5 + (if (run) 0.2 else 0.1) * mPerMin) + still / 60 * 3.5) * kg / 1000 * 5).roundToInt()
            how = Kcal.FROM_SPEED
        } else if (validHr.isNotEmpty() && p.age != null && p.female != null) {
            // Keytel et al. (2005), heart rate based, never below resting use.
            val a = p.age; val atRest = 3.5 * kg / 1000 * 5
            kcal = validHr.sumOf { h ->
                val perMin = if (p.female) (-20.4022 + 0.4472 * h - 0.1263 * kg + 0.074 * a) / 4.184
                    else (-55.0969 + 0.6309 * h + 0.1988 * kg + 0.2017 * a) / 4.184
                maxOf(perMin, atRest) * SAMPLE_S / 60
            }.roundToInt()
            how = Kcal.FROM_HR
        } else how = if (validHr.isNotEmpty()) Kcal.NEED_DETAILS else Kcal.NONE

        // ---- score ----
        val score = if (moving != null && brisk != null && seconds > 0) {
            val length = (40 * minOf(seconds / 1800.0, 1.0)).roundToInt()
            val b = (40.0 * brisk / maxOf(moving, 1)).roundToInt().coerceIn(0, 40)
            val steady = (20.0 * moving / seconds).roundToInt().coerceIn(0, 20)
            Score(length + b + steady, length, b, steady)
        } else null

        // ---- intensity minutes ----
        var modS = 0.0; var vigS = 0.0
        if (moderateAt != null && hardAt != null && validHr.isNotEmpty()) {
            for (i in hr.indices) {
                val h = hr[i]
                if (h !in 30..230) continue
                val mod = h >= moderateAt || cadence.getOrElse(i) { 0 } >= BRISK_CADENCE
                if (h >= hardAt) vigS += SAMPLE_S else if (mod) modS += SAMPLE_S
            }
        } else if (kind == Kind.RIDE) {
            modS = (moving ?: seconds).toDouble() // speed says little on a bike (wind, hills, motor): count it as moderate
        } else if (moves.isNotEmpty()) {
            modS = (moving ?: seconds).toDouble() * moves.count { it >= BRISK_CADENCE } / moves.size
        } else if (gpsBrisk != null) {
            modS = (gpsBrisk - gpsFast).toDouble(); vigS = gpsFast.toDouble()
        } else if (distance > 0 && seconds > 0 && distance.toDouble() / seconds >= BRISK_MS) {
            modS = seconds.toDouble()
        }

        // ---- cardio load: Banister's TRIMP, minutes × reserve × a weighting that grows with effort ----
        val load = if (hrMax != null && validHr.isNotEmpty()) {
            val r0 = rest ?: Cardio.DEFAULT_REST
            validHr.sumOf { h ->
                val x = ((h - r0).toDouble() / (hrMax - r0)).coerceIn(0.0, 1.0)
                SAMPLE_S / 60.0 * x * (if (p.female == true) 0.86 * exp(1.67 * x) else 0.64 * exp(1.92 * x))
            }
        } else null

        // ---- cardio fitness from brisk stretches: oxygen use of walking at that speed (ACSM),
        // scaled up from the share of your heart-rate reserve it took (Swain). Needs steady,
        // brisk walking: at an easy pace heart rate says too little about fitness. ----
        var fitness: Double? = null
        if (kind == Kind.WALK && times != null && route != null && w != null && rest != null && hrMax != null && hrMax > rest) {
            val shift = (route.start - w.start).toInt()
            val est = ArrayList<Double>()
            speed.forEachIndexed { b, kmh ->
                if (kmh < 4f || kmh > 7f) return@forEachIndexed
                val from = shift + b * SPEED_BIN_S
                val hs = (Math.floorDiv(from, SAMPLE_S) until Math.floorDiv(from + SPEED_BIN_S, SAMPLE_S))
                    .mapNotNull { hr.getOrNull(it)?.takeIf { v -> v in 30..230 } }
                if (hs.size < 3) return@forEachIndexed
                val x = (hs.average() - rest) / (hrMax - rest)
                if (x < 0.3) return@forEachIndexed
                val vo2 = 3.5 + 0.1 * (kmh * 1000.0 / 60)
                est += 3.5 + (vo2 - 3.5) / x
            }
            if (est.size >= 10) fitness = est.sorted()[est.size / 2].coerceIn(15.0, 80.0)
        }

        return Result(
            distanceM = distance, seconds = seconds, movingSeconds = moving, avgPace = avgPace,
            splits = splits, speed = speed,
            steps = steps, strideCm = if (steps != null && route != null) (route.distance * 100.0 / steps).roundToInt() else null,
            cadence = cadence, avgCadence = moves.takeIf { it.isNotEmpty() }?.average()?.roundToInt(), maxCadence = moves.maxOrNull(),
            hr = hr, avgHr = validHr.takeIf { it.isNotEmpty() }?.average()?.roundToInt(), maxHr = validHr.maxOrNull(), minHr = validHr.minOrNull(),
            hrMax = hrMax, zones = zones, kcal = kcal, kcalHow = how, briskSeconds = brisk, score = score,
            briskShare = if (kind != Kind.WALK) null else watchBriskShare ?: gpsBrisk?.let { b -> gpsMoving?.takeIf { it > 0 }?.let { b.toDouble() / it } },
            hrModerateShare = if (moderateAt != null && validHr.isNotEmpty()) validHr.count { it >= moderateAt }.toDouble() / validHr.size else null,
            kind = kind, moderateAt = moderateAt, hardAt = hardAt,
            moderateMin = modS / 60, vigorousMin = vigS / 60, cardioLoad = load, fitness = fitness,
        )
    }
}
