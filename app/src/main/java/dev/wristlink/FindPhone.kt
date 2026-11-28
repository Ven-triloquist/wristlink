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
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager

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
    val ringing get() = ringtone != null

    fun toggle(ctx: Context) {
        app = ctx.applicationContext
        if (ringing) stop() else start()
    }

    private fun start() {
        WatchLink.log("Find phone: ringing")
        val uri = RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        ringtone = RingtoneManager.getRingtone(app, uri)?.apply {
            audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            isLooping = true
            play()
        }
        app.getSystemService(VibratorManager::class.java)?.defaultVibrator?.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0),
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
        )
        showNotification()
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, TIMEOUT_MS)
    }

    fun stop() {
        if (!::app.isInitialized) return
        main.removeCallbacks(timeout)
        ringtone?.stop()
        ringtone = null
        app.getSystemService(VibratorManager::class.java)?.defaultVibrator?.cancel()
        app.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        WatchLink.log("Find phone: stopped")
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
        val n = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_watch)
            .setContentTitle(app.getString(R.string.fp_title))
            .setContentText(app.getString(R.string.fp_text))
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, app.getString(R.string.stop), stopIntent).build())
            .setContentIntent(stopIntent)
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
