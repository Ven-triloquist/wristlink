package dev.wristlink

import android.content.Context

/** Small settings store. */
object Prefs {
    private const val FILE = "wristlink"

    /** Icon IDs the watch knows. Only WhatsApp is confirmed so far (from a capture). */
    private val KNOWN_ICONS = mapOf(
        "com.whatsapp" to 0x038D,
        "com.whatsapp.w4b" to 0x038D,
    )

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

    /** Icon used for apps without a known ID. Starts as WhatsApp's, the only ID confirmed so far. */
    fun defaultIcon(c: Context) = sp(c).getInt("defaultIcon", 0x038D)
    fun setDefaultIcon(c: Context, id: Int) = sp(c).edit().putInt("defaultIcon", id).apply()

    fun iconFor(c: Context, pkg: String) = KNOWN_ICONS[pkg] ?: defaultIcon(c)
}
