package dev.wristlink

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder

/**
 * Foreground service that keeps the watch connected while forwarding is on.
 * Shows a quiet, permanent notification with the connection state (Android requires one).
 */
class WatchService : Service() {

    companion object {
        private const val CHANNEL = "link"
        private const val NOTIFICATION_ID = 1

        /** True while the service is running (it holds the background connection). */
        @Volatile var running = false
            private set

        /** Starts the background link if forwarding is on but the service isn't running (e.g. after an app update). */
        fun ensureRunning(ctx: Context) {
            if (!Prefs.forwarding(ctx)) return
            WatchLink.init(ctx)
            if (!running) {
                WatchLink.log("Background link wasn't running; starting it")
                start(ctx)
            }
            WatchLink.ensureConnected()
        }

        fun start(ctx: Context) {
            // Android refuses this service without the permission, and then stops the whole app for not starting it.
            if (!Setup.hasBluetooth(ctx)) {
                WatchLink.init(ctx)
                WatchLink.log("Background link not started: Nearby devices isn't allowed for WristLink")
                return
            }
            try {
                ctx.startForegroundService(Intent(ctx, WatchService::class.java))
            } catch (e: Exception) {
                WatchLink.init(ctx)
                WatchLink.log("Couldn't start background link: ${e.message}")
            }
        }

        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, WatchService::class.java))
    }

    private val onChange: () -> Unit = { updateNotification() }

    override fun onCreate() {
        super.onCreate()
        WatchLink.init(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_link), NotificationManager.IMPORTANCE_MIN).apply {
                description = getString(R.string.channel_link_detail)
                setShowBadge(false)
            }
        )
        try {
            startForeground(NOTIFICATION_ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            // Missing Bluetooth permission makes Android refuse this service type.
            WatchLink.log("Background link refused by Android: ${e.message}")
            stopSelf()
            return
        }
        running = true
        WatchLink.addListener(onChange)
        WatchLink.log("Background link started")
        Reminders.scheduleDrink(this)
        WatchLink.ensureConnected()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) WatchLink.ensureConnected() // started again while running: make sure we're connected
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        WatchLink.removeListener(onChange)
        WatchLink.log("Background link stopped")
        WatchLink.disconnect("background link stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stateText(): String = when (WatchLink.state) {
        WatchLink.State.CONNECTED -> getString(R.string.link_connected) + (WatchLink.battery?.let { getString(R.string.link_battery, it) } ?: "")
        WatchLink.State.CONNECTING -> getString(R.string.link_connecting)
        WatchLink.State.DISCONNECTED -> getString(R.string.link_retrying)
    }

    private fun build(): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_watch)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(stateText())
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
            .build()

    private var lastText: String? = null

    private fun updateNotification() {
        val text = stateText()
        if (text == lastText) return
        lastText = text
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, build())
    }
}
