package dev.wristlink.health

import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Finished workouts stored on the watch: health sync data type 0x04 ("activity"), one record per
 * round (START, reply, STOP; the STOP reply's last byte says whether another record follows).
 * Record layout: IDO C SDK protocol_v3_activity_data, version 0x00 (76-byte head, as the A200 family
 * reports), with the step / duration / calories / distance bit-field packed LSB-first.
 */
object WatchWorkouts {
    const val TYPE = 0x04

    /**
     * One workout as the watch recorded it. hr and cadence are its raw readings, one per 5 s
     * (cadence in steps per minute, 0 = standing). WristLink works out zones, calories, stride
     * and the score itself from these (WalkAnalysis), rather than trusting the watch's own sums.
     */
    class Workout(
        val start: Long, val sport: Int, val seconds: Int, val steps: Int, val kcal: Int, val distanceM: Int,
        val avgHr: Int, val maxHr: Int, val hr: List<Int>, val cadence: List<Int> = emptyList(),
    )

    private fun u8(p: ByteArray, i: Int) = p[i].toInt() and 0xFF
    private fun u16(p: ByteArray, i: Int) = u8(p, i) or (u8(p, i + 1) shl 8)

    /** Parses a type-04 data reply (payload starts with the 14-byte common header). Null when empty. */
    fun parse(p: ByteArray): Workout? {
        if (p.size < 14 || u8(p, 1) != TYPE) return null
        val headSize = u16(p, 7)
        val h = 14
        if (headSize < 76 || p.size < h + 76) return null
        if (u8(p, h) == 0x20) return parseV20(p, h, headSize)
        if (u8(p, h) != 0x00) return null // other record versions: not decoded yet (logged by the caller)
        val year = u16(p, h + 5); val month = u8(p, h + 7); val day = u8(p, h + 8)
        if (year == 0 || month == 0 || day == 0) return null
        val start = try {
            LocalDateTime.of(year, month, day, u8(p, h + 9), u8(p, h + 10), u8(p, h + 11)).atZone(ZoneId.systemDefault()).toEpochSecond()
        } catch (e: Exception) { return null }
        var bits = java.math.BigInteger.ZERO
        for (i in 9 downTo 0) bits = bits.shiftLeft(8).or(java.math.BigInteger.valueOf(u8(p, h + 24 + i).toLong()))
        fun field(shift: Int, width: Int) = bits.shiftRight(shift).toLong().and((1L shl width) - 1).toInt()
        val hrCount = u16(p, h + 15)
        val dataStart = h + headSize
        val hr = (0 until hrCount).mapNotNull { i -> p.getOrNull(dataStart + i)?.let { it.toInt() and 0xFF } }
        return Workout(
            start = start, sport = u8(p, h + 23),
            steps = field(0, 18), seconds = field(18, 20), kcal = field(38, 18), distanceM = field(56, 18),
            avgHr = u8(p, h + 38), maxHr = u8(p, h + 39), hr = hr,
        )
    }

    private fun u32(p: ByteArray, i: Int) = u16(p, i) or (u16(p, i + 2) shl 16)

    /**
     * Record version 0x20, as the Fitpolo AR-01 sends it (decoded from Ven's walk of 19 Dec 2026,
     * which the watch reported as 2049 steps, 1546 s, 85 kcal, 1419 m, HR 104/119). A 112-byte head
     * of little-endian fields: +12 sport, +13 steps, +17 seconds, +21 kcal, +25 metres (u32),
     * +29 avg / +30 max / +31 min HR, +32 avg / +33 max cadence, +34 stride cm, +40 avg / +42 best
     * pace (s/km), +48..+67 five HR-zone times (u32 s), +84 / +86 / +88 the three list lengths.
     * After the head: 1 byte, the heart rates (u8), cadence (u16), pace (u16); one value per 5 s.
     * The lengths add up to the record's exact size, which is how the layout was confirmed.
     * Only the raw readings are kept: the watch's pace comes from the distance the phone sent it,
     * and its zones and calories use its own guesses about you.
     */
    private fun parseV20(p: ByteArray, h: Int, headSize: Int): Workout? {
        if (headSize < 112 || p.size < h + 112) return null
        val year = u16(p, h + 1); val month = u8(p, h + 3); val day = u8(p, h + 4)
        if (year == 0 || month == 0 || day == 0) return null
        val start = try {
            LocalDateTime.of(year, month, day, u8(p, h + 5), u8(p, h + 6), u8(p, h + 7)).atZone(ZoneId.systemDefault()).toEpochSecond()
        } catch (e: Exception) { return null }
        val nHr = u16(p, h + 84); val nCad = u16(p, h + 86)
        val hrAt = h + headSize + 1
        val cadAt = hrAt + nHr
        val hr = (0 until nHr).mapNotNull { i -> p.getOrNull(hrAt + i)?.let { it.toInt() and 0xFF } }
        val cadence = if (p.size >= cadAt + 2 * nCad) (0 until nCad).map { u16(p, cadAt + 2 * it) } else emptyList()
        return Workout(
            start = start, sport = u8(p, h + 12),
            steps = u32(p, h + 13), seconds = u32(p, h + 17), kcal = u32(p, h + 21), distanceM = u32(p, h + 25),
            avgHr = u8(p, h + 29), maxHr = u8(p, h + 30), hr = hr, cadence = cadence,
        )
    }
}
