package dev.wristlink

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Main screen: forwarding setup on top, test tools and the log below. */
@SuppressLint("SetTextI18n", "UseSwitchCompatOrMaterialCode")
class MainActivity : Activity() {

    private lateinit var statusView: TextView
    private lateinit var forwardSwitch: Switch
    private lateinit var accessBtn: Button
    private lateinit var appsBtn: Button
    private lateinit var connectBtn: Button
    private lateinit var iconField: EditText
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private val commandButtons = mutableListOf<View>()
    private val refresh: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WatchLink.init(this)
        setContentView(buildUi())
        if (!hasBluetoothPermission()) requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_BT)
    }

    override fun onStart() {
        super.onStart()
        WatchLink.addListener(refresh)
        render()
    }

    override fun onStop() {
        WatchLink.removeListener(refresh)
        super.onStop()
    }

    // ---- UI ----

    private fun buildUi(): View {
        val pad = dp(12)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(b.left + pad, b.top + pad, b.right + pad, b.bottom + pad); insets
        }

        statusView = TextView(this).apply { textSize = 18f; setTypeface(typeface, Typeface.BOLD) }
        root.addView(statusView)

        forwardSwitch = Switch(this).apply {
            text = "Forward notifications to the watch"
            textSize = 16f
            setPadding(0, dp(8), 0, dp(8))
            setOnClickListener { setForwarding(isChecked) }
        }
        root.addView(forwardSwitch, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        accessBtn = button("") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        appsBtn = button("") { startActivity(Intent(this, AppsActivity::class.java)) }
        root.addView(row(accessBtn, appsBtn))

        root.addView(TextView(this).apply {
            text = "Testing"; setPadding(0, dp(12), 0, 0); setTypeface(typeface, Typeface.BOLD)
        })

        connectBtn = button("Connect") {
            if (WatchLink.state == WatchLink.State.DISCONNECTED) {
                if (hasBluetoothPermission()) WatchLink.connect()
                else requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_BT)
            } else WatchLink.disconnect()
        }
        root.addView(row(
            connectBtn,
            cmd("Get status") { WatchLink.send(Ido.getStatus(), "status") },
            cmd("Set time") { WatchLink.send(Ido.setTime(), "set time") },
        ))

        val msgField = EditText(this).apply {
            hint = "test message"; setText("Hello from WristLink 👋"); inputType = InputType.TYPE_CLASS_TEXT
        }
        root.addView(LinearLayout(this).apply {
            addView(msgField, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(cmd("Test notification") {
                val icon = iconField.text.toString().toIntOrNull(16)
                if (icon == null || icon !in 0..0xFFFF) { toast("Icon ID must be hex, e.g. 038d"); return@cmd }
                val msg = msgField.text.toString().ifBlank { "Hello from WristLink" }
                WatchLink.forward("WristLink", "Test", msg, icon)
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        })

        iconField = EditText(this).apply {
            hint = "icon id (hex)"; typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText("%04x".format(Prefs.defaultIcon(this@MainActivity)))
        }
        root.addView(LinearLayout(this).apply {
            addView(TextView(this@MainActivity).apply { text = "Icon ID " })
            addView(iconField, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(button("Use for other apps") {
                val icon = iconField.text.toString().toIntOrNull(16)
                if (icon == null || icon !in 0..0xFFFF) toast("Icon ID must be hex, e.g. 038d")
                else { Prefs.setDefaultIcon(this@MainActivity, icon); toast("Saved: apps without a known icon use %04x".format(icon)) }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        })

        val raw = EditText(this).apply {
            hint = "raw hex, e.g. 02 01"; typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        root.addView(LinearLayout(this).apply {
            addView(raw, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(cmd("Send") {
                val bytes = parseHex(raw.text.toString())
                if (bytes == null) toast("Not valid hex") else WatchLink.send(bytes, "raw")
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        })

        root.addView(row(button("Copy log") { copyLog() }, button("Clear log") { WatchLink.clearLog() }))

        logView = TextView(this).apply { typeface = Typeface.MONOSPACE; textSize = 12f; setTextIsSelectable(true) }
        logScroll = ScrollView(this).apply { addView(logView) }
        root.addView(logScroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(8) })
        return root
    }

    private fun render() {
        val state = when (WatchLink.state) {
            WatchLink.State.CONNECTED -> "Connected" + (WatchLink.battery?.let { " · battery $it%" } ?: "")
            WatchLink.State.CONNECTING -> "Connecting…"
            WatchLink.State.DISCONNECTED -> "Not connected"
        }
        statusView.text = "Watch: $state"

        val forwarding = Prefs.forwarding(this)
        forwardSwitch.isChecked = forwarding
        accessBtn.text = if (hasNotificationAccess()) "Notification access ✓" else "Allow notification access"
        appsBtn.text = "Choose apps (${Prefs.apps(this).size})"

        connectBtn.isEnabled = !forwarding
        connectBtn.text = when {
            forwarding -> "Auto"
            WatchLink.state == WatchLink.State.DISCONNECTED -> "Connect"
            else -> "Disconnect"
        }
        commandButtons.forEach { it.isEnabled = WatchLink.state == WatchLink.State.CONNECTED }

        logView.text = WatchLink.logText()
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun setForwarding(on: Boolean) {
        if (on && !hasBluetoothPermission()) {
            forwardSwitch.isChecked = false
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_BT)
            return
        }
        Prefs.setForwarding(this, on)
        if (on) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            }
            if (WatchLink.state != WatchLink.State.DISCONNECTED) WatchLink.disconnect() // hand over to the service
            WatchService.start(this)
            if (!hasNotificationAccess()) toast("Now allow notification access for WristLink")
        } else {
            WatchService.stop(this)
        }
        render()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        val granted = results.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (code) {
            REQ_BT -> WatchLink.log(if (granted) "Bluetooth permission granted" else "Bluetooth permission denied; WristLink can't reach the watch without it.")
            REQ_NOTIF -> if (!granted) WatchLink.log("Status notification hidden (permission denied). Forwarding still works.")
        }
        render()
    }

    private fun hasBluetoothPermission() =
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun hasNotificationAccess() = getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(this, NotifyListener::class.java))

    private fun copyLog() {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("WristLink log", WatchLink.logText()))
        toast("Log copied")
    }

    // ---- small UI helpers ----
    private fun button(text: String, onClick: () -> Unit) =
        Button(this).apply { this.text = text; isAllCaps = false; setOnClickListener { onClick() } }

    private fun cmd(text: String, onClick: () -> Unit) = button(text, onClick).also { commandButtons += it }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        views.forEach { addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object {
        private const val REQ_BT = 1
        private const val REQ_NOTIF = 2
    }
}
