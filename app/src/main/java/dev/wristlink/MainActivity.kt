package dev.wristlink

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.provider.MediaStore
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
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Main screen: forwarding setup, watch tools, then the recent log. Everything scrolls together. */
@SuppressLint("SetTextI18n", "UseSwitchCompatOrMaterialCode")
class MainActivity : Activity() {

    private lateinit var statusView: TextView
    private lateinit var forwardSwitch: Switch
    private lateinit var accessBtn: Button
    private lateinit var appsBtn: Button
    private lateinit var quietSwitch: Switch
    private lateinit var quietBtn: Button
    private lateinit var callsSwitch: Switch
    private lateinit var tourBtn: Button
    private lateinit var connectBtn: Button
    private lateinit var iconField: EditText
    private lateinit var logView: TextView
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
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(col) }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(b.left + pad, b.top + pad, b.right + pad, b.bottom + pad); insets
        }

        statusView = TextView(this).apply { textSize = 18f; setTypeface(typeface, Typeface.BOLD) }
        col.addView(statusView)

        // -- forwarding --
        col.addView(header("Notifications"))
        forwardSwitch = switch("Forward notifications to the watch") { setForwarding(it) }
        col.addView(forwardSwitch)
        accessBtn = button("") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        appsBtn = button("") { startActivity(Intent(this, AppsActivity::class.java)) }
        col.addView(row(accessBtn, appsBtn))
        callsSwitch = switch("Also forward incoming calls") { Prefs.setForwardCalls(this, it) }
        col.addView(callsSwitch)
        quietSwitch = switch("Quiet hours (don't forward)") { Prefs.setQuietOn(this, it); render() }
        quietBtn = button("") { pickQuietHours() }
        col.addView(row(quietSwitch, quietBtn))

        // -- icons --
        col.addView(header("Watch icons"))
        tourBtn = cmd("") { if (WatchLink.tourRunning) WatchLink.stopIconTour() else WatchLink.startIconTour() }
        col.addView(tourBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        col.addView(note("Sends one test notification per icon your watch knows, labelled with its ID. " +
            "Then long-press an app in “Choose apps” to give it the right icon."))

        // -- testing --
        col.addView(header("Testing"))
        connectBtn = button("Connect") {
            if (WatchLink.state == WatchLink.State.DISCONNECTED) {
                if (hasBluetoothPermission()) WatchLink.connect()
                else requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_BT)
            } else WatchLink.disconnect()
        }
        col.addView(row(
            connectBtn,
            cmd("Get status") { WatchLink.send(Ido.getStatus(), "status") },
            cmd("Set time") { WatchLink.send(Ido.setTime(), "set time") },
        ))

        val msgField = EditText(this).apply {
            hint = "test message"; setText("Hello from WristLink 👋"); inputType = InputType.TYPE_CLASS_TEXT
        }
        col.addView(LinearLayout(this).apply {
            addView(msgField, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(cmd("Test notification") {
                val icon = parseIcon(iconField.text.toString()) ?: return@cmd
                val msg = msgField.text.toString().ifBlank { "Hello from WristLink" }
                WatchLink.forward("WristLink", "Test", msg, icon)
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        })

        iconField = EditText(this).apply {
            hint = "icon id (hex)"; typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText("%04x".format(Prefs.defaultIcon(this@MainActivity)))
        }
        col.addView(LinearLayout(this).apply {
            addView(TextView(this@MainActivity).apply { text = "Icon ID " })
            addView(iconField, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(button("Default for all apps") {
                val icon = parseIcon(iconField.text.toString()) ?: return@button
                Prefs.setDefaultIcon(this@MainActivity, icon)
                toast("Apps without their own icon now use %04x".format(icon))
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        })

        val raw = EditText(this).apply {
            hint = "raw hex, e.g. 02 01"; typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        col.addView(LinearLayout(this).apply {
            addView(raw, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(cmd("Send") {
                val bytes = parseHex(raw.text.toString())
                if (bytes == null) toast("Not valid hex") else WatchLink.send(bytes, "raw")
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        })

        // -- log --
        col.addView(header("Log"))
        col.addView(note("Everything the watch sends is logged, also while VeryFit is using it. " +
            "Press something on the watch and look for “WATCH EVENT”."))
        col.addView(row(
            button("Save log") { saveLog() },
            button("Copy log") { copyLog() },
            button("Clear") { WatchLink.clearLog() },
        ))
        logView = TextView(this).apply { typeface = Typeface.MONOSPACE; textSize = 11f; setTextIsSelectable(true) }
        col.addView(logView)
        return scroll
    }

    private fun render() {
        val state = when (WatchLink.state) {
            WatchLink.State.CONNECTED -> "Connected" + (WatchLink.battery?.let { " · battery $it%" } ?: "")
            WatchLink.State.CONNECTING -> "Connecting…"
            WatchLink.State.DISCONNECTED -> "Not connected"
        }
        statusView.text = "Watch: $state" +
            if (WatchLink.otherAppActive) "\n⚠ VeryFit is also using the watch (force-stop it)" else ""

        val forwarding = Prefs.forwarding(this)
        forwardSwitch.isChecked = forwarding
        accessBtn.text = if (hasNotificationAccess()) "Notification access ✓" else "Allow notification access"
        appsBtn.text = "Choose apps (${Prefs.apps(this).size})"
        callsSwitch.isChecked = Prefs.forwardCalls(this)
        quietSwitch.isChecked = Prefs.quietOn(this)
        quietBtn.text = "${hm(Prefs.quietStart(this))}–${hm(Prefs.quietEnd(this))}"

        val icons = WatchLink.icons.size
        tourBtn.text = when {
            WatchLink.tourRunning -> "Stop icon tour"
            icons > 0 -> "Icon tour ($icons icons)"
            else -> "Icon tour (connect first)"
        }

        connectBtn.isEnabled = !forwarding
        connectBtn.text = when {
            forwarding -> "Auto"
            WatchLink.state == WatchLink.State.DISCONNECTED -> "Connect"
            else -> "Disconnect"
        }
        commandButtons.forEach { it.isEnabled = WatchLink.state == WatchLink.State.CONNECTED }

        // Newest first, so the latest lines are visible without scrolling the whole log.
        logView.text = WatchLink.logText(lastLines = 200).lines().asReversed().joinToString("\n")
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

    private fun pickQuietHours() {
        val s = Prefs.quietStart(this)
        val e = Prefs.quietEnd(this)
        TimePickerDialog(this, { _, sh, sm ->
            TimePickerDialog(this, { _, eh, em ->
                Prefs.setQuietHours(this, sh * 60 + sm, eh * 60 + em); render()
            }, e / 60, e % 60, true).apply { setTitle("Quiet hours end") }.show()
        }, s / 60, s % 60, true).apply { setTitle("Quiet hours start") }.show()
    }

    private fun saveLog() {
        val name = "wristlink-log-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        }
        try {
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("no file created")
            contentResolver.openOutputStream(uri)!!.use { it.write(WatchLink.logText().toByteArray()) }
            toast("Saved to Downloads/$name")
        } catch (ex: Exception) {
            toast("Couldn't save: ${ex.message}")
        }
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

    private fun parseIcon(s: String): Int? {
        val id = s.trim().toIntOrNull(16)
        if (id == null || id !in 0..0xFFFF) { toast("Icon ID must be hex, e.g. 038d"); return null }
        return id
    }

    // ---- small UI helpers ----
    private fun button(text: String, onClick: () -> Unit) =
        Button(this).apply { this.text = text; isAllCaps = false; setOnClickListener { onClick() } }

    private fun cmd(text: String, onClick: () -> Unit) = button(text, onClick).also { commandButtons += it }

    private fun switch(text: String, onChange: (Boolean) -> Unit) = Switch(this).apply {
        this.text = text; textSize = 15f; setPadding(0, dp(6), 0, dp(6))
        setOnClickListener { onChange(isChecked) }
    }

    private fun header(text: String) = TextView(this).apply {
        this.text = text; textSize = 15f; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(16), 0, dp(4))
    }

    private fun note(text: String) = TextView(this).apply { this.text = text; textSize = 12f; alpha = 0.75f }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        views.forEach { addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
    }

    private fun hm(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object {
        private const val REQ_BT = 1
        private const val REQ_NOTIF = 2
    }
}
