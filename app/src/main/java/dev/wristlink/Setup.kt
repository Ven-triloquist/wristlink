package dev.wristlink

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.provider.Settings
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Setup checks and actions shared by the screens. */
object Setup {
    const val VERYFIT_PACKAGE = "com.watch.life"

    fun hasBluetooth(c: Context) =
        c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun hasPostNotifications(c: Context) =
        c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun hasNotificationAccess(c: Context) = c.getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(c, NotifyListener::class.java))

    /** True if VeryFit can read notifications too, meaning it would forward everything a second time. */
    fun veryFitForwards(c: Context): Boolean =
        Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners")
            ?.split(':')?.any { it.startsWith("$VERYFIT_PACKAGE/") } == true

    fun setForwarding(c: Context, on: Boolean) {
        Prefs.setForwarding(c, on)
        if (on) {
            // The service keeps the link; an existing connection is simply kept (no reconnect).
            WatchService.start(c)
            WatchLink.ensureConnected()
        } else {
            WatchService.stop(c)
        }
    }

    /** Writes the full log to Downloads; returns the file name, or throws. */
    fun saveLog(c: Context): String {
        val name = "wristlink-log-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        }
        val uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("couldn't create the file")
        c.contentResolver.openOutputStream(uri)!!.use { it.write(WatchLink.logText().toByteArray()) }
        return name
    }

    fun veryFitInstalled(c: Context) = try {
        c.packageManager.getPackageInfo(VERYFIT_PACKAGE, 0); true
    } catch (e: Exception) { false }

    /** Opens Android's page for VeryFit (permissions, force stop, uninstall). */
    fun openVeryFitSettings(c: Context) {
        try {
            c.startActivity(
                android.content.Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$VERYFIT_PACKAGE"))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: Exception) { }
    }

    fun hm(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)
}
