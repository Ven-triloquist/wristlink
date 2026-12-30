package dev.wristlink

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableIntStateOf
import java.time.LocalTime

/** Small settings store. */
object Prefs {
    private const val FILE = "wristlink"

    /** The speech bubble (Google Messages): what any app without its own picture on the watch gets. */
    const val ICON_MESSAGE = 0x1CCE

    /**
     * The pictures the watch has. An ID is the app's package name, summed: position (from 0) × letter
     * value (a = 0 … z = 25, A = 26 …, dot = 52). Checked against all 41 IDs the AR-01 lists, which are the
     * presets in IDO's own SDK (NoticeAppUtility.kt); 0x01E5 is its fixed number for missed calls.
     * IDs the watch lists without a picture are left out.
     */
    private val KNOWN_ICONS = mapOf(
        "com.google.android.apps.messaging" to ICON_MESSAGE,
        "com.google.android.calendar" to 0x0F92,
        "com.google.android.gm" to 0x0C62,
        "com.google.android.dialer" to 0x01E5, // calls themselves go to the call screen; what's left is missed calls
        "com.google.android.youtube" to 0x136E,
        "com.whatsapp" to 0x038D,
        "com.whatsapp.w4b" to 0x038D,
        "com.facebook.orca" to 0x06B0,
        "com.facebook.katana" to 0x076A,
        "com.facebook.lite" to 0x076A,
        "com.instagram.android" to 0x0A0C,
        "com.twitter.android" to 0x0943,
        "com.linkedin.android" to 0x08DE,
        "com.snapchat.android" to 0x08EE,
        "com.viber.voip" to 0x064B,
        "com.pinterest" to 0x0484,
        "org.telegram.messenger" to 0x0B8B,
        "com.discord" to 0x0297,
        "com.zhiliaoapp.musically" to 0x0EBE,
        "com.ss.android.ugc.trill" to 0x0EBE,
        "com.netflix.mediaclient" to 0x0B4A,
        "com.amazon.mShop.android.shopping" to 0x206C,
        "us.zoom.videomeetings" to 0x0A65,
        "com.disney.disneyplus" to 0x0D43,
    )

    private val ICON_NAMES = mapOf(
        ICON_MESSAGE to "Messages", 0x0F92 to "Calendar", 0x0C62 to "Gmail", 0x01E5 to "Missed call", 0x136E to "YouTube",
        0x038D to "WhatsApp", 0x06B0 to "Messenger", 0x076A to "Facebook", 0x0A0C to "Instagram", 0x0943 to "Twitter / X",
        0x08DE to "LinkedIn", 0x08EE to "Snapchat", 0x064B to "Viber", 0x0484 to "Pinterest", 0x0B8B to "Telegram",
        0x0297 to "Discord", 0x0EBE to "TikTok", 0x0B4A to "Netflix", 0x206C to "Amazon", 0x0A65 to "Zoom",
        0x0D43 to "Disney+", 0x04DC to "VeryFit",
    )

    fun iconName(id: Int): String? = ICON_NAMES[id]

    private val DEFAULT_APPS = setOf("com.whatsapp", "com.google.android.apps.messaging")

    /**
     * Bumped whenever a setting changes. Every read goes through [sp], which reads this value,
     * so Compose redraws anything showing a setting as soon as it changes.
     */
    private val version = mutableIntStateOf(0)
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> version.intValue++ }
    @Volatile private var listening = false

    private fun sp(c: Context): SharedPreferences {
        val p = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (!listening) synchronized(this) {
            if (!listening) { p.registerOnSharedPreferenceChangeListener(listener); listening = true }
        }
        version.intValue
        return p
    }

    fun forwarding(c: Context) = sp(c).getBoolean("forwarding", false)
    fun setForwarding(c: Context, on: Boolean) = sp(c).edit().putBoolean("forwarding", on).apply()

    fun apps(c: Context): Set<String> = sp(c).getStringSet("apps", DEFAULT_APPS)?.toSet() ?: DEFAULT_APPS
    fun setApp(c: Context, pkg: String, on: Boolean) {
        val s = apps(c).toMutableSet()
        if (on) s += pkg else s -= pkg
        sp(c).edit().putStringSet("apps", s).apply()
    }

    // ---- icons ----

    /** Icon for apps without their own. Before 0.23.0 this was WhatsApp's; that old value counts as "not chosen". */
    fun defaultIcon(c: Context): Int = sp(c).run {
        getInt("otherIcon", getInt("defaultIcon", 0x038D).takeIf { it != 0x038D } ?: ICON_MESSAGE)
    }
    fun setDefaultIcon(c: Context, id: Int) = sp(c).edit().putInt("otherIcon", id).apply()

    /** Icon chosen by the user for one app, or null. */
    fun appIcon(c: Context, pkg: String): Int? =
        sp(c).getInt("icon:$pkg", -1).takeIf { it >= 0 }

    fun setAppIcon(c: Context, pkg: String, id: Int?) =
        sp(c).edit().apply { if (id == null) remove("icon:$pkg") else putInt("icon:$pkg", id) }.apply()

    fun iconFor(c: Context, pkg: String) = appIcon(c, pkg) ?: KNOWN_ICONS[pkg] ?: defaultIcon(c)

    // ---- health monitoring on the watch ----
    // The watch has no read command we know of, so we keep the whole packet; defaults = the user's watch
    // as captured on 2026-11-30 (official app's values).

    private fun bytesPref(c: Context, key: String, def: String): ByteArray =
        parseHex(sp(c).getString(key, null) ?: def) ?: parseHex(def)!!
    private fun setBytes(c: Context, key: String, b: ByteArray) = sp(c).edit().putString(key, b.hex()).apply()

    fun watchHr(c: Context) = bytesPref(c, "watchHr", "aa 01 aa aa 78 32 00 00 17 3b 08 07 00 00")
    fun setWatchHr(c: Context, b: ByteArray) = setBytes(c, "watchHr", b)
    fun watchStress(c: Context) = bytesPref(c, "watchStress", "aa 09 00 12 00 aa 3f 3c 00 50 00 01 00 1e")
    fun setWatchStress(c: Context, b: ByteArray) = setBytes(c, "watchStress", b)
    fun watchSpo2(c: Context) = bytesPref(c, "watchSpo2", "aa 00 00 17 3b aa 55 01 1e")
    fun setWatchSpo2(c: Context, b: ByteArray) = setBytes(c, "watchSpo2", b)

    /** Watch language as an IDO code; 0 = follow the app's language. */
    fun watchLanguage(c: Context) = sp(c).getInt("watchLanguage", 0)
    fun setWatchLanguage(c: Context, code: Int) = sp(c).edit().putInt("watchLanguage", code).apply()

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

    /** Automatic health sync interval in minutes while connected; 0 = manual only. */
    fun syncInterval(c: Context) = sp(c).getInt("syncInterval", 30)
    fun setSyncInterval(c: Context, minutes: Int) = sp(c).edit().putInt("syncInterval", minutes).apply()
    val SYNC_CHOICES = listOf(15, 30, 60, 120, 180, 0)

    // ---- the watch's own button shortcut (03 13), as last confirmed by the watch; -1 = not set yet ----
    val SHORTCUT_CHOICES = listOf(0, 2, 1, 3) // off, workouts, camera, do not disturb
    fun watchShortcut(c: Context) = sp(c).getInt("watchShortcut", -1)
    fun setWatchShortcut(c: Context, v: Int) = sp(c).edit().putInt("watchShortcut", v).apply()

    /** When WristLink last saw another app (VeryFit) using the watch, wall clock ms; 0 = never. */
    fun veryFitSeenAt(c: Context) = sp(c).getLong("veryFitSeenAt", 0L)
    fun setVeryFitSeenAt(c: Context, t: Long) = sp(c).edit().putLong("veryFitSeenAt", t).apply()

    // ---- move reminder (the watch's own sedentary reminder) ----

    fun moveOn(c: Context) = sp(c).getBoolean("moveOn", false)
    fun moveStart(c: Context) = sp(c).getInt("moveStart", 9 * 60)
    fun moveEnd(c: Context) = sp(c).getInt("moveEnd", 18 * 60)
    fun moveInterval(c: Context) = sp(c).getInt("moveInterval", 60)
    /** Bit 0 = Monday … bit 6 = Sunday. Default Monday–Friday. */
    fun moveDays(c: Context) = sp(c).getInt("moveDays", 0b0011111)
    /** True once the user set it in WristLink; until then the watch keeps its own setting. */
    fun moveConfigured(c: Context) = sp(c).getBoolean("moveConfigured", false)
    fun setMove(c: Context, on: Boolean, start: Int, end: Int, interval: Int, days: Int) = sp(c).edit()
        .putBoolean("moveOn", on).putInt("moveStart", start).putInt("moveEnd", end)
        .putInt("moveInterval", interval).putInt("moveDays", days).putBoolean("moveConfigured", true).apply()
    val MOVE_INTERVALS = listOf(30, 45, 60, 90, 120)

    // ---- drink reminder (WristLink sends it to the watch) ----

    fun drinkOn(c: Context) = sp(c).getBoolean("drinkOn", false)
    fun drinkStart(c: Context) = sp(c).getInt("drinkStart", 8 * 60)
    fun drinkEnd(c: Context) = sp(c).getInt("drinkEnd", 22 * 60)
    fun drinkInterval(c: Context) = sp(c).getInt("drinkInterval", 90)
    fun setDrink(c: Context, on: Boolean, start: Int, end: Int, interval: Int) = sp(c).edit()
        .putBoolean("drinkOn", on).putInt("drinkStart", start).putInt("drinkEnd", end).putInt("drinkInterval", interval).apply()
    val DRINK_INTERVALS = listOf(30, 60, 90, 120, 180)

    // ---- water you drink (ml) ----

    fun waterSize(c: Context) = sp(c).getInt("waterSize", 500)
    fun setWaterSize(c: Context, ml: Int) = sp(c).edit().putInt("waterSize", ml).apply()
    val WATER_SIZES = listOf(200, 250, 330, 500, 750, 1000)
    fun waterGoal(c: Context) = sp(c).getInt("waterGoal", 1500)
    fun setWaterGoal(c: Context, ml: Int) = sp(c).edit().putInt("waterGoal", ml).apply()

    /** App version and language the widget picker's pictures were made for. */
    fun widgetPreviews(c: Context) = sp(c).getString("widgetPreviews", "").orEmpty()
    fun setWidgetPreviews(c: Context, v: String) = sp(c).edit().putString("widgetPreviews", v).apply()

    // ---- health alerts ----

    fun alertOn(c: Context, key: String, default: Boolean) = sp(c).getBoolean("alert_$key", default)
    fun alertLimit(c: Context, key: String, default: Int) = sp(c).getInt("limit_$key", default)
    fun setAlert(c: Context, key: String, on: Boolean, limit: Int) =
        sp(c).edit().putBoolean("alert_$key", on).putInt("limit_$key", limit).apply()

    // ---- calls ----

    fun forwardCalls(c: Context) = sp(c).getBoolean("forwardCalls", false)
    fun setForwardCalls(c: Context, on: Boolean) = sp(c).edit().putBoolean("forwardCalls", on).apply()

    // ---- your details (only for WristLink's own calculations; never sent anywhere) ----

    /** Birth year, 0 = not set. Gives the highest heart rate for the zones. */
    fun birthYear(c: Context) = sp(c).getInt("birthYear", 0)
    fun setBirthYear(c: Context, y: Int) = sp(c).edit().putInt("birthYear", y).apply()
    /** Weight in tenths of a kg, 0 = not set. Needed for calories. */
    fun weight10(c: Context) = sp(c).getInt("weight10", 0)
    fun setWeight10(c: Context, w: Int) = sp(c).edit().putInt("weight10", w).apply()
    /** "m", "f" or "" (not set). Only used for calories when there is no GPS speed. */
    fun sex(c: Context) = sp(c).getString("sex", "").orEmpty()
    fun setSex(c: Context, s: String) = sp(c).edit().putString("sex", s).apply()

    // ---- walks ----

    /** Street map under a walk's route (fetches OpenStreetMap tiles); off until you turn it on. */
    fun mapOn(c: Context) = sp(c).getBoolean("mapOn", false)
    fun setMapOn(c: Context, on: Boolean) = sp(c).edit().putBoolean("mapOn", on).apply()

    // ---- guided exercise cues ----

    fun cueVoice(c: Context) = sp(c).getBoolean("cueVoice", true)
    fun setCueVoice(c: Context, on: Boolean) = sp(c).edit().putBoolean("cueVoice", on).apply()
    fun cueSound(c: Context) = sp(c).getBoolean("cueSound", true)
    fun setCueSound(c: Context, on: Boolean) = sp(c).edit().putBoolean("cueSound", on).apply()
    fun cueWatch(c: Context) = sp(c).getBoolean("cueWatch", false)
    fun setCueWatch(c: Context, on: Boolean) = sp(c).edit().putBoolean("cueWatch", on).apply()

    /** Weekly exercise goal in minutes (WHO: 150 minutes of moderate activity). */
    fun exerciseGoal(c: Context) = sp(c).getInt("exerciseGoal", 150)
    fun setExerciseGoal(c: Context, minutes: Int) = sp(c).edit().putInt("exerciseGoal", minutes).apply()

    // ---- advice messages (times in minutes after midnight) ----

    fun morningOn(c: Context) = sp(c).getBoolean("morningOn", true)
    fun morningAt(c: Context) = sp(c).getInt("morningAt", 8 * 60)
    fun setMorning(c: Context, on: Boolean, at: Int) = sp(c).edit().putBoolean("morningOn", on).putInt("morningAt", at).apply()
    /** The day (epoch day) today's advice was sent, or known to be impossible. */
    fun morningDone(c: Context) = sp(c).getLong("morningDone", 0)
    fun setMorningDone(c: Context, day: Long) = sp(c).edit().putLong("morningDone", day).apply()
    /** Sunday (epoch day) of the last review sent; without one nothing counts as missed. */
    fun weekDone(c: Context) = sp(c).getLong("weekDone", Long.MAX_VALUE)
    fun setWeekDone(c: Context, day: Long) = sp(c).edit().putLong("weekDone", day).apply()

    /** The outdoor workout running on the watch, so a restart of the app can go on with its route. */
    class OpenWorkout(val begun: String, val route: Long, val sentM: Int)
    fun openWorkout(c: Context): OpenWorkout? = sp(c).run {
        val begun = getString("openBegun", null) ?: return@run null
        val age = System.currentTimeMillis() - getLong("openAt", 0)
        if (age in 0..2 * 3_600_000L) OpenWorkout(begun, getLong("openRoute", 0), getInt("openSent", 0)) else null
    }
    fun setOpenWorkout(c: Context, w: OpenWorkout?) = sp(c).edit().apply {
        if (w == null) remove("openBegun")
        else putString("openBegun", w.begun).putLong("openRoute", w.route).putInt("openSent", w.sentM).putLong("openAt", System.currentTimeMillis())
    }.apply()
    fun weekOn(c: Context) = sp(c).getBoolean("weekOn", true)
    fun weekAt(c: Context) = sp(c).getInt("weekAt", 19 * 60)
    fun setWeek(c: Context, on: Boolean, at: Int) = sp(c).edit().putBoolean("weekOn", on).putInt("weekAt", at).apply()

    // ---- automatic backup ----

    /** The folder you chose for the weekly backup; null = off. */
    fun backupFolder(c: Context): String? = sp(c).getString("backupFolder", null)
    /** A new folder starts a new list, so files in the old one are never touched again. */
    fun setBackupFolder(c: Context, uri: String?) = sp(c).edit().putString("backupFolder", uri).remove("backupFiles").remove("backupAt").remove("backupFailed").apply()
    fun backupAt(c: Context) = sp(c).getLong("backupAt", 0)
    /** The files automatic backup made in that folder, oldest first; only these are ever cleaned up. */
    fun backupFiles(c: Context) = sp(c).getString("backupFiles", "").orEmpty().split('\n').filter { it.isNotEmpty() }
    fun backupFailed(c: Context) = sp(c).getBoolean("backupFailed", false)
    fun setBackupFailed(c: Context) = sp(c).edit().putBoolean("backupFailed", true).apply()
    fun setBackupDone(c: Context, files: List<String>) = sp(c).edit().putString("backupFiles", files.joinToString("\n"))
        .putLong("backupAt", System.currentTimeMillis()).remove("backupFailed").apply()

    /** Android notification for a new version; off = only the pop-up and banner inside the app. */
    fun updateNotify(c: Context) = sp(c).getBoolean("updateNotify", true)
    fun setUpdateNotify(c: Context, on: Boolean) = sp(c).edit().putBoolean("updateNotify", on).apply()

    /** Update version a notification (or the in-app pop-up) was already shown for; one prompt per version. */
    fun updateNotified(c: Context): String = sp(c).getString("updateNotified", "") ?: ""
    fun setUpdateNotified(c: Context, v: String) = sp(c).edit().putString("updateNotified", v).apply()
    /** Update version the user answered Later to: no pop-up or notification until a newer one. */
    fun updateDismissed(c: Context): String = sp(c).getString("updateDismissed", "") ?: ""
    fun setUpdateDismissed(c: Context, v: String) = sp(c).edit().putString("updateDismissed", v).apply()

    /** Bluetooth address of the paired watch, remembered after it was first found by name. */
    fun watchAddress(c: Context): String = sp(c).getString("watchAddress", "") ?: ""
    fun setWatchAddress(c: Context, v: String) = sp(c).edit().putString("watchAddress", v).apply()

    /** Today tab cards in order, e.g. "activity:w,heart:h,-sleep:h" (w = full width, - = hidden); "" = default. */
    fun todayLayout(c: Context): String = sp(c).getString("todayLayout", "") ?: ""
    fun setTodayLayout(c: Context, v: String) = sp(c).edit().putString("todayLayout", v).apply()
    // ---- watch setup: profile, goals, units, schedules, sports, weather, quick replies ----

    fun wInt(c: Context, key: String, default: Int) = sp(c).getInt("w_$key", default)
    fun setWInt(c: Context, key: String, v: Int) = sp(c).edit().putInt("w_$key", v).apply()
    fun wBool(c: Context, key: String, default: Boolean) = sp(c).getBoolean("w_$key", default)
    fun setWBool(c: Context, key: String, v: Boolean) = sp(c).edit().putBoolean("w_$key", v).apply()
    fun wString(c: Context, key: String, default: String) = sp(c).getString("w_$key", default) ?: default
    fun setWString(c: Context, key: String, v: String) = sp(c).edit().putString("w_$key", v).apply()
}
