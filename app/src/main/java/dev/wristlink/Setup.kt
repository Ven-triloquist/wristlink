package dev.wristlink

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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

    private fun veryFitSettingsIntent() =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$VERYFIT_PACKAGE"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun veryFitUninstallIntent() =
        Intent(Intent.ACTION_DELETE, Uri.parse("package:$VERYFIT_PACKAGE")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Opens Android's page for VeryFit (permissions, force stop, uninstall). */
    fun openVeryFitSettings(c: Context) {
        try { c.startActivity(veryFitSettingsIntent()) } catch (e: Exception) { }
    }

    /** Asks Android to uninstall VeryFit; Android shows its own confirmation. */
    fun uninstallVeryFit(c: Context) {
        try { c.startActivity(veryFitUninstallIntent()) } catch (e: Exception) { }
    }

    private const val CHANNEL_VERYFIT = "veryfit"
    private const val VERYFIT_NOTIFICATION_ID = 40

    /**
     * Android doesn't let one app stop another or drop its Bluetooth link, so this is the closest:
     * a phone notification with one tap to VeryFit's Force stop page, or to uninstall it.
     */
    fun notifyVeryFitConnected(c: Context) {
        if (!veryFitInstalled(c)) return
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_VERYFIT, c.getString(R.string.channel_veryfit), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stop = PendingIntent.getActivity(c, 40, veryFitSettingsIntent(), flags)
        val remove = PendingIntent.getActivity(c, 41, veryFitUninstallIntent(), flags)
        val text = c.getString(R.string.veryfit_notify_text)
        val n = Notification.Builder(c, CHANNEL_VERYFIT)
            .setSmallIcon(R.drawable.ic_watch)
            .setContentTitle(c.getString(R.string.veryfit_notify_title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(stop)
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, c.getString(R.string.veryfit_stop), stop).build())
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, c.getString(R.string.veryfit_uninstall), remove).build())
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()
        try { nm.notify(VERYFIT_NOTIFICATION_ID, n) } catch (e: SecurityException) { }
    }

    fun hm(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)
}
