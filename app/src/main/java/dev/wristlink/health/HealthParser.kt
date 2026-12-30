package dev.wristlink.health

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Parses the watch's health-sync replies (V3 command 0x0004, payload starting with 00 <type>).
 * Layouts were worked out from captures of the official app; checked against its day totals.
 *
 * Common header: [0] 00, [1] type, [2] flag, [3..4] requested offset, [5..6] item count,
 * [9..10] data length. The items are always the last <data length> bytes.
 */
object HealthParser {
    const val SPO2 = 0x01
    const val STRESS = 0x02
    const val HEART_RATE = 0x03
    const val SLEEP = 0x07
    const val STEPS = 0x08
    const val NOISE = 0x09
    const val BREATHING = 0x0E
    const val HRV = 0x10
    /** Not from the watch: worked out by [Energy], kept with the other readings. */
    const val ENERGY = 0x100
    /** Not from the watch: ml per finished bottle or glass, see [Water]. */
    const val WATER = 0x101

    data class Sample(val type: Int, val time: Long, val value: Int)
    data class StepSlot(val time: Long, val steps: Int, val distanceM: Int, val kcal: Int, val activeKcal: Int)
    data class SleepSession(
        val start: Long, val end: Long, val totalMin: Int, val awakeMin: Int, val lightMin: Int,
        val deepMin: Int, val remMin: Int, val score: Int, val stages: List<Pair<Int, Int>>, // stage (1 awake, 2 light, 3 deep, 4 REM), minutes
    )

    class Result(
        val type: Int,
        val day: LocalDate?,
        val count: Int,
        val samples: List<Sample> = emptyList(),
        val steps: List<StepSlot> = emptyList(),
        val sleep: SleepSession? = null,
    )

    private fun u16(p: ByteArray, i: Int) = (p[i].toInt() and 0xFF) or ((p[i + 1].toInt() and 0xFF) shl 8)
    private fun u32(p: ByteArray, i: Int) = u16(p, i) or (u16(p, i + 2) shl 16)
    private fun u8(p: ByteArray, i: Int) = p[i].toInt() and 0xFF

    private fun date(p: ByteArray, i: Int): LocalDate? = try {
        val y = u16(p, i)
        if (y !in 2020..2100) null else LocalDate.of(y, u8(p, i + 2), u8(p, i + 3))
    } catch (e: Exception) { null }

    private fun epoch(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toEpochSecond()

    fun parse(p: ByteArray): Result? {
        if (p.size < 14 || p[0] != 0.toByte()) return null
        val type = u8(p, 1)
        val n = u16(p, 5)
        val dataLen = u16(p, 9)
        if (dataLen > p.size) return null
        val data = p.copyOfRange(p.size - dataLen, p.size)
        if (n == 0) return Result(type, null, 0)
        return try {
            when (type) {
                SPO2, STRESS, HRV -> minutePairs(type, p, n, data)
                HEART_RATE -> heartRate(p, n, data)
                BREATHING -> breathing(p, n, data)
                NOISE -> noise(p, n, data)
                STEPS -> steps(p, n, data)
                SLEEP -> sleep(p, n, data)
                else -> Result(type, date(p, 14), n) // known to exist, layout not decoded yet
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Date at 14, start minute (u16) at 18, then pairs (minutes since previous, value). */
    private fun minutePairs(type: Int, p: ByteArray, n: Int, d: ByteArray): Result {
        val day = date(p, 14) ?: return Result(type, null, n)
        var t = day.atStartOfDay().plusMinutes(u16(p, 18).toLong())
        val out = ArrayList<Sample>()
        for (i in 0 until minOf(n, d.size / 2)) {
            t = t.plusMinutes(u8(d, 2 * i).toLong())
            val v = u8(d, 2 * i + 1)
            if (v in 1..254) out += Sample(type, epoch(t), v)
        }
        return Result(type, day, n, samples = out)
    }

    /** Date at 14, start second (u32) at 18, pairs (seconds since previous, bpm); (255, 0) = gap. */
    private fun heartRate(p: ByteArray, n: Int, d: ByteArray): Result {
        val day = date(p, 14) ?: return Result(HEART_RATE, null, n)
        var t = day.atStartOfDay().plusSeconds(u32(p, 18).toLong())
        val out = ArrayList<Sample>()
        for (i in 0 until minOf(n, d.size / 2)) {
            t = t.plusSeconds(u8(d, 2 * i).toLong())
            val v = u8(d, 2 * i + 1)
            if (v in 25..240) out += Sample(HEART_RATE, epoch(t), v)
        }
        return Result(HEART_RATE, day, n, samples = out)
    }

    /**
     * Ambient sound level ("Ambient sound level" in VeryFit). Date at 15 (like steps; 0.12–0.13
     * read it at 14 and so stored nothing), then the sync time, and the day's count, average,
     * max and min at 26–30. Pairs (seconds since previous, dB) counted from midnight;
     * (255, 0) = gap. Two readings 5 s apart about every 15 minutes. Always requested from midnight.
     */
    private fun noise(p: ByteArray, n: Int, d: ByteArray): Result {
        val day = date(p, 15) ?: date(p, 14) ?: return Result(NOISE, null, n)
        var t = day.atStartOfDay()
        val out = ArrayList<Sample>()
        for (i in 0 until minOf(n, d.size / 2)) {
            t = t.plusSeconds(u8(d, 2 * i).toLong())
            val v = u8(d, 2 * i + 1)
            if (v in 20..140 && t.toLocalDate() == day) out += Sample(NOISE, epoch(t), v)
        }
        return Result(NOISE, day, n, samples = out)
    }

    /** Date at 14, records of (second of day u32, breaths per minute). */
    private fun breathing(p: ByteArray, n: Int, d: ByteArray): Result {
        val day = date(p, 14) ?: return Result(BREATHING, null, n)
        val out = ArrayList<Sample>()
        for (i in 0 until minOf(n, d.size / 5)) {
            val sec = u32(d, 5 * i)
            val v = u8(d, 5 * i + 4)
            if (v in 1..254 && sec < 86_400) out += Sample(BREATHING, epoch(day.atStartOfDay().plusSeconds(sec.toLong())), v)
        }
        return Result(BREATHING, day, n, samples = out)
    }

    /**
     * Date at 15, start minute at 19, minutes per slot at 21, then 10-byte slots:
     * [0] mode, [1..2] steps, [4..5] active kcal, [6..7] distance m, [8..9] kcal.
     */
    private fun steps(p: ByteArray, n: Int, d: ByteArray): Result {
        val day = date(p, 15) ?: return Result(STEPS, null, n)
        val per = u8(p, 21).takeIf { it in 1..60 } ?: 15
        val start = day.atStartOfDay().plusMinutes(u16(p, 19).toLong())
        val out = ArrayList<StepSlot>()
        for (i in 0 until minOf(n, d.size / 10)) {
            val o = 10 * i
            out += StepSlot(
                epoch(start.plusMinutes((i * per).toLong())),
                steps = u16(d, o + 1), activeKcal = u16(d, o + 4), distanceM = u16(d, o + 6), kcal = u16(d, o + 8),
            )
        }
        return Result(STEPS, day, n, steps = out)
    }

    /**
     * [16..21] fell asleep (y,m,d,h,min), [22..27] woke up, [28] total min, [30] awake, [32] light,
     * [34] deep, [36] REM (all u16), [42] score; items = (stage, minutes).
     */
    private fun sleep(p: ByteArray, n: Int, d: ByteArray): Result {
        if (p.size < 44) return Result(SLEEP, null, n)
        fun at(i: Int): LocalDateTime? = date(p, i)?.atTime(u8(p, i + 4), u8(p, i + 5))
        val start = at(16) ?: return Result(SLEEP, null, n)
        val end = at(22) ?: return Result(SLEEP, null, n)
        val stages = (0 until minOf(n, d.size / 2)).map { u8(d, 2 * it) to u8(d, 2 * it + 1) }
        val s = SleepSession(
            epoch(start), epoch(end), u16(p, 28), u16(p, 30), u16(p, 32), u16(p, 34), u16(p, 36), u8(p, 42), stages,
        )
        return Result(SLEEP, end.toLocalDate(), n, sleep = s)
    }
}
