package dev.wristlink

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Single-screen test bench: connect, send known commands or raw hex, watch the replies. */
@SuppressLint("MissingPermission", "SetTextI18n")
class MainActivity : Activity() {

    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var connectBtn: Button
    private val commandButtons = mutableListOf<View>()
    private lateinit var watch: WatchConnection
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm:ss")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        watch = WatchConnection(this, ::log) { connected -> runOnUiThread { setConnected(connected) } }
        setContentView(buildUi())
        setConnected(false)
        log("WristLink test build. Close VeryFit first (Settings → Apps → VeryFit → Force stop), then tap Connect.")
        if (!hasPermission()) requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
    }

    override fun onDestroy() {
        if (watch.isConnected) watch.disconnect()
        super.onDestroy()
    }

    private fun buildUi(): View {
        val pad = dp(12)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(b.left + pad, b.top + pad, b.right + pad, b.bottom + pad); insets
        }

        connectBtn = button("Connect") { if (watch.isConnected) watch.disconnect() else connect() }
        root.addView(connectBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        root.addView(row(
            cmd("Get status") { watch.send(Ido.getStatus(), "status") },
            cmd("Get MAC") { watch.send(Ido.getMac(), "MAC") },
        ))
        root.addView(row(
            cmd("Packet size") { watch.send(Ido.getMaxPacket(), "packet size") },
            cmd("Set time") { watch.send(Ido.setTime(), "set time") },
        ))

        val notifText = EditText(this).apply {
            hint = "test message"
            setText("Hello from WristLink 👋")
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val notifBtn = cmd("Test notification") {
            val msg = notifText.text.toString().ifBlank { "Hello from WristLink" }
            watch.sendV3(IdoV3.CMD_NOTIFICATION, IdoV3.notification("WristLink", "Test", msg), "notification")
        }
        root.addView(LinearLayout(this).apply {
            addView(notifText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(notifBtn, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        })

        val raw = EditText(this).apply {
            hint = "raw hex, e.g. 02 01"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            typeface = Typeface.MONOSPACE
        }
        val sendRaw = cmd("Send") {
            val bytes = parseHex(raw.text.toString())
            if (bytes == null) toast("Not valid hex") else watch.send(bytes, "raw")
        }
        root.addView(LinearLayout(this).apply {
            addView(raw, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(sendRaw, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        })

        root.addView(row(
            button("Copy log") { copyLog() },
            button("Clear log") { logView.text = "" },
        ))

        logView = TextView(this).apply {
            typeface = Typeface.MONOSPACE; textSize = 12f; setTextIsSelectable(true)
        }
        logScroll = ScrollView(this).apply { addView(logView) }
        root.addView(logScroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = pad })
        return root
    }

    private fun connect() {
        if (!hasPermission()) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1); return
        }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) { log("Bluetooth is off. Turn it on first."); return }
        val bonded: Set<BluetoothDevice> = adapter.bondedDevices ?: emptySet()
        val match = bonded.firstOrNull { it.address.equals(Ido.DEFAULT_ADDRESS, true) }
            ?: bonded.firstOrNull { it.name?.contains(Ido.DEVICE_NAME, true) == true }
        if (match == null) {
            log("Watch not in this phone's paired list. Paired: " +
                bonded.joinToString { "${it.name} ${it.address}" }.ifEmpty { "none" })
            log("Trying the known address anyway…")
        }
        watch.connect(match ?: adapter.getRemoteDevice(Ido.DEFAULT_ADDRESS))
        connectBtn.text = "Disconnect"
    }

    private fun setConnected(connected: Boolean) {
        connectBtn.text = if (connected || watch.isConnected) "Disconnect" else "Connect"
        commandButtons.forEach { it.isEnabled = connected }
    }

    private fun log(msg: String) = runOnUiThread {
        logView.append("${LocalTime.now().format(timeFmt)}  $msg\n")
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun copyLog() {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("WristLink log", logView.text))
        toast("Log copied")
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) log("Bluetooth permission granted")
        else log("Bluetooth permission denied. The app can't reach the watch without it.")
    }

    private fun hasPermission() =
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    // ---- small UI helpers ----
    private fun button(text: String, onClick: () -> Unit) =
        Button(this).apply { this.text = text; isAllCaps = false; setOnClickListener { onClick() } }

    private fun cmd(text: String, onClick: () -> Unit) = button(text, onClick).also { commandButtons += it }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        views.forEach { addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
