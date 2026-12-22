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

    /** Watch event sent right after a notification whose icon the watch doesn't have. */
    const val EVENT_ICON_MISSING: Byte = 0x0D

    /** The watch reports events as 07 40 xx; the official app acks by echoing with 14 zero bytes. */
    fun isEvent(b: ByteArray) = b.size >= 3 && b[0] == 0x07.toByte() && b[1] == 0x40.toByte()

    /** Ack = the event echoed back, padded to 17 bytes (what the official app sends). */
    fun ackEvent(event: ByteArray) = event.copyOf(17)

    // ---- workouts started on the watch ("exchange data", 10 xx) ----

    // Layouts from IDO's own C headers (protocol_switch_data.h, packed structs, head = cmd + key):
    //   watch → phone 10 11 day hour min sec type operate   (operate 01 = "phone, open GPS", 02 = "start")
    //   phone → watch 10 11 ret_code operate                 (ret_code 00 = OK, 01 = failed)
    //   watch → phone 10 12 day hour min sec distance(u24)   (in progress; the watch's own distance, m)
    //   phone → watch 10 12 distance(u24)                    (the phone's GPS distance, m)
    //   watch → phone 10 13 / 10 14 / 10 15 day hour min sec (end / pause / resume)
    //   phone → watch 10 13 / 10 14 / 10 15 ret_code
    // IDO's sample apps answer every start with ret_code 0 and the request's operate.

    data class WorkoutStart(val day: Int, val hour: Int, val minute: Int, val second: Int, val sport: Int, val operate: Int)

    fun parseWorkoutStart(b: ByteArray): WorkoutStart? =
        if (b.size >= 8 && b[0] == 0x10.toByte() && b[1] == 0x11.toByte())
            WorkoutStart(b[2].u(), b[3].u(), b[4].u(), b[5].u(), b[6].u(), b[7].u())
        else null

    fun workoutStartReply(operate: Int) = bytes(0x10, 0x11, 0x00, operate)

    fun isWorkoutProgress(b: ByteArray) = b.size >= 9 && b[0] == 0x10.toByte() && b[1] == 0x12.toByte()
    fun workoutProgressDistance(b: ByteArray) = b[6].u() or (b[7].u() shl 8) or (b[8].u() shl 16)
    fun workoutProgressReply(meters: Int) = bytes(0x10, 0x12, meters and 0xFF, (meters shr 8) and 0xFF, (meters shr 16) and 0xFF)

    fun isWorkoutEnd(b: ByteArray) = b.size >= 2 && b[0] == 0x10.toByte() && b[1] == 0x13.toByte()
    fun isWorkoutPause(b: ByteArray) = b.size >= 2 && b[0] == 0x10.toByte() && b[1] == 0x14.toByte()
    fun isWorkoutResume(b: ByteArray) = b.size >= 2 && b[0] == 0x10.toByte() && b[1] == 0x15.toByte()
    /** "OK" to the watch's end (13), pause (14) or resume (15). */
    fun workoutOk(key: Int) = bytes(0x10, key, 0x00)

    fun isWorkoutMessage(b: ByteArray) = b.size >= 2 && b[0] == 0x10.toByte()

    private fun Byte.u() = toInt() and 0xFF

    /**
     * 07 02 00 …: Find phone started in the watch menu; 07 02 01 …: stopped there (VeryFit capture
     * 28 Nov, 11:47:48 / 11:47:56; matches IDO's VBUS find-phone event). Earlier versions took
     * 07 40 00 00 04 for Find phone, but that is the "brightness changed" notice (IDO notifyType bit 2),
     * sent whenever a button press or battery saver changes the screen.
     */
    fun isFindPhone(b: ByteArray) = b.size >= 3 && b[0] == 0x07.toByte() && b[1] == 0x02.toByte()
    fun findPhoneStarts(b: ByteArray) = b[2] == 0x00.toByte()

    /** 07 40 00 00 04: the screen brightness changed (button press, battery saver). Just acked. */
    fun isBrightnessNotice(b: ByteArray) = isEvent(b) && b.size >= 5 && b[2] == 0x00.toByte() && b[4] == 0x04.toByte()

    /**
     * 03 13 type: the watch's own button shortcut (IDO "set shortcut"; SDK values 0 off, 1 camera,
     * 2 sport mode, 3 do not disturb). Which press it uses is up to the watch.
     */
    fun setShortcut(type: Int) = bytes(0x03, 0x13, type)

    // ---- calls (IDO C SDK protocol_send_notice.c / protocol.h protocol_msg_call) ----

    /**
     * Incoming call screen: [number length][name length][number][name] (UTF-8), cut into 16-byte
     * chunks sent as 05 01 total serial(1-based) + 16 bytes.
     */
    fun callChunks(number: String, name: String): List<ByteArray> {
        val num = IdoV3.utf8Prefix(number, 32)
        val nam = IdoV3.utf8Prefix(name, 64)
        val buf = byteArrayOf(num.size.toByte(), nam.size.toByte()) + num + nam
        val total = (buf.size + 15) / 16
        return (0 until total).map { i ->
            bytes(0x05, 0x01, total, i + 1) + buf.copyOfRange(i * 16, minOf(buf.size, i * 16 + 16)).copyOf(16)
        }
    }

    /** 05 02 01: the call was picked up or ended on the phone, stop ringing. */
    fun callStop() = bytes(0x05, 0x02, 0x01)

    /** 05 06 aa/55: the watch offers quick replies (captured from the official app). */
    fun quickReplySwitch(on: Boolean) = bytes(0x05, 0x06, if (on) 0xAA else 0x55)

    /** 07 60 msg_type(u16) msg_ID(u32) reply: the wearer picked a quick reply for that notification. */
    fun isQuickReplyPick(b: ByteArray) = b.size >= 9 && b[0] == 0x07.toByte() && b[1] == 0x60.toByte()
    fun quickReplyMsgId(b: ByteArray) = (b[4].u()) or (b[5].u() shl 8) or (b[6].u() shl 16) or (b[7].u() shl 24)
    fun quickReplyChoice(b: ByteArray) = b[8].u()
    fun quickReplyAck(b: ByteArray, ok: Boolean) = bytes(0x07, 0x60, if (ok) 1 else 0) + b.copyOfRange(2, 9)

    // ---- phone → watch tools ----

    /** 06 04 00 = make the watch ring and vibrate, 06 04 01 = stop. */
    fun findWatch(start: Boolean) = bytes(0x06, 0x04, if (start) 0 else 1)
    /** 06 07 01: the phone was found, close the watch's Find phone screen. */
    fun findPhoneOver() = bytes(0x06, 0x07, 0x01)
    /** 06 02 00 = open the camera remote screen on the watch, 06 02 01 = close it. */
    fun cameraScreen(open: Boolean) = bytes(0x06, 0x02, if (open) 0 else 1)

    // ---- battery 02 05 (protocol_device_batt_info) ----

    data class Battery(val millivolt: Int, val status: Int, val level: Int, val saver: Boolean)
    fun getBattery() = bytes(0x02, 0x05)
    fun parseBattery(b: ByteArray): Battery? =
        if (b.size >= 7 && b[0] == 0x02.toByte() && b[1] == 0x05.toByte())
            Battery(b[3].u() or (b[4].u() shl 8), b[5].u(), b[6].u(), b.size >= 15 && b[14].u() == 2)
        else null

    // ---- live data 02 a0 (protocol_get_live_data_reply) ----

    data class Live(val steps: Int, val kcal: Int, val distanceM: Int, val activeTime: Int, val heartRate: Int)
    fun getLive() = bytes(0x02, 0xA0)
    private fun u32(b: ByteArray, o: Int) = b[o].u() or (b[o + 1].u() shl 8) or (b[o + 2].u() shl 16) or (b[o + 3].u() shl 24)
    fun parseLive(b: ByteArray): Live? =
        if (b.size >= 19 && b[0] == 0x02.toByte() && b[1] == 0xA0.toByte())
            Live(u32(b, 2), u32(b, 6), u32(b, 10), u32(b, 14), b[18].u())
        else null

    // ---- watch buttons: 07 01 cmd1 (IDO event = 550 + cmd1) ----
    const val CAMERA_SHOT: Byte = 0x06
    const val CAMERA_BURST: Byte = 0x07
    const val CAMERA_OPEN: Byte = 0x0A
    const val CAMERA_CLOSE: Byte = 0x0B
    const val CALL_ANSWER: Byte = 0x0C
    const val CALL_REJECT: Byte = 0x0D
    const val MUSIC_PLAY_PAUSE: Byte = 0x01
    const val MUSIC_PREVIOUS: Byte = 0x04
    const val MUSIC_NEXT: Byte = 0x05
    const val MUSIC_VOLUME: Byte = 0x0F // followed by the volume in percent

    fun isMusicButton(b: ByteArray) = b.size >= 3 && b[0] == 0x07.toByte() && b[1] == 0x01.toByte()

    /**
     * The watch's own move (sedentary) reminder, layout from a capture of the official app:
     * 03 e5 | on aa / off 55 | start h | start m | end h | end m | 55 00 00 (sent as captured)
     * | repeat (bit 0 = enabled, bit 1 = Monday … bit 7 = Sunday) | interval minutes.
     */
    fun setMoveReminder(on: Boolean, startMin: Int, endMin: Int, days: Int, intervalMin: Int) = bytes(
        0x03, 0xE5, if (on) 0xAA else 0x55,
        startMin / 60, startMin % 60, endMin / 60, endMin % 60,
        0x55, 0x00, 0x00,
        0x01 or ((days and 0x7F) shl 1),
        intervalMin.coerceIn(15, 240),
    )

    /**
     * Raise to wake ("up hand gesture"). Read with 02 b1, set with 03 28; both carry
     * on (aa) / off (55) | screen-on seconds | time range used (1/0) | start h m | end h m.
     * The range is when the gesture works (the watch's default is 07:00–22:00).
     */
    data class RaiseWake(val on: Boolean, val seconds: Int, val ranged: Boolean, val startMin: Int, val endMin: Int)

    fun getRaiseWake() = bytes(0x02, 0xB1)

    fun parseRaiseWake(b: ByteArray): RaiseWake? {
        if (b.size < 9 || b[0] != 0x02.toByte() || b[1] != 0xB1.toByte()) return null
        fun u(i: Int) = b[i].toInt() and 0xFF
        return RaiseWake(u(2) == 0xAA, u(3), u(4) == 1, u(5) * 60 + u(6), u(7) * 60 + u(8))
    }

    fun setRaiseWake(r: RaiseWake) = bytes(
        0x03, 0x28, if (r.on) 0xAA else 0x55, r.seconds.coerceIn(1, 255), if (r.ranged) 1 else 0,
        r.startMin / 60, r.startMin % 60, r.endMin / 60, r.endMin % 60,
    )

    /**
     * Automatic workout detection. Read with 02 ea (reply: 00 + 9 switches), set with 03 49
     * (9 switches + 00). Switch order per IDO's docs: walk, run, bike, auto-pause, end reminder,
     * elliptical, rowing, swim, rope skipping; aa = on, 55 = off.
     */
    const val AUTO_WALK = 0
    const val AUTO_RUN = 1
    const val AUTO_BIKE = 2

    fun getAutoSport() = bytes(0x02, 0xEA)

    fun parseAutoSport(b: ByteArray): ByteArray? =
        if (b.size >= 12 && b[0] == 0x02.toByte() && b[1] == 0xEA.toByte()) b.copyOfRange(3, 12) else null

    fun setAutoSport(switches: ByteArray) = bytes(0x03, 0x49) + switches.copyOf(9) + bytes(0x00)

    // ---- health monitoring on the watch (layouts from a capture of the official app; no read command seen) ----

    /**
     * 03 63 heart rate: all-day aa/55 | 01 | high alert aa/55 | low alert aa/55 | high bpm | low bpm
     * | 00 00 17 3b (00:00–23:59) | 08 07 00 00. The bytes are kept whole; see [Prefs.watchHr].
     */
    fun heartRatePacket(b: ByteArray) = bytes(0x03, 0x63) + b
    /** 03 45 stress: on | 09 00 | 18 00 | reminder aa/55 | days (bit 0 on, bits 1-7 Mon-Sun) | interval min u16 | 50 00 01 00 1e. */
    fun stressPacket(b: ByteArray) = bytes(0x03, 0x45) + b
    /** 03 44 SpO2: all-day aa/55 | 00 00 | 17 3b | low alert aa/55 | low % | 01 1e. */
    fun spo2Packet(b: ByteArray) = bytes(0x03, 0x44) + b
    /** Read-backs of the three above (02 63 and 02 44 are in IDO's docs, 02 45 follows the pattern). Reply layout not seen yet. */
    val GET_HEALTH_SETTINGS = listOf(0x63, 0x45, 0x44).map { bytes(0x02, it) }

    /**
     * Watch pages ("tiles"): read 02 a8 → 01 | 08 | list count | ids… (padded) | shown count;
     * the first <shown> ids are visible. Write 03 61 | count | ids…, padded to 18 bytes.
     */
    data class Pages(val ids: List<Int>, val shown: Int)

    fun getPages() = bytes(0x02, 0xA8)

    fun parsePages(b: ByteArray): Pages? {
        if (b.size < 20 || b[0] != 0x02.toByte() || b[1] != 0xA8.toByte()) return null
        val n = (b[4].toInt() and 0xFF).coerceAtMost(b.size - 6)
        val ids = (0 until n).map { b[5 + it].toInt() and 0xFF }.filter { it != 0 }
        val shown = (b[b.size - 1].toInt() and 0xFF).coerceIn(0, ids.size)
        return Pages(ids, shown)
    }

    fun setPages(shownIds: List<Int>): ByteArray {
        val out = ByteArray(20)
        out[0] = 0x03; out[1] = 0x61; out[2] = shownIds.size.toByte()
        shownIds.take(17).forEachIndexed { i, id -> out[3 + i] = id.toByte() }
        return out
    }

    /** Units and watch language: 03 11, captured bytes with the language at position 4 (IDO codes, 2 = English). */
    fun setLanguage(code: Int) = bytes(0x03, 0x11, 0x01, 0x01, 0x01, 0x00, code, 0x01, 0x00, 0x00, 0x01, 0x01, 0x01, 0x01, 0x01, 0x00, 0x00)

    /** 07 40 00 00 08 / 10: a setting was changed on the watch itself. */
    fun isSettingChanged(b: ByteArray) = isEvent(b) && b.size >= 5 && b[2] == 0x00.toByte() &&
        (b[4] == 0x08.toByte() || b[4] == 0x10.toByte())

    /**
     * 02 b6: a block of the watch's own on/off switches (aa = on, 55 = off). VeryFit reads it on its
     * notification page. Which byte is which is not known yet, so the log compares it with the value
     * read on 28 Nov, when alerts on the watch still buzzed.
     */
    fun getSwitches() = bytes(0x02, 0xB6)
    val SWITCHES_WHEN_ALERTS_WORKED = bytes(
        0xaa, 0xaa, 0xaa, 0xaa, 0x00, 0x55, 0x55, 0xaa, 0x00, 0x55, 0x01, 0x01, 0x01, 0x01, 0x00, 0x01, 0xaa, 0xaa,
    )

    fun describeSwitches(b: ByteArray): String {
        val now = b.copyOfRange(2, b.size)
        val diffs = SWITCHES_WHEN_ALERTS_WORKED.indices.filter { i ->
            i >= now.size || now[i] != SWITCHES_WHEN_ALERTS_WORKED[i]
        }
        return if (diffs.isEmpty()) "watch switches: same as on 28 Nov, when alerts still buzzed"
        else "watch switches DIFFER from 28 Nov (when alerts buzzed) at " + diffs.joinToString { i ->
            "byte ${i + 2}: was %02x, now %s".format(
                SWITCHES_WHEN_ALERTS_WORKED[i], if (i < now.size) "%02x".format(now[i]) else "missing",
            )
        }
    }

    /** Tells the watch the phone's media volume: 03 e3 | max steps | current step. */
    fun setVolume(max: Int, current: Int) = bytes(0x03, 0xE3, max.coerceIn(0, 255), current.coerceIn(0, 255))

    // ---- watch setup (layouts: IDO C SDK protocol.h, byte-checked against A200 captures) ----

    private fun onOff(on: Boolean) = if (on) 0xAA else 0x55

    /** 03 10 height cm, weight kg×100 (u16), sex (0 male, 1 female), birth year u16, month, day. */
    fun setProfile(heightCm: Int, weightKg10: Int, female: Boolean, birthYear: Int, birthMonth: Int, birthDay: Int): ByteArray {
        val w = weightKg10 * 10
        return bytes(0x03, 0x10, heightCm.coerceIn(50, 250), w and 0xFF, (w shr 8) and 0xFF, if (female) 1 else 0,
            birthYear and 0xFF, birthYear shr 8, birthMonth, birthDay)
    }

    /**
     * 03 11 units: distance, weight, temperature (1 metric / 2 imperial), stride 0, language,
     * 1 = 24 h / 2 = 12 h, run stride 0, GPS stride 0, week starts Monday (0), kcal, pool m,
     * cycling, walking/running (1 km / 2 mi), stride unit 0, height unit 0.
     */
    fun setUnits(language: Int, metric: Boolean, h24: Boolean): ByteArray {
        val u = if (metric) 1 else 2
        return bytes(0x03, 0x11, u, u, u, 0x00, language, if (h24) 1 else 2, 0x00, 0x00, 0x00, 0x01, u, u, u, 0x00, 0x00)
    }

    /** 03 22: 00 = worn on the left wrist, 01 = right. */
    fun setWrist(left: Boolean) = bytes(0x03, 0x22, if (left) 0 else 1)

    /** 03 03 step goal (type 0 = steps, u32, daily), padded to 17 bytes as the official app does. */
    fun setStepGoal(steps: Int) = bytes(0x03, 0x03, 0x00, steps and 0xFF, (steps shr 8) and 0xFF, (steps shr 16) and 0xFF, 0,
        0, 0, 0, 0, 0x01, 0, 0, 0, 0, 0)

    /** 03 04 sleep goal hours, minutes. */
    fun setSleepGoal(minutes: Int) = bytes(0x03, 0x04, minutes / 60, minutes % 60)

    /** 03 43 active kcal u32, distance m u32, active seconds u32, kcal slider min/max u16, active hours, 0. */
    fun setCalorieDistanceGoal(kcal: Int, meters: Int, activeMin: Int): ByteArray {
        val s = activeMin * 60
        fun u32(v: Int) = intArrayOf(v and 0xFF, (v shr 8) and 0xFF, (v shr 16) and 0xFF, (v ushr 24) and 0xFF)
        return bytes(0x03, 0x43, *u32(kcal), *u32(meters), *u32(s), 0xFA, 0x00, 0x0E, 0x06, 0x0C, 0x00)
    }

    /** 03 29 do not disturb: on, start h:m, end h:m, 02 = has a time range, every day, nap window off. */
    fun setDnd(on: Boolean, startMin: Int, endMin: Int) = bytes(0x03, 0x29, onOff(on), startMin / 60, startMin % 60,
        endMin / 60, endMin % 60, 0x02, 0xFE, 0x55, 0, 0, 0, 0, 0x55, 0x55)

    /** 03 31 bedtime (sleep period): on, start h:m, end h:m. */
    fun setBedtime(on: Boolean, startMin: Int, endMin: Int) = bytes(0x03, 0x31, onOff(on), startMin / 60, startMin % 60,
        endMin / 60, endMin % 60)

    /**
     * 03 32 brightness: level %, 01 = set by the user, mode 0 (fixed level), night mode (3 = dim in the
     * window, 1 = off), window h:m–h:m, night level, screen-on seconds 5.
     */
    fun setBrightness(level: Int, night: Boolean, startMin: Int, endMin: Int, nightLevel: Int) = bytes(0x03, 0x32,
        level.coerceIn(5, 100), 0x01, 0x00, if (night) 3 else 1, startMin / 60, startMin % 60, endMin / 60, endMin % 60,
        nightLevel.coerceIn(0, 100), 0x05)

    // ---- workouts started from the phone (10 01..05; watch side 10 06..08) ----

    /** Session key: day, hour, minute, second of the start. */
    class Session(val day: Int, val hour: Int, val minute: Int, val second: Int) {
        fun bytes() = intArrayOf(day, hour, minute, second)
    }

    fun appWorkoutStart(s: Session, sport: Int) = bytes(0x10, 0x01, *s.bytes(), sport, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)

    /** 56-bit LSB-first field: duration s (20 bits), kcal (18), distance in 0.01 km (18). */
    private fun progressBits(seconds: Int, kcal: Int, distance10m: Int): IntArray {
        val v = (seconds.toLong() and 0xFFFFF) or ((kcal.toLong() and 0x3FFFF) shl 20) or ((distance10m.toLong() and 0x3FFFF) shl 38)
        return IntArray(7) { ((v shr (8 * it)) and 0xFF).toInt() }
    }

    fun appWorkoutProgress(s: Session, seconds: Int, kcal: Int, distance10m: Int) =
        bytes(0x10, 0x02, *s.bytes(), if (distance10m == 0) 1 else 0, *progressBits(seconds, kcal, distance10m))

    fun appWorkoutEnd(s: Session, seconds: Int, kcal: Int, distance10m: Int, sport: Int, save: Boolean) =
        bytes(0x10, 0x03, *s.bytes(), *progressBits(seconds, kcal, distance10m), sport, if (save) 1 else 0)

    fun appWorkoutPause(s: Session, h: Int, m: Int, sec: Int) = bytes(0x10, 0x04, *s.bytes(), h, m, sec)
    fun appWorkoutResume(s: Session) = bytes(0x10, 0x05, *s.bytes())

    /** Replies from the watch during a phone-started workout: 10 01 ret (0 OK, 1 busy, 2 low battery, 3 charging). */
    fun isAppWorkoutReply(b: ByteArray, key: Int) = b.size >= 3 && b[0] == 0x10.toByte() && b[1] == key.toByte()

    /** 10 02 reply: status, then steps (20 bits), kcal (18), distance (18), heart rate. */
    fun appWorkoutLiveHr(b: ByteArray) = if (b.size >= 11) b[10].u() else 0
    fun appWorkoutLiveSteps(b: ByteArray) = if (b.size >= 6) (b[3].u() or (b[4].u() shl 8) or ((b[5].u() and 0x0F) shl 16)) else 0

    /** 10 06 / 07 / 08: the watch ended / paused / resumed the phone-started workout. */
    fun appWorkoutEndReply() = bytes(0x10, 0x06, 0, 0, 0, 0, 0, 0, 0, 0)
    fun appWorkoutOk(key: Int) = bytes(0x10, key, 0)

    /** Short human-readable note for a reply, where we understand it. */
    fun describe(b: ByteArray): String? {
        if (b.size < 2) return null
        val cmd = b[0].toInt() and 0xFF
        val key = b[1].toInt() and 0xFF
        return when {
            // Byte 7 = battery level: matches the 02 05 battery reply (log 9 Dec).
            cmd == 0x02 && key == 0x01 && b.size >= 13 ->
                "status reply; battery ${b[7].toInt() and 0xFF}%"
            cmd == 0x02 && key == 0x04 && b.size >= 8 ->
                "MAC " + b.copyOfRange(2, 8).joinToString(":") { "%02X".format(it) }
            cmd == 0x02 && key == 0xF0 && b.size >= 4 ->
                "max packet ${((b[2].toInt() and 0xFF) shl 8) or (b[3].toInt() and 0xFF)} bytes"
            cmd == 0x03 && key == 0x01 -> "time set OK"
            cmd == 0x02 && key == 0xB1 -> parseRaiseWake(b)?.let { r ->
                "raise to wake " + (if (r.on) "on" else "off") + ", ${r.seconds} s" +
                    if (r.ranged) ", only %02d:%02d–%02d:%02d".format(r.startMin / 60, r.startMin % 60, r.endMin / 60, r.endMin % 60) else ""
            }
            cmd == 0x02 && key == 0xEA -> parseAutoSport(b)?.let { s ->
                "auto workout detection: walk " + (if (s[AUTO_WALK] == 0xAA.toByte()) "on" else "off") +
                    ", run " + (if (s[AUTO_RUN] == 0xAA.toByte()) "on" else "off")
            }
            cmd == 0x02 && key == 0xB6 -> describeSwitches(b)
            cmd == 0x03 && key == 0x28 -> "raise to wake saved"
            cmd == 0x02 && key == 0xA8 -> parsePages(b)?.let { "watch pages: ${it.shown} of ${it.ids.size} shown" }
            cmd == 0x03 && key == 0x61 -> "watch pages saved"
            cmd == 0x03 && key == 0x63 -> "heart rate settings saved"
            cmd == 0x03 && key == 0x45 -> "stress settings saved"
            cmd == 0x03 && key == 0x44 -> "SpO2 settings saved"
            cmd == 0x03 && key == 0x11 -> "watch language saved"
            cmd == 0x03 && key == 0x49 -> "auto workout detection saved"
            cmd == 0x03 && key == 0x13 -> "button shortcut answered"
            cmd == 0x07 && key == 0x02 && b.size >= 3 -> if (b[2] == 0x00.toByte()) "Find phone started on the watch" else "Find phone stopped on the watch"
            cmd == 0x07 && key == 0x40 && b.size >= 5 && b[2] == 0x00.toByte() && b[4] == 0x04.toByte() -> "screen brightness changed (auto-acked)"
            cmd == 0x07 && key == 0x40 && b.size >= 3 -> "watch event 0x%02x (auto-acked)".format(b[2]) +
                if (b[2] == EVENT_ICON_MISSING) ": watch has no picture for that icon" else ""
            cmd == 0x33 && b.size >= 10 && b[1] == 0xDA.toByte() && b[2] == 0xAD.toByte() -> {
                val v3cmd = (b[8].toInt() and 0xFF) or ((b[9].toInt() and 0xFF) shl 8)
                "V3 reply to command 0x%04x".format(v3cmd) +
                    if (v3cmd == IdoV3.CMD_NOTIFICATION && b.size >= 14) " (notification; status ${b[12]} ${b[13]})" else ""
            }
            cmd == 0x33 -> "V3 continuation"
            else -> null
        }
    }

    internal fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
}

/**
 * IDO "V3" framed messages, used for notifications, weather, music lists, etc.
 *
 * Over the air: 0x33, then the frame. Frame:
 *   DA AD | DA AD 01 | length (u16 LE, counted from the second DA AD through the CRC)
 *   | command (u16 LE) | sequence (u16 LE) | payload | CRC (u16 LE)
 * CRC = CRC-16/CCITT-FALSE (poly 0x1021, init 0xFFFF) over everything after the 0x33
 * except the CRC itself. Verified against 32 captured frames.
 * Frames longer than one packet continue in packets that start with 0x33 only.
 */
object IdoV3 {
    const val CMD_NOTIFICATION = 0x0060
    const val CMD_ICON_LIST = 0x003C

    /** Request payload the official app sends for the icon list. */
    val ICON_LIST_REQUEST = byteArrayOf(0x00, 0x00, 0x00, 0x03, 0x00, 0x00)

    /**
     * One entry of the watch's icon list. [missing] = second flag byte is 2: the watch has no
     * picture for it and sends event 0x0d asking the phone app to supply one.
     */
    data class IconInfo(val id: Int, val missing: Boolean)

    /**
     * Icon list reply: 4 header bytes, a count, then per icon notify_type (u16 LE) + 2 flag bytes.
     * Returns null if the payload doesn't fit that layout.
     */
    fun parseIconList(p: ByteArray): List<IconInfo>? {
        if (p.size < 5) return null
        val n = p[4].toInt() and 0xFF
        if (p.size < 5 + 4 * n) return null
        return List(n) { i ->
            val o = 5 + 4 * i
            IconInfo((p[o].toInt() and 0xFF) or ((p[o + 1].toInt() and 0xFF) shl 8), p[o + 3].toInt() == 2)
        }
    }

    const val CMD_MUSIC_INFO = 0x000A

    /**
     * Now-playing info for the watch's music screen (layout from captures):
     * status (0 none, 1 playing, 2 paused) | position s (u16) | length s (u16)
     * | title length (u16) | title (64 bytes) | artist length (u16) | artist (64 bytes)
     */
    fun musicInfo(status: Int, positionS: Int, lengthS: Int, title: String, artist: String): ByteArray {
        fun field(s: String): ByteArray {
            val b = utf8Prefix(s, 63)
            return Ido.bytes(b.size and 0xFF, 0) + b + ByteArray(64 - b.size)
        }
        val pos = positionS.coerceIn(0, 0xFFFF)
        val len = lengthS.coerceIn(0, 0xFFFF)
        return Ido.bytes(status, pos and 0xFF, pos shr 8, len and 0xFF, len shr 8).let { head ->
            val t = field(title)
            val a = field(artist)
            // title field = length (2) + 64 bytes; the artist follows the same way
            head + t + a
        }
    }

    // ---- watch faces: 0x0031 lists them, 0x0008 with 01 + file name switches ----
    const val CMD_FACES = 0x0031
    const val CMD_FACE_SET = 0x0008

    /**
     * File names in the face list. The watch lists the face in use first (after switching, the new
     * face moves to the front), so the first is the current one; the list keeps it too.
     */
    fun parseFaces(p: ByteArray): Pair<String, List<String>>? {
        val names = Regex("[!-~]{1,40}[.]iwf").findAll(String(p, Charsets.ISO_8859_1)).map { it.value }.toList()
        if (names.isEmpty()) return null
        return names.first() to names.distinct()
    }

    fun setFace(name: String): ByteArray {
        val out = ByteArray(31)
        out[0] = 1
        name.toByteArray(Charsets.US_ASCII).take(30).forEachIndexed { i, b -> out[1 + i] = b }
        return out
    }

    // ---- alarms: 0x000f read (payload 00), 0x000e write; both 2 header bytes + 10 × 34-byte records ----
    const val CMD_ALARMS_GET = 0x000F
    const val CMD_ALARMS_SET = 0x000E
    const val ALARM_SLOTS = 10
    private const val ALARM_SIZE = 34

    /**
     * One alarm record (layout from captures of the official app):
     * id | 55 in use / aa deleted | type | hour | minute | repeat (bit 0 = on, bit 1 Monday … bit 7 Sunday)
     * | 4 bytes we keep as the watch sent them (snooze settings) | name (24 bytes, UTF-8).
     */
    data class Alarm(
        val id: Int, val used: Boolean, val hour: Int, val minute: Int, val on: Boolean, val days: Int,
        val name: String, val type: Int = 0, val extra: ByteArray = byteArrayOf(0x00, 0x0A, 0x00, 0x03),
    )

    fun parseAlarms(p: ByteArray): List<Alarm>? {
        if (p.size < 2 + ALARM_SLOTS * ALARM_SIZE) return null
        return List(ALARM_SLOTS) { i ->
            val o = 2 + i * ALARM_SIZE
            fun u(k: Int) = p[o + k].toInt() and 0xFF
            val nameBytes = p.copyOfRange(o + 10, o + ALARM_SIZE).let { b -> b.copyOf(b.indexOf(0).takeIf { it >= 0 } ?: b.size) }
            Alarm(
                id = u(0).takeIf { it in 1..ALARM_SLOTS } ?: (i + 1), used = u(1) == 0x55, type = u(2),
                hour = u(3).coerceIn(0, 23), minute = u(4).coerceIn(0, 59), on = (u(5) and 1) == 1, days = (u(5) shr 1) and 0x7F,
                extra = p.copyOfRange(o + 6, o + 10), name = String(nameBytes, Charsets.UTF_8),
            )
        }
    }

    fun alarmsPayload(alarms: List<Alarm>): ByteArray {
        val out = ByteArray(2 + ALARM_SLOTS * ALARM_SIZE)
        out[0] = 0; out[1] = ALARM_SLOTS.toByte()
        for (i in 0 until ALARM_SLOTS) {
            val a = alarms.getOrNull(i) ?: Alarm(i + 1, false, 0, 0, false, 0, "")
            val o = 2 + i * ALARM_SIZE
            out[o] = (i + 1).toByte()
            out[o + 1] = (if (a.used) 0x55 else 0xAA).toByte()
            if (a.used) {
                out[o + 2] = a.type.toByte(); out[o + 3] = a.hour.toByte(); out[o + 4] = a.minute.toByte()
                out[o + 5] = ((if (a.on) 1 else 0) or ((a.days and 0x7F) shl 1)).toByte()
                utf8Prefix(a.name, 23).copyInto(out, o + 10)
            }
            // Snooze bytes as the official app writes them (it sends 00 for the third one).
            val e = a.extra.copyOf(4)
            out[o + 6] = e[0]; out[o + 7] = if (e[1] == 0.toByte()) 0x0A else e[1]; out[o + 8] = 0; out[o + 9] = if (e[3] == 0.toByte()) 0x03 else e[3]
        }
        return out
    }

    /** Sequence number of the last frame we built (to tell our replies from another app's). */
    val lastSeq get() = (seq - 1) and 0xFFFF

    private var seq = 1

    fun packets(command: Int, payload: ByteArray, maxPacket: Int = 244): List<ByteArray> {
        val frameLen = 2 + 1 + 2 + 2 + 2 + payload.size + 2 // DAAD, 01, len, cmd, seq, payload, crc
        val s = seq; seq = (seq + 1) and 0xFFFF
        val body = Ido.bytes(
            0xDA, 0xAD, 0xDA, 0xAD, 0x01,
            frameLen and 0xFF, (frameLen shr 8) and 0xFF,
            command and 0xFF, (command shr 8) and 0xFF,
            s and 0xFF, (s shr 8) and 0xFF,
        ) + payload
        val crc = crc16CcittFalse(body)
        val full = body + Ido.bytes(crc and 0xFF, (crc shr 8) and 0xFF)

        val out = mutableListOf<ByteArray>()
        var pos = 0
        while (pos < full.size) {
            val n = minOf(maxPacket - 1, full.size - pos)
            out += byteArrayOf(0x33) + full.copyOfRange(pos, pos + n)
            pos += n
        }
        return out
    }

    /**
     * Phone notification ("dynamic notification" in IDO's SDK docs), layout from a captured WhatsApp message:
     * version 01 | os_platform 01 (Android) | 00 | evt_type 01 (message) | notify_type (u16 LE; picks the
     * icon, 0x038d = WhatsApp) | msg_ID (u32, 0) | contact length (u16) | phone length (u16, 0)
     * | message length (u16) | app name items 01 | name length (u8) | language 02
     * | app name | contact (title) | message   (all UTF-8)
     */
    fun notification(app: String, title: String, message: String, appId: Int = 0x038D, msgId: Int = 0): ByteArray {
        val a = app.toByteArray(Charsets.UTF_8).take(32).toByteArray()
        val t = utf8Prefix(title, 64)
        val m = utf8Prefix(message, 150)
        return Ido.bytes(
            0x01, 0x01, 0x00, 0x01,
            appId and 0xFF, (appId shr 8) and 0xFF,
            msgId and 0xFF, (msgId shr 8) and 0xFF, (msgId shr 16) and 0xFF, (msgId ushr 24) and 0xFF,
            t.size and 0xFF, (t.size shr 8) and 0xFF,
            0x00, 0x00,
            m.size and 0xFF, (m.size shr 8) and 0xFF,
            0x01, a.size, 0x02,
        ) + a + t + m
    }

    /**
     * Quick replies (V3 0x0011, captured from the official app): list type (00 = messages, 01 = calls),
     * count, then per reply id u16 (from 1), text length, 68 bytes UTF-8 text. The watch answers 01.
     */
    /** V3 0x000C: sports shown on the watch, in order: count, then (position from 1, sport type). Empty reply = OK. */
    const val CMD_SPORT_ORDER = 0x000C
    fun sportOrder(types: List<Int>): ByteArray {
        var out = Ido.bytes(types.size)
        types.forEachIndexed { i, t -> out += Ido.bytes(i + 1, t) }
        return out
    }

    const val CMD_QUICK_REPLIES = 0x0011
    fun quickReplies(type: Int, replies: List<String>): ByteArray {
        var out = Ido.bytes(type, replies.size)
        replies.forEachIndexed { i, r ->
            val t = utf8Prefix(r, 68)
            out += Ido.bytes((i + 1) and 0xFF, (i + 1) shr 8, t.size) + t.copyOf(68)
        }
        return out
    }

    /** UTF-8 bytes of [s], cut at a character boundary so the watch never gets half a character. */
    internal fun utf8Prefix(s: String, maxBytes: Int): ByteArray {
        val sb = StringBuilder()
        var used = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val len = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
            if (used + len > maxBytes) break
            sb.appendCodePoint(cp); used += len; i += Character.charCount(cp)
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun crc16CcittFalse(data: ByteArray): Int {
        var crc = 0xFFFF
        for (byte in data) {
            crc = crc xor ((byte.toInt() and 0xFF) shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) ((crc shl 1) xor 0x1021) and 0xFFFF else (crc shl 1) and 0xFFFF }
        }
        return crc
    }
}

fun ByteArray.hex(): String = joinToString(" ") { "%02x".format(it) }

/** Parses "02 01", "0201" or "02,01" into bytes; returns null if invalid. */
fun parseHex(s: String): ByteArray? {
    val clean = s.replace(Regex("[\\s,:]"), "")
    if (clean.isEmpty() || clean.length % 2 != 0 || !clean.matches(Regex("[0-9a-fA-F]+"))) return null
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
