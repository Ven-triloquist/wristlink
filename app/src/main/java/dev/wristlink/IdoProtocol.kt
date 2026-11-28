package dev.wristlink

import java.time.LocalDateTime
import java.util.UUID

/**
 * What we know so far about the IDO Bluetooth protocol used by the Fitpolo AR-01,
 * decoded from HCI snoop captures of the official app.
 *
 * Legacy frames: [cmd][key][data...]; the watch answers on the notify channel with
 * the same cmd+key. Legacy frames carry no checksum.
 */
object Ido {
    private fun uuid16(short: String): UUID =
        UUID.fromString("0000$short-0000-1000-8000-00805f9b34fb")

    val SERVICE: UUID = uuid16("0af0")
    val WRITE: UUID = uuid16("0af6")          // command channel
    val NOTIFY: UUID = uuid16("0af7")         // replies + watch events
    val BULK_NOTIFY: UUID = uuid16("0af2")    // second channel (health / bulk data?)
    val EXTRA_NOTIFY: UUID = uuid16("0af8")
    val CCCD: UUID = uuid16("2902")

    /** Notify channels the official app subscribes to right after connecting. */
    val NOTIFY_CHANNELS = listOf(NOTIFY, BULK_NOTIFY, EXTRA_NOTIFY)

    const val DEFAULT_ADDRESS = "00:00:00:00:00:00"
    const val DEVICE_NAME = "AR-01"

    // ---- Query commands (read-only) ----
    fun getStatus() = bytes(0x02, 0x01)       // official app polls this every 60 s
    fun getMac() = bytes(0x02, 0x04)
    fun getMaxPacket() = bytes(0x02, 0xF0)

    /**
     * Set the watch clock. Layout copied from the official app's capture:
     * 03 01 | year (u16 LE) | month | day | hour | minute | second | weekday (0 = Monday)
     * | 00 00 00 00 dc 05  (trailing bytes not yet understood; sent verbatim).
     */
    fun setTime(t: LocalDateTime = LocalDateTime.now()): ByteArray = bytes(
        0x03, 0x01,
        t.year and 0xFF, (t.year shr 8) and 0xFF,
        t.monthValue, t.dayOfMonth, t.hour, t.minute, t.second,
        t.dayOfWeek.value - 1,
        0x00, 0x00, 0x00, 0x00, 0xDC, 0x05,
    )

    /** The watch reports events as 07 40 xx; the official app acks by echoing with 14 zero bytes. */
    fun isEvent(b: ByteArray) = b.size >= 3 && b[0] == 0x07.toByte() && b[1] == 0x40.toByte()
    fun ackEvent(key: Byte) = byteArrayOf(0x07, 0x40, key) + ByteArray(14)

    /** Short human-readable note for a reply, where we understand it. */
    fun describe(b: ByteArray): String? {
        if (b.size < 2) return null
        val cmd = b[0].toInt() and 0xFF
        val key = b[1].toInt() and 0xFF
        return when {
            cmd == 0x02 && key == 0x01 && b.size >= 13 ->
                "status reply; battery probably ${b[12].toInt() and 0xFF}% (unconfirmed)"
            cmd == 0x02 && key == 0x04 && b.size >= 8 ->
                "MAC " + b.copyOfRange(2, 8).joinToString(":") { "%02X".format(it) }
            cmd == 0x02 && key == 0xF0 && b.size >= 4 ->
                "max packet ${((b[2].toInt() and 0xFF) shl 8) or (b[3].toInt() and 0xFF)} bytes"
            cmd == 0x03 && key == 0x01 -> "time set OK"
            cmd == 0x07 && key == 0x40 && b.size >= 3 -> "watch event 0x%02x (auto-acked)".format(b[2])
            cmd == 0x33 -> "V3 frame (not decoded yet)"
            else -> null
        }
    }

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
}

fun ByteArray.hex(): String = joinToString(" ") { "%02x".format(it) }

/** Parses "02 01", "0201" or "02,01" into bytes; returns null if invalid. */
fun parseHex(s: String): ByteArray? {
    val clean = s.replace(Regex("[\\s,:]"), "")
    if (clean.isEmpty() || clean.length % 2 != 0 || !clean.matches(Regex("[0-9a-fA-F]+"))) return null
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
