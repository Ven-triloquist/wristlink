package dev.wristlink

import android.content.Context
import java.time.LocalTime

/** Small settings store. */
object Prefs {
    private const val FILE = "wristlink"

    /** Icon IDs (IDO notify_type) confirmed so far. Users can set others per app in the app picker. */
    private val KNOWN_ICONS = mapOf(
        "com.whatsapp" to 0x038D,
        "com.whatsapp.w4b" to 0x038D,
        "com.facebook.orca" to 0x06B0,     // Messenger
        "com.facebook.katana" to 0x076A,   // Facebook
        "com.facebook.lite" to 0x076A,
        "com.linkedin.android" to 0x08DE,
        "com.snapchat.android" to 0x08EE,
    )

    /** Human names for icon IDs we've identified. */
    private val ICON_NAMES = mapOf(
        0x038D to "WhatsApp",
        0x06B0 to "Messenger",
        0x076A to "Facebook",
        0x08DE to "LinkedIn",
        0x08EE to "Snapchat",
    )

    fun iconName(id: Int): String? = ICON_NAMES[id]

    private val DEFAULT_APPS = setOf("com.whatsapp", "com.google.android.apps.messaging")

    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun forwarding(c: Context) = sp(c).getBoolean("forwarding", false)
    fun setForwarding(c: Context, on: Boolean) = sp(c).edit().putBoolean("forwarding", on).apply()

    fun apps(c: Context): Set<String> = sp(c).getStringSet("apps", DEFAULT_APPS)?.toSet() ?: DEFAULT_APPS
    fun setApp(c: Context, pkg: String, on: Boolean) {
        val s = apps(c).toMutableSet()
        if (on) s += pkg else s -= pkg
        sp(c).edit().putStringSet("apps", s).apply()
    }

    // ---- icons ----

    /** Icon used for apps without their own ID. Starts as WhatsApp's, the only ID confirmed at first. */
    fun defaultIcon(c: Context) = sp(c).getInt("defaultIcon", 0x038D)
    fun setDefaultIcon(c: Context, id: Int) = sp(c).edit().putInt("defaultIcon", id).apply()

    /** Icon chosen by the user for one app, or null. */
    fun appIcon(c: Context, pkg: String): Int? =
        sp(c).getInt("icon:$pkg", -1).takeIf { it >= 0 }

    fun setAppIcon(c: Context, pkg: String, id: Int?) =
        sp(c).edit().apply { if (id == null) remove("icon:$pkg") else putInt("icon:$pkg", id) }.apply()

    fun iconFor(c: Context, pkg: String) = appIcon(c, pkg) ?: KNOWN_ICONS[pkg] ?: defaultIcon(c)

    // ---- quiet hours ----

    fun quietOn(c: Context) = sp(c).getBoolean("quietOn", false)
    fun setQuietOn(c: Context, on: Boolean) = sp(c).edit().putBoolean("quietOn", on).apply()

    /** Minutes after midnight. Default 22:00–07:00. */
    fun quietStart(c: Context) = sp(c).getInt("quietStart", 22 * 60)
    fun quietEnd(c: Context) = sp(c).getInt("quietEnd", 7 * 60)
    fun setQuietHours(c: Context, start: Int, end: Int) =
        sp(c).edit().putInt("quietStart", start).putInt("quietEnd", end).apply()

    fun isQuietNow(c: Context, now: LocalTime = LocalTime.now()): Boolean {
        if (!quietOn(c)) return false
        val m = now.hour * 60 + now.minute
        val s = quietStart(c)
        val e = quietEnd(c)
        return if (s <= e) m in s until e else m >= s || m < e // window may run past midnight
    }

    // ---- health ----

    fun stepGoal(c: Context) = sp(c).getInt("stepGoal", 8000)
    fun setStepGoal(c: Context, steps: Int) = sp(c).edit().putInt("stepGoal", steps.coerceIn(1000, 50000)).apply()

    // ---- calls ----

    fun forwardCalls(c: Context) = sp(c).getBoolean("forwardCalls", false)
    fun setForwardCalls(c: Context, on: Boolean) = sp(c).edit().putBoolean("forwardCalls", on).apply()
}
