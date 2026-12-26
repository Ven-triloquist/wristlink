package dev.wristlink

import android.content.Context
import android.text.format.DateFormat

/**
 * Settings WristLink keeps on the watch: profile, goals, units, wrist, do not disturb, bedtime,
 * brightness, sports list and quick replies. Each group is only sent once you've set it in WristLink,
 * so the watch keeps its own values until then. Everything is sent again after each connect.
 */
object WatchSetup {
    // groups ("set" flags)
    const val PROFILE = "profile"
    const val GOALS = "goals"
    const val UNITS = "units"
    const val DND = "dnd"
    const val BEDTIME = "bedtime"
    const val BRIGHTNESS = "brightness"
    const val SPORTS = "sports"

    fun isSet(c: Context, group: String) = Prefs.wBool(c, "set_$group", false)
    fun markSet(c: Context, group: String) = Prefs.setWBool(c, "set_$group", true)

    // ---- values (with defaults) ----
    fun heightCm(c: Context) = Prefs.wInt(c, "height", 175)
    // Not set for the watch yet: start from what you filled in under Your details.
    fun weightKg10(c: Context) = Prefs.wInt(c, "weight10", Prefs.weight10(c).takeIf { it > 0 } ?: 750)
    fun female(c: Context) = Prefs.wBool(c, "female", Prefs.sex(c) == "f")
    fun birthYear(c: Context) = Prefs.wInt(c, "birthYear", Prefs.birthYear(c).takeIf { it > 0 } ?: 1990)
    fun birthMonth(c: Context) = Prefs.wInt(c, "birthMonth", 1)
    fun birthDay(c: Context) = Prefs.wInt(c, "birthDay", 1)

    fun sleepGoalMin(c: Context) = Prefs.wInt(c, "sleepGoal", 480)
    fun kcalGoal(c: Context) = Prefs.wInt(c, "kcalGoal", 300)
    fun distanceGoalM(c: Context) = Prefs.wInt(c, "distanceGoal", 5000)
    fun activeGoalMin(c: Context) = Prefs.wInt(c, "activeGoal", 30)

    fun metric(c: Context) = Prefs.wBool(c, "metric", true)
    fun h24(c: Context) = Prefs.wBool(c, "h24", DateFormat.is24HourFormat(c))
    fun wristLeft(c: Context) = Prefs.wBool(c, "wristLeft", true)

    fun dndOn(c: Context) = Prefs.wBool(c, "dndOn", false)
    fun dndStart(c: Context) = Prefs.wInt(c, "dndStart", 22 * 60)
    fun dndEnd(c: Context) = Prefs.wInt(c, "dndEnd", 7 * 60)

    fun bedOn(c: Context) = Prefs.wBool(c, "bedOn", true)
    fun bedStart(c: Context) = Prefs.wInt(c, "bedStart", 22 * 60 + 30)
    fun bedEnd(c: Context) = Prefs.wInt(c, "bedEnd", 7 * 60)

    fun brightLevel(c: Context) = Prefs.wInt(c, "brightLevel", 60)
    fun nightDim(c: Context) = Prefs.wBool(c, "nightDim", false)
    fun nightStart(c: Context) = Prefs.wInt(c, "nightStart", 22 * 60)
    fun nightEnd(c: Context) = Prefs.wInt(c, "nightEnd", 7 * 60)
    fun nightLevel(c: Context) = Prefs.wInt(c, "nightLevel", 20)

    /** The sports the A200-family watch shows by default (official app's list), in order. */
    val DEFAULT_SPORTS = listOf(48, 49, 52, 53, 4, 50, 75, 18, 51, 9, 54, 55, 57, 56)
    /** Sports that can be added; the watch shows at most [MAX_SPORTS]. */
    val CHOOSABLE_SPORTS = listOf(48, 49, 52, 53, 4, 50, 51, 18, 9, 54, 55, 57, 56, 58, 6, 19, 21, 22, 24, 29, 32, 75, 101, 102, 104)
    const val MAX_SPORTS = 14

    fun sports(c: Context): List<Int> = Prefs.wString(c, "sports", "").split(',').mapNotNull { it.toIntOrNull() }
        .ifEmpty { DEFAULT_SPORTS }
    fun setSports(c: Context, list: List<Int>) {
        Prefs.setWString(c, "sports", list.take(MAX_SPORTS).joinToString(","))
        markSet(c, SPORTS)
    }

    /** Language code for 03 11: the Watch language choice, or the app's language when "automatic". */
    fun language(c: Context): Int {
        val code = Prefs.watchLanguage(c)
        return if (code != 0) code else if (dev.wristlink.exercise.Library.lang(c) == "nl") 12 else 2
    }

    fun unitsPacket(c: Context, language: Int = language(c)) = Ido.setUnits(language, metric(c), h24(c))

    // ---- sending ----

    private fun send(data: ByteArray, label: String) = WatchLink.sendSetting(data, label)

    fun pushProfile(c: Context) = send(Ido.setProfile(heightCm(c), weightKg10(c), female(c), birthYear(c), birthMonth(c), birthDay(c)), "profile")
    fun pushStepGoal(c: Context) = send(Ido.setStepGoal(Prefs.stepGoal(c)), "step goal")
    fun pushGoals(c: Context): Boolean {
        val a = send(Ido.setSleepGoal(sleepGoalMin(c)), "sleep goal")
        send(Ido.setCalorieDistanceGoal(kcalGoal(c), distanceGoalM(c), activeGoalMin(c)), "calorie and distance goal")
        return a
    }
    fun pushUnits(c: Context): Boolean {
        val a = send(unitsPacket(c), "units and language")
        send(Ido.setWrist(wristLeft(c)), "wrist")
        return a
    }
    fun pushDnd(c: Context) = send(Ido.setDnd(dndOn(c), dndStart(c), dndEnd(c)), "do not disturb")
    fun pushBedtime(c: Context) = send(Ido.setBedtime(bedOn(c), bedStart(c), bedEnd(c)), "bedtime")
    fun pushBrightness(c: Context) =
        send(Ido.setBrightness(brightLevel(c), nightDim(c), nightStart(c), nightEnd(c), nightLevel(c)), "brightness")
    fun pushSports(c: Context): Boolean {
        if (WatchLink.state != WatchLink.State.CONNECTED) return false
        WatchLink.sendV3(IdoV3.CMD_SPORT_ORDER, IdoV3.sportOrder(sports(c)), "sports on the watch")
        return true
    }

    /** After connecting: everything you've set in WristLink. */
    fun pushAll(c: Context) {
        pushStepGoal(c)
        if (isSet(c, PROFILE)) pushProfile(c)
        if (isSet(c, GOALS)) pushGoals(c)
        if (isSet(c, UNITS)) pushUnits(c)
        if (isSet(c, DND)) pushDnd(c)
        if (isSet(c, BEDTIME)) pushBedtime(c)
        if (isSet(c, BRIGHTNESS)) pushBrightness(c)
        if (isSet(c, SPORTS)) pushSports(c)
        WatchLink.pushQuickReplies()
        EventReminders.read()
        Weather.pushIfOn(c)
    }

    // ---- sport names ----

    private val SPORT_NAMES = mapOf(
        4 to ("Hiking" to "Wandeltocht"), 6 to ("Climbing" to "Klimmen"), 9 to ("Fitness" to "Fitness"),
        18 to ("Yoga" to "Yoga"), 19 to ("Jump rope" to "Touwtjespringen"), 21 to ("Basketball" to "Basketbal"),
        22 to ("Football" to "Voetbal"), 24 to ("Tennis" to "Tennis"), 29 to ("Dance" to "Dansen"),
        32 to ("Pilates" to "Pilates"), 48 to ("Outdoor run" to "Hardlopen buiten"), 49 to ("Indoor run" to "Hardlopen binnen"),
        50 to ("Outdoor cycling" to "Fietsen buiten"), 51 to ("Indoor cycling" to "Fietsen binnen"),
        52 to ("Outdoor walk" to "Wandelen buiten"), 53 to ("Indoor walk" to "Wandelen binnen"),
        54 to ("Pool swim" to "Zwemmen in bad"), 55 to ("Open water swim" to "Zwemmen buiten"),
        56 to ("Elliptical" to "Crosstrainer"), 57 to ("Rowing machine" to "Roeimachine"), 58 to ("HIIT" to "HIIT"),
        75 to ("Cricket" to "Cricket"), 101 to ("Strength" to "Krachttraining"), 102 to ("Core training" to "Core-training"),
        104 to ("Stretching" to "Stretchen"), 1 to ("Walk" to "Wandelen"), 2 to ("Run" to "Hardlopen"), 3 to ("Cycling" to "Fietsen"),
    )

    fun sportName(c: Context, type: Int): String {
        val n = SPORT_NAMES[type] ?: return c.getString(R.string.sport_n, type)
        return if (dev.wristlink.exercise.Library.lang(c) == "nl") n.second else n.first
    }
}
