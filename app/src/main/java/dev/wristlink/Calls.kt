package dev.wristlink

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager

/**
 * Calls on the watch the standard way: the watch's own call screen (05 01), answer / reject from
 * the watch (07 01 0c / 0d), and "stop ringing" (05 02 01) once the call is picked up or ends on the
 * phone. Answer and reject use the dialer notification's own buttons, so no phone permission is
 * needed; when a dialer doesn't offer them, Android's call API is used if WristLink may.
 */
@SuppressLint("StaticFieldLeak")
object Calls {
    private var answer: PendingIntent? = null
    private var decline: PendingIntent? = null
    private var ringingKey: String? = null
    private var ringingOnWatch = false

    /** A dialer posted or updated its call notification. */
    fun onCallNotification(ctx: Context, sbn: StatusBarNotification, name: String) {
        val n = sbn.notification
        val ex = n.extras
        when (ex.getInt(Notification.EXTRA_CALL_TYPE, 0)) {
            Notification.CallStyle.CALL_TYPE_ONGOING -> { stopRinging("call picked up"); return }
            Notification.CallStyle.CALL_TYPE_SCREENING -> return
        }
        if (sbn.key == ringingKey && ringingOnWatch) return // same call, updated notification
        ringingKey = sbn.key
        answer = pendingIntent(ex, Notification.EXTRA_ANSWER_INTENT)
        decline = pendingIntent(ex, Notification.EXTRA_DECLINE_INTENT) ?: pendingIntent(ex, Notification.EXTRA_HANG_UP_INTENT)
        val number = callerNumber(ex)
        val shown = name.ifEmpty { number.ifEmpty { ctx.getString(R.string.unknown_caller) } }
        ringingOnWatch = WatchLink.incomingCall(number, shown)
    }

    fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.key == ringingKey) stopRinging("call notification gone")
    }

    private fun stopRinging(why: String) {
        ringingKey = null
        answer = null; decline = null
        if (ringingOnWatch) {
            ringingOnWatch = false
            WatchLink.stopCallRinging(why)
        }
    }

    /** The wearer tapped answer or reject on the watch. */
    @SuppressLint("MissingPermission")
    fun onWatchButton(ctx: Context, answerIt: Boolean) {
        val pi = if (answerIt) answer else decline
        val done = try { pi?.send(); pi != null } catch (e: Exception) { false }
        if (!done) {
            val tm = ctx.getSystemService(TelecomManager::class.java)
            if (ctx.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED && tm != null) {
                try {
                    @Suppress("DEPRECATION")
                    if (answerIt) tm.acceptRingingCall() else tm.endCall()
                } catch (e: Exception) {
                    WatchLink.log("Call: Android refused (${e.javaClass.simpleName})"); return
                }
            } else {
                WatchLink.log("Call: the dialer has no ${if (answerIt) "answer" else "reject"} button WristLink can use " +
                    "(allow “Phone calls” for WristLink in Android settings)")
                return
            }
        }
        WatchLink.log(if (answerIt) "Watch: call answered" else "Watch: call rejected")
        stopRinging(if (answerIt) "answered from the watch" else "rejected from the watch")
    }

    private fun pendingIntent(ex: Bundle, key: String): PendingIntent? =
        ex.getParcelable(key, PendingIntent::class.java)

    private fun callerNumber(ex: Bundle): String {
        val person = ex.getParcelable(Notification.EXTRA_CALL_PERSON, android.app.Person::class.java)
        val uri = person?.uri.orEmpty()
        return if (uri.startsWith("tel:")) android.net.Uri.decode(uri.removePrefix("tel:")) else ""
    }
}

/**
 * Quick replies: a list of short texts stored on the watch. When you pick one for a message on the
 * watch (07 60), WristLink answers through that app's own notification reply box.
 */
object QuickReplies {
    private class Target(val key: String, val action: Notification.Action, val app: String)

    /** msg_ID sent with each forwarded notification → that notification's reply action. */
    private val targets = LinkedHashMap<Int, Target>()
    private var nextId = 1

    fun list(c: Context): List<String> {
        val saved = Prefs.wString(c, "quickReplies", "")
        return if (saved.isBlank()) c.resources.getStringArray(R.array.quick_reply_defaults).toList()
        else saved.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun setList(c: Context, replies: List<String>) =
        Prefs.setWString(c, "quickReplies", replies.map { it.trim() }.filter { it.isNotEmpty() }.take(10).joinToString("\n"))

    fun enabled(c: Context) = Prefs.wBool(c, "quickRepliesOn", true)

    /** Remembers the notification's reply action; returns the msg_ID to send with it (0 = no reply possible). */
    fun register(sbn: StatusBarNotification, app: String): Int {
        val action = sbn.notification.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
            ?: return 0
        val id = nextId
        nextId = if (nextId >= 0x7FFFFFFF) 1 else nextId + 1
        targets[id] = Target(sbn.key, action, app)
        while (targets.size > 50) targets.remove(targets.keys.first())
        return id
    }

    /** The wearer picked reply [choice] (1-based, as stored on the watch) for message [msgId]. */
    fun send(c: Context, msgId: Int, choice: Int): Boolean {
        val t = targets[msgId] ?: run { WatchLink.log("Quick reply: that message can't be answered any more"); return false }
        val text = list(c).getOrNull(choice - 1) ?: list(c).getOrNull(choice)
            ?: run { WatchLink.log("Quick reply: unknown choice $choice"); return false }
        val inputs = t.action.remoteInputs ?: return false
        val intent = Intent()
        val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } }
        RemoteInput.addResultsToIntent(inputs, intent, results)
        return try {
            t.action.actionIntent.send(c, 0, intent)
            WatchLink.log("Quick reply sent to ${t.app}")
            targets.remove(msgId)
            true
        } catch (e: Exception) {
            WatchLink.log("Quick reply failed (${e.javaClass.simpleName})"); false
        }
    }
}
