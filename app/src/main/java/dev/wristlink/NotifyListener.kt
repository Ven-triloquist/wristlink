package dev.wristlink

import android.app.Notification
import android.content.pm.PackageManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Receives the phone's notifications (after the user grants Notification access)
 * and forwards those from the chosen apps, and optionally incoming calls, to the watch.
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
        if (pkg == packageName) return

        val n = sbn.notification
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()

        // Incoming calls: forwarded from any dialer app when the option is on, even during quiet hours.
        if (n.category == Notification.CATEGORY_CALL) {
            if (!Prefs.forwardCalls(this)) return
            val callType = ex.getInt(Notification.EXTRA_CALL_TYPE, 0)
            if (callType != 0 && callType != Notification.CallStyle.CALL_TYPE_INCOMING) return // ongoing / screening
            if (seenRecently(sbn.key, title.hashCode(), windowMs = 120_000)) return
            WatchLink.forward(label(pkg), title.ifEmpty { getString(R.string.unknown_caller) }, getString(R.string.incoming_call), Prefs.iconFor(this, pkg))
            return
        }

        if (pkg !in Prefs.apps(this)) return
        // Skip group summaries ("5 messages from 2 chats") and ongoing ones (music, "checking for messages").
        // Repeats of identical content are filtered below.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return
        if (seenRecently(sbn.key, (title + "\u0000" + text).hashCode(), windowMs = 60_000)) return

        val appName = label(pkg)
        if (Prefs.isQuietNow(this)) { WatchLink.log("Quiet hours: not forwarded ($appName)"); return }
        WatchLink.forward(appName, title.ifEmpty { appName }, text, Prefs.iconFor(this, pkg))
    }

    private fun seenRecently(key: String, hash: Int, windowMs: Long): Boolean {
        val now = SystemClock.elapsedRealtime()
        val prev = recent[key]
        if (prev != null && prev.first == hash && now - prev.second < windowMs) return true
        recent[key] = hash to now
        while (recent.size > 200) recent.remove(recent.keys.first())
        return false
    }

    private fun label(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        pkg
    }
}
