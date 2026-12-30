package dev.wristlink

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.wristlink.health.Water
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Drink reminder (scheduled by WristLink and shown on the watch) and the watch's own move reminder.
 * The drink reminder uses AlarmManager, so it also fires when the phone is idle; the time can be
 * a few minutes late because Android batches alarms to save battery.
 */
object Reminders {
    private const val ACTION_DRINK = "dev.wristlink.DRINK_REMINDER"

    /** Sends the move-reminder settings to the watch, if the user set them in WristLink. */
    fun pushMoveReminder(ctx: Context) {
        if (!Prefs.moveConfigured(ctx)) return
        WatchLink.send(
            Ido.setMoveReminder(
                Prefs.moveOn(ctx), Prefs.moveStart(ctx), Prefs.moveEnd(ctx), Prefs.moveDays(ctx), Prefs.moveInterval(ctx),
            ),
            "move reminder",
        )
    }

    /** (Re)plans the next drink reminder, or cancels it when switched off. */
    fun scheduleDrink(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            ctx, 1, Intent(ACTION_DRINK).setPackage(ctx.packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        am.cancel(pi)
        if (!Prefs.drinkOn(ctx)) return
        val next = nextDrinkTime(ctx, LocalDateTime.now())
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pi)
    }

    /** Next slot start + k × interval inside today's window, or the first slot tomorrow. */
    fun nextDrinkTime(ctx: Context, now: LocalDateTime): LocalDateTime {
        val start = Prefs.drinkStart(ctx)
        val end = Prefs.drinkEnd(ctx)
        val step = Prefs.drinkInterval(ctx).coerceAtLeast(15).toLong()
        var day: LocalDate = now.toLocalDate()
        repeat(2) {
            var t = day.atStartOfDay().plusMinutes(start.toLong() + step)
            val last = day.atStartOfDay().plusMinutes(end.toLong())
            while (!t.isAfter(last)) {
                if (t.isAfter(now)) return t
                t = t.plusMinutes(step)
            }
            day = day.plusDays(1)
        }
        return now.plusMinutes(step)
    }

    private fun fireDrink(ctx: Context) {
        val title = ctx.getString(R.string.drink_title)
        WatchLink.init(ctx)
        val ml = Water.today(ctx)
        val goal = Prefs.waterGoal(ctx)
        val now = LocalDateTime.now()
        val sofar = when (Water.nudge(ml, goal, Prefs.drinkStart(ctx), Prefs.drinkEnd(ctx), now.hour * 60 + now.minute)) {
            Water.Nudge.NONE -> { WatchLink.log("Drink reminder skipped: today's target is reached"); return }
            Water.Nudge.PLAIN -> null
            Water.Nudge.SO_FAR -> R.string.drink_text_sofar
            Water.Nudge.BEHIND -> R.string.drink_text_behind
        }
        val text = if (sofar == null) ctx.getString(R.string.drink_text) else ctx.getString(sofar, Water.litres(ml), Water.litres(goal))
        if (Prefs.isQuietNow(ctx)) return
        if (!WatchLink.forward(ctx.getString(R.string.app_name), title, text, Prefs.defaultIcon(ctx))) {
            PhoneNotify.show(ctx, PhoneNotify.CHANNEL_REMINDERS, 3, title, text, "metric/WATER")
        }
    }

    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_DRINK) return
            fireDrink(context)
            scheduleDrink(context)
        }
    }
}

/** Phone-side notifications for reminders and health alerts. */
object PhoneNotify {
    const val CHANNEL_REMINDERS = "reminders"
    const val CHANNEL_ALERTS = "health_alerts"
    const val CHANNEL_WALKS = "walks"
    const val CHANNEL_ADVICE = "advice"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDERS, ctx.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, ctx.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_WALKS, ctx.getString(R.string.channel_walks), NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ADVICE, ctx.getString(R.string.channel_advice), NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    /** [route] = the page a tap opens (as in App.kt), or null for just the app. */
    fun show(ctx: Context, channel: String, id: Int, title: String, text: String, route: String? = null) {
        createChannels(ctx)
        val open = PendingIntent.getActivity(
            ctx, if (route == null) 0 else id, Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, route),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_watch)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            ctx.getSystemService(NotificationManager::class.java)?.notify(id, n)
        } catch (e: SecurityException) {
            // Notification permission not granted; the watch message (if any) still went out.
        }
    }
}
