package dev.wristlink.health

/**
 * Finds watch workout records in a saved or copied WristLink log, for workouts the watch sent
 * before WristLink could read them (and then deleted). Uses the raw "← [xxxx] 33 da ad …" lines:
 * puts the V3 frames back together the way WatchLink does, and parses every health-data reply.
 */
object LogImport {
    // Spaces only, never \s: a newline would let the hex run on into the next line's "20:38:51".
    private val frameLine = Regex("""←[ \t]*\[[0-9a-fA-F]+][ \t]+((?:[0-9a-fA-F]{2}[ \t]+)*[0-9a-fA-F]{2})(?![0-9a-fA-F:])""")

    fun workouts(log: String): List<WatchWorkouts.Workout> {
        val found = LinkedHashMap<Long, WatchWorkouts.Workout>()
        var buffer: ByteArray? = null
        for (m in frameLine.findAll(log)) {
            val v = m.groupValues[1].trim().split(Regex("[ \\t]+")).map { it.toInt(16).toByte() }.toByteArray()
            if (v.isEmpty() || v[0] != 0x33.toByte()) continue
            val buf = if (v.size >= 3 && v[1] == 0xDA.toByte() && v[2] == 0xAD.toByte()) v.copyOfRange(3, v.size)
                else (buffer ?: continue) + v.copyOfRange(1, v.size)
            if (buf.size < 5) { buffer = buf; continue }
            val len = (buf[3].toInt() and 0xFF) or ((buf[4].toInt() and 0xFF) shl 8)
            if (buf.size < len) { buffer = buf; continue }
            buffer = null
            if (len < 11) continue
            val cmd = (buf[5].toInt() and 0xFF) or ((buf[6].toInt() and 0xFF) shl 8)
            if (cmd != 0x0004) continue
            WatchWorkouts.parse(buf.copyOfRange(9, len - 2))?.let { found[it.start] = it }
        }
        return found.values.toList()
    }
}
