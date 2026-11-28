package dev.wristlink

import android.app.Notification
import android.content.pm.PackageManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Receives the phone's notifications (after the user grants Notification access)
 * and forwards those from the chosen apps to the watch.
 */
class NotifyListener : NotificationListenerService() {

    /** Notification key → (content hash, time) to skip repeats of the same notification. */
    private val recent = LinkedHashMap<String, Pair<Int, Long>>()

    override fun onListenerConnected() {
        WatchLink.init(this)
        WatchLink.log("Notification access active")
        if (Prefs.forwarding(this) && WatchLink.state == WatchLink.State.DISCONNECTED) WatchService.start(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        WatchLink.init(this)
        if (!Prefs.forwarding(this)) return
        val pkg = sbn.packageName
        if (pkg == packageName || pkg !in Prefs.apps(this)) return

        val n = sbn.notification
        // Skip group summaries ("5 messages from 2 chats") and ongoing ones (music, "checking for messages").
        // Repeats of identical content are filtered below.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return

        val hash = (title + "\u0000" + text).hashCode()
        val now = SystemClock.elapsedRealtime()
        val prev = recent[sbn.key]
        if (prev != null && prev.first == hash && now - prev.second < 60_000) return
        recent[sbn.key] = hash to now
        while (recent.size > 200) recent.remove(recent.keys.first())

        val appName = label(pkg)
        WatchLink.forward(appName, title.ifEmpty { appName }, text, Prefs.iconFor(this, pkg))
    }

    private fun label(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        pkg
    }
}
