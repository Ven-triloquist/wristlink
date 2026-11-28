package dev.wristlink

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the background link after a phone restart or an app update, if forwarding was on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if ((intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) &&
            Prefs.forwarding(context)
        ) {
            WatchService.start(context)
        }
    }
}
