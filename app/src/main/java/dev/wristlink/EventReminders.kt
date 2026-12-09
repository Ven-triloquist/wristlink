package dev.wristlink

import androidx.compose.runtime.mutableStateOf
import java.time.LocalDateTime

/**
 * Event reminders stored on the watch (V3 0x0036; layout from a capture of the official app adding
 * and deleting "Test" at 16:30): version 00, operate (1 add, 2 delete, 3 list), count, then per
 * reminder: id u32, year u16, month, day, hour, minute, second, repeat 00, on 01, kind 02,
 * title length, note length, title (UTF-8), zero-padded to 241 bytes. List replies start
 * 01 00 03 count. The watch reports a reminder it deleted itself with event 07 40 0a.
 */
object EventReminders {
    const val CMD = 0x0036
    private const val ITEM_SIZE = 241

    class Reminder(val id: Int, val time: LocalDateTime, val title: String, val raw: ByteArray)

    private val listValue = mutableStateOf<List<Reminder>?>(null)
    /** Reminders on the watch; null until read. */
    var list: List<Reminder>?
        get() = listValue.value
        private set(v) { listValue.value = v }

    private fun item(t: LocalDateTime, title: String): ByteArray {
        val name = IdoV3.utf8Prefix(title, 60)
        val head = Ido.bytes(0, 0, 0, 0, t.year and 0xFF, t.year shr 8, t.monthValue, t.dayOfMonth, t.hour, t.minute, 0,
            0x00, 0x01, 0x02, name.size, 0)
        return (head + name).copyOf(ITEM_SIZE)
    }

    fun read() {
        if (WatchLink.state != WatchLink.State.CONNECTED) return
        WatchLink.sendV3(CMD, Ido.bytes(0, 3, 0), "read event reminders")
    }

    fun add(t: LocalDateTime, title: String): Boolean {
        if (WatchLink.state != WatchLink.State.CONNECTED) return false
        WatchLink.sendV3(CMD, Ido.bytes(0, 1, 1) + item(t, title), "add event reminder")
        return true
    }

    fun delete(r: Reminder): Boolean {
        if (WatchLink.state != WatchLink.State.CONNECTED) return false
        WatchLink.sendV3(CMD, Ido.bytes(0, 2, 1) + r.raw, "delete event reminder")
        return true
    }

    /** V3 replies for 0x0036, routed by WatchLink. */
    fun onReply(p: ByteArray) {
        if (p.size < 3 || p[0] != 0x01.toByte()) return
        when (p[2].toInt() and 0xFF) {
            1, 2 -> read() // added / deleted: refresh the list
            3 -> {
                val n = if (p.size >= 4) p[3].toInt() and 0xFF else 0
                val stride = if (n > 0) maxOf(ITEM_SIZE, (p.size - 4) / n) else ITEM_SIZE
                list = (0 until n).mapNotNull { i -> parse(p, 4 + i * stride) }.sortedBy { it.time }
                WatchLink.log("Watch event reminders: ${list?.size ?: 0}")
            }
        }
    }

    private fun parse(p: ByteArray, o: Int): Reminder? {
        if (p.size < o + 16) return null
        fun u(i: Int) = p[o + i].toInt() and 0xFF
        val time = try { LocalDateTime.of(u(4) or (u(5) shl 8), u(6), u(7), u(8), u(9), u(10)) } catch (e: Exception) { return null }
        val len = u(14)
        val title = String(p.copyOfRange(o + 16, minOf(p.size, o + 16 + len)), Charsets.UTF_8)
        val id = u(0) or (u(1) shl 8) or (u(2) shl 16) or (u(3) shl 24)
        return Reminder(id, time, title, p.copyOfRange(o, minOf(p.size, o + ITEM_SIZE)).copyOf(ITEM_SIZE))
    }
}
