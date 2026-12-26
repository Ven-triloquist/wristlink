package dev.wristlink

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.UUID

/**
 * One BLE link to the watch. Android only allows one GATT operation at a time,
 * so every operation goes through a small queue that waits for its callback.
 * Callers check the BLUETOOTH_CONNECT permission before using this.
 */
@SuppressLint("MissingPermission")
class WatchConnection(
    private val context: Context,
    private val log: (String) -> Unit,
    private val onReady: () -> Unit,
    private val onClosed: () -> Unit,
    private val onValue: (ByteArray) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private val ops = ArrayDeque<Pair<String, () -> Boolean>>()
    private var busy = false
    private var current: String? = null
    private var opGeneration = 0
    private var closed = false

    /** Connected, but the watch never got as far as "ready": without this the link would hang on "connecting". */
    private val setupTimeout = Runnable { log("The watch didn't finish connecting, starting over"); shutdown() }

    fun connect(device: BluetoothDevice, autoConnect: Boolean) {
        val bond = when (device.bondState) {
            BluetoothDevice.BOND_BONDED -> "paired"
            BluetoothDevice.BOND_BONDING -> "pairing in progress"
            else -> "NOT paired with this phone"
        }
        log(if (autoConnect) "Waiting for the watch…" else "Connecting to the watch ($bond)…")
        gatt = device.connectGatt(context, autoConnect, callback, BluetoothDevice.TRANSPORT_LE)
    }

    /** Closes the link; [onClosed] is called once. */
    fun close() = main.post { shutdown() }

    private fun shutdown() {
        if (closed) return
        closed = true
        main.removeCallbacks(setupTimeout)
        ops.clear(); busy = false
        gatt?.let { it.disconnect(); it.close() }
        gatt = null
        onClosed()
    }

    /**
     * [quiet]: don't write it to the log (routine repeats that would push everything else out).
     * [secret]: log only what it is and how long, as the bytes hold readable private text.
     */
    fun send(data: ByteArray, label: String = "", quiet: Boolean = false, secret: Boolean = false) {
        val shown = if (secret) "(${data.size} bytes, not shown)" else data.hex()
        enqueue(if (secret) "write $label" else "write $shown") {
            val g = gatt ?: return@enqueue false
            val ch = g.getService(Ido.SERVICE)?.getCharacteristic(Ido.WRITE)
                ?: run { log("Command channel 0AF6 not found"); return@enqueue false }
            if (!quiet) log("→ $shown" + if (label.isNotEmpty()) "   ($label)" else "")
            g.writeCharacteristic(ch, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                BluetoothStatusCodes.SUCCESS
        }
    }

    /** Sends a V3 frame, split into packets that fit the 244-byte limit. */
    fun sendV3(command: Int, payload: ByteArray, label: String, quiet: Boolean = false) {
        if (command == MUSIC_INFO) quietMusicReply = quiet
        val packets = IdoV3.packets(command, payload)
        packets.forEachIndexed { i, p ->
            send(p, if (packets.size > 1) "$label ${i + 1}/${packets.size}" else label, quiet, secret = command in SECRET)
        }
    }

    /** The watch's plain "OK" to a now-playing update that was sent quietly isn't logged either. */
    private var quietMusicReply = false
    private val MUSIC_INFO = 0x000a
    /** V3 commands that carry texts of yours: messages, reminders, quick replies and what you listen to. */
    private val SECRET = setOf(IdoV3.CMD_NOTIFICATION, IdoV3.CMD_QUICK_REPLIES, EventReminders.CMD, MUSIC_INFO)
    /** The V3 reply coming in belongs to one of [SECRET]; its next packets carry no command number of their own. */
    private var secretReply = false
    private fun isSecret(v: ByteArray): Boolean {
        if (v.isEmpty() || v[0] != 0x33.toByte()) return false
        if (v.size >= 10 && v[1] == 0xDA.toByte() && v[2] == 0xAD.toByte())
            secretReply = ((v[8].toInt() and 0xFF) or ((v[9].toInt() and 0xFF) shl 8)) in SECRET
        return secretReply
    }
    private fun isQuietReply(v: ByteArray) = quietMusicReply && v.size == 14 && v[0] == 0x33.toByte() &&
        v[1] == 0xDA.toByte() && v[5] == 0x01.toByte() && v[8] == 0x0A.toByte() && v[9] == 0x00.toByte()

    // ---- queue ----

    private fun enqueue(name: String, op: () -> Boolean) {
        main.post { if (!closed) { ops.addLast(name to op); next() } }
    }

    private fun next() {
        if (busy || closed) return
        val (name, op) = ops.removeFirstOrNull() ?: return
        busy = true
        current = name
        val gen = ++opGeneration
        val started = try { op() } catch (e: Exception) { log("Error in $name: ${e.message}"); false }
        if (!started) {
            busy = false; next(); return
        }
        main.postDelayed({
            if (busy && gen == opGeneration) { log("Timeout waiting for: $name"); busy = false; next() }
        }, 6000)
    }

    private fun opDone() = main.post { busy = false; next() }

    private fun enableNotify(uuid: UUID) = enqueue("subscribe ${short(uuid)}") {
        val g = gatt ?: return@enqueue false
        val ch = g.getService(Ido.SERVICE)?.getCharacteristic(uuid)
            ?: run { log("Channel ${short(uuid)} not found"); return@enqueue false }
        g.setCharacteristicNotification(ch, true)
        val cccd = ch.getDescriptor(Ido.CCCD) ?: run { log("No CCCD on ${short(uuid)}"); return@enqueue false }
        g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
    }

    // ---- callbacks (binder thread) ----

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                log("Connected (status $status). Discovering services…")
                main.post {
                    if (closed) return@post
                    main.postDelayed(setupTimeout, 40_000) // five steps of at most 6 s each, and some room
                    if (!g.discoverServices()) shutdown()
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                log("Link closed (status $status)")
                main.post { shutdown() }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val svc = g.getService(Ido.SERVICE)
            log("Services: ${g.services.size} found; IDO service ${if (svc != null) "present" else "MISSING"}")
            if (svc == null) { main.post { shutdown() }; return }
            enqueue("request MTU") { g.requestMtu(247) }
            Ido.NOTIFY_CHANNELS.forEach { enableNotify(it) }
            enqueue("ready") { main.removeCallbacks(setupTimeout); main.post { if (!closed) onReady() }; false }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            // Android 14+ also negotiates the MTU on its own; only our own request completes a queued op.
            main.post {
                if (busy && current == "request MTU") { log("MTU $mtu (status $status)"); busy = false; next() }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            log("Subscribed to ${short(d.characteristic.uuid)}" + if (status != 0) " — FAILED, ${gattStatus(status)}" else "")
            opDone()
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) log("Write FAILED: ${gattStatus(status)}")
            opDone()
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
            val note = Ido.describe(value)
            val shown = if (isSecret(value)) "(${value.size} bytes, not shown)" else value.hex()
            if (!isQuietReply(value)) log("← [${short(ch.uuid)}] $shown" + if (note != null) "\n     = $note" else "")
            if (ch.uuid == Ido.NOTIFY && Ido.isEvent(value)) send(Ido.ackEvent(value), "ack")
            if (ch.uuid == Ido.NOTIFY) main.post { onValue(value) }
        }
    }

    private fun short(u: UUID) = u.toString().substring(4, 8).uppercase()

    private fun gattStatus(s: Int) = when (s) {
        5 -> "insufficient authentication (5)"
        15 -> "insufficient encryption (15)"
        3 -> "write not permitted (3)"
        else -> "status $s"
    }
}
