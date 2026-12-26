package dev.wristlink

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the background link after a phone restart or an app update, if forwarding was on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // After an in-app update: the downloaded APK is no longer needed.
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Updater.cleanup(context)
        // Alarms are cleared by a restart or an update: plan the background update check again.
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Updater.schedule(context)
        }
        // Alarms don't survive a reboot or an update; plan the next drink reminder again.
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Reminders.scheduleDrink(context)
            Advice.schedule(context)
        }
        if ((intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) &&
            Prefs.forwarding(context)
        ) {
            WatchService.start(context)
        }
    }
}
