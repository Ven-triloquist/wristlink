package dev.wristlink

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * App-wide link to the watch, shared by the screen, the background service and the
 * notification listener. Keeps a log, tracks state and reconnects when asked to.
 * All state changes happen on the main thread.
 */
@SuppressLint("StaticFieldLeak", "MissingPermission")
object WatchLink {
    enum class State { DISCONNECTED, CONNECTING, CONNECTED }

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private var conn: WatchConnection? = null
    private val listeners = mutableSetOf<() -> Unit>()
    private val lines = ArrayDeque<String>()
    private val fmt = DateTimeFormatter.ofPattern("HH:mm:ss")
    private var retryMs = RETRY_MIN
    private var reconnecting = false

    var state = State.DISCONNECTED
        private set
    var battery: Int? = null
        private set

    /** When true (background forwarding on), the link reconnects by itself after a drop. */
    var keepConnected = false
        set(v) { field = v; if (!v) main.removeCallbacks(retry) }

    fun init(ctx: Context) {
        if (!::app.isInitialized) app = ctx.applicationContext
    }

    // ---- observers / log ----

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun changed() = main.post { listeners.toList().forEach { it() } }

    fun log(msg: String) {
        val line = "${LocalTime.now().format(fmt)}  $msg"
        synchronized(lines) {
            lines.addLast(line)
            while (lines.size > 400) lines.removeFirst()
        }
        changed()
    }

    fun logText(): String = synchronized(lines) { lines.joinToString("\n") }
    fun clearLog() { synchronized(lines) { lines.clear() }; changed() }

    fun hasPermission() =
        app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    // ---- connection ----

    fun connect() = main.post {
        if (conn != null) return@post
        if (!hasPermission()) { log("No Bluetooth permission. Open WristLink and allow it."); return@post }
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            log("Bluetooth is off.")
            if (keepConnected) scheduleRetry()
            return@post
        }
        val bonded = adapter.bondedDevices ?: emptySet()
        val device = bonded.firstOrNull { it.address.equals(Ido.DEFAULT_ADDRESS, true) }
            ?: bonded.firstOrNull { it.name?.contains(Ido.DEVICE_NAME, true) == true }
            ?: adapter.getRemoteDevice(Ido.DEFAULT_ADDRESS)
        setState(State.CONNECTING)
        conn = WatchConnection(app, ::log, ::onReady, ::onClosed, ::onValue)
            .also { it.connect(device, autoConnect = reconnecting) }
    }

    fun disconnect() = main.post {
        keepConnected = false
        reconnecting = false
        conn?.close() ?: setState(State.DISCONNECTED)
    }

    private fun onReady() {
        log("Ready.")
        setState(State.CONNECTED)
        retryMs = RETRY_MIN
        reconnecting = false
        conn?.send(Ido.setTime(), "set time")
        conn?.send(Ido.getStatus(), "status")
        main.removeCallbacks(poll)
        main.postDelayed(poll, POLL_MS)
    }

    private fun onClosed() {
        conn = null
        main.removeCallbacks(poll)
        setState(State.DISCONNECTED)
        if (keepConnected) scheduleRetry()
    }

    private fun onValue(v: ByteArray) {
        if (v.size >= 8 && v[0] == 0x02.toByte() && v[1] == 0x01.toByte()) {
            battery = v[7].toInt() and 0xFF
            changed()
        }
    }

    private val retry = Runnable { reconnecting = true; connect() }

    private fun scheduleRetry() {
        main.removeCallbacks(retry)
        log("Reconnecting in ${retryMs / 1000} s")
        main.postDelayed(retry, retryMs)
        retryMs = (retryMs * 2).coerceAtMost(RETRY_MAX)
    }

    /** Status poll every few minutes: keeps the battery reading fresh and the link alive. */
    private val poll = object : Runnable {
        override fun run() {
            conn?.send(Ido.getStatus(), "status")
            main.postDelayed(this, POLL_MS)
        }
    }

    private fun setState(s: State) { state = s; changed() }

    // ---- sending ----

    fun send(data: ByteArray, label: String) = main.post {
        conn?.send(data, label) ?: log("Not connected")
    }

    /** Forwards one phone notification. Returns false if the watch isn't connected right now. */
    fun forward(appName: String, title: String, text: String, iconId: Int): Boolean {
        if (state != State.CONNECTED) { log("Not forwarded (watch not connected): $appName"); return false }
        log("Forwarding from $appName")
        main.post {
            conn?.sendV3(IdoV3.CMD_NOTIFICATION, IdoV3.notification(appName, title, text, iconId), "notification")
        }
        return true
    }

    private const val RETRY_MIN = 5_000L
    private const val RETRY_MAX = 60_000L
    private const val POLL_MS = 5 * 60_000L
}
