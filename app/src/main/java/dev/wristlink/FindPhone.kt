package dev.wristlink

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * "Find phone" from the watch: rings (alarm sound, so it's loud even on silent) and vibrates
 * until the watch button is pressed again, Stop is tapped, or 45 seconds pass.
 */
@SuppressLint("StaticFieldLeak")
object FindPhone {
    private const val CHANNEL = "find_phone"
    private const val NOTIFICATION_ID = 2
    private const val TIMEOUT_MS = 45_000L
    const val ACTION_STOP = "dev.wristlink.STOP_FIND_PHONE"

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    val ringing get() = active

    /**
     * Started (rather than ringtone set), so a ring that failed to play can still be stopped from the
     * watch. Compose state, so the full-screen Find phone screen closes when the ring stops.
     */
    private var active by mutableStateOf(false)
    private var lastToggle = 0L
    /** Alarm volume before we turned it up, restored on stop. */
    private var savedVolume: Int? = null

    fun toggle(ctx: Context) {
        app = ctx.applicationContext
        // The watch can repeat the event; a second one right after the first would stop the ring at once.
        val now = SystemClock.elapsedRealtime()
        if (now - lastToggle < 2_000) { WatchLink.log("Find phone: repeated press ignored"); return }
        lastToggle = now
        if (active) stop() else start()
    }

    private fun start() {
        active = true
        showNotification()
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, TIMEOUT_MS)
        // Loud enough to hear: raise the alarm volume to at least 80 % while ringing.
        try {
            val am = app.getSystemService(AudioManager::class.java)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val cur = am.getStreamVolume(AudioManager.STREAM_ALARM)
            val want = (max * 0.8f).toInt().coerceAtLeast(1)
            if (cur < want) { savedVolume = cur; am.setStreamVolume(AudioManager.STREAM_ALARM, want, 0) }
            WatchLink.log("Find phone: alarm volume $cur/$max" + if (cur < want) " → $want" else "")
        } catch (e: Exception) {
            WatchLink.log("Find phone: couldn’t change the volume (${e.javaClass.simpleName})")
        }
        try {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ringtone = RingtoneManager.getRingtone(app, uri)?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                isLooping = true
                play()
            }
            WatchLink.log(if (ringtone != null) "Find phone: ringing ($uri)" else "Find phone: no sound found to play ($uri)")
        } catch (e: Exception) {
            WatchLink.log("Find phone: sound failed (${e.javaClass.simpleName}: ${e.message})")
        }
        try {
            app.getSystemService(VibratorManager::class.java)?.defaultVibrator?.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
            )
        } catch (e: Exception) {
            WatchLink.log("Find phone: vibration failed (${e.javaClass.simpleName})")
        }
    }

    fun stop() {
        if (!::app.isInitialized) return
        active = false
        main.removeCallbacks(timeout)
        try { ringtone?.stop() } catch (_: Exception) {}
        ringtone = null
        savedVolume?.let { v ->
            try { app.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, v, 0) } catch (_: Exception) {}
        }
        savedVolume = null
        app.getSystemService(VibratorManager::class.java)?.defaultVibrator?.cancel()
        app.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        WatchLink.log("Find phone: stopped")
        // Close the Find phone screen on the watch too (06 07 01).
        if (WatchLink.state == WatchLink.State.CONNECTED) WatchLink.send(Ido.findPhoneOver(), "phone found")
    }

    private val timeout = Runnable { stop() }

    private fun showNotification() {
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.fp_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                description = app.getString(R.string.fp_channel_detail)
                setSound(null, null) // the ringtone plays separately
            }
        )
        val stopIntent = PendingIntent.getBroadcast(
            app, 0, Intent(ACTION_STOP).setPackage(app.packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Full-screen: turns the screen on and shows a big Stop button, even on the lock screen.
        // With the phone in use, Android shows it as a pop-up notification instead.
        val screen = PendingIntent.getActivity(
            app, 1, Intent(app, FindPhoneActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (android.os.Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent())
            WatchLink.log("Find phone: Android doesn’t allow WristLink full-screen alerts, so it shows a notification only")
        val n = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_watch)
            .setContentTitle(app.getString(R.string.fp_title))
            .setContentText(app.getString(R.string.fp_text))
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, app.getString(R.string.stop), stopIntent).build())
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .build()
        nm.notify(NOTIFICATION_ID, n)
    }

    /** Handles the notification's Stop button. */
    class StopReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == ACTION_STOP) stop()
        }
    }
}
