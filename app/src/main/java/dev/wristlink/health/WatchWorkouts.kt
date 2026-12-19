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

    class Workout(
        val start: Long, val sport: Int, val seconds: Int, val steps: Int, val kcal: Int, val distanceM: Int,
        val avgHr: Int, val maxHr: Int, val hr: List<Int>,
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
     * which the watch reported as 2049 steps, 1546 s, 85 kcal, 1419 m, HR 104/119): a 112-byte head
     * with plain little-endian fields, then 4 bytes and one heart-rate sample per 5 s.
     */
    private fun parseV20(p: ByteArray, h: Int, headSize: Int): Workout? {
        if (headSize < 112 || p.size < h + 112) return null
        val year = u16(p, h + 1); val month = u8(p, h + 3); val day = u8(p, h + 4)
        if (year == 0 || month == 0 || day == 0) return null
        val start = try {
            LocalDateTime.of(year, month, day, u8(p, h + 5), u8(p, h + 6), u8(p, h + 7)).atZone(ZoneId.systemDefault()).toEpochSecond()
        } catch (e: Exception) { return null }
        val hrCount = u16(p, h + 84)
        val dataStart = h + headSize + 4
        val hr = (0 until hrCount).mapNotNull { i -> p.getOrNull(dataStart + i)?.let { it.toInt() and 0xFF } }
        return Workout(
            start = start, sport = u8(p, h + 12),
            steps = u32(p, h + 13), seconds = u32(p, h + 17), kcal = u32(p, h + 21), distanceM = u32(p, h + 25),
            avgHr = u8(p, h + 29), maxHr = u8(p, h + 30), hr = hr,
        )
    }
}
