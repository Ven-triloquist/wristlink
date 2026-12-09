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
}
