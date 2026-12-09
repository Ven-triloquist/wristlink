package dev.wristlink.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.wristlink.EventReminders
import dev.wristlink.Prefs
import dev.wristlink.QuickReplies
import dev.wristlink.R
import dev.wristlink.Setup
import dev.wristlink.WatchLink
import dev.wristlink.WatchSetup
import dev.wristlink.Weather
import java.time.LocalDateTime

private fun hm(m: Int) = Setup.hm(m)

private fun pickTime(ctx: Context, minutes: Int, onPick: (Int) -> Unit) =
    TimePickerDialog(ctx, { _, h, m -> onPick(h * 60 + m) }, minutes / 60, minutes % 60, true).show()

@Composable
private fun ValueLine(title: String, value: String, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(title) },
        trailingContent = { Text(value, color = MaterialTheme.colorScheme.primary) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))

@Composable
private fun NumberDialog(title: String, value: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        },
        confirmButton = { TextButton(onClick = { onSave(text); onClose() }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Profile, goals, units, do not disturb, bedtime, brightness, sports, quick replies and weather. */
@Composable
fun WatchSetupScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val connected = WatchLink.state == WatchLink.State.CONNECTED
    var edit by remember { mutableStateOf<String?>(null) }
    var sportsDialog by remember { mutableStateOf(false) }
    var repliesDialog by remember { mutableStateOf(false) }
    // The values live in SharedPreferences, which Compose doesn't watch: redraw after every change.
    var version by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    fun saved(group: String, push: () -> Boolean) {
        version++
        WatchSetup.markSet(ctx, group)
        if (!push()) WatchLink.log("Saved in WristLink, sent to the watch when it connects")
    }

    SubScreen(stringResource(R.string.watch_setup), onBack) { pad -> key(version) {
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            state = listState,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!connected) item { Note(stringResource(R.string.setup_offline)) }

            // ---- profile ----
            item {
                SetupSection(stringResource(R.string.setup_profile)) {
                    Note(stringResource(R.string.setup_profile_note))
                    val metric = WatchSetup.metric(ctx)
                    val h = WatchSetup.heightCm(ctx)
                    val w = WatchSetup.weightKg10(ctx)
                    ValueLine(stringResource(R.string.setup_height),
                        if (metric) "$h cm" else "%d′%d″".format((h / 2.54).toInt() / 12, (h / 2.54).toInt() % 12)) { edit = "height" }
                    ValueLine(stringResource(R.string.setup_weight),
                        if (metric) "%.1f kg".format(w / 10.0) else "%.0f lb".format(w / 10.0 * 2.2046)) { edit = "weight" }
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!WatchSetup.female(ctx), { Prefs.setWBool(ctx, "female", false); saved(WatchSetup.PROFILE) { WatchSetup.pushProfile(ctx) } },
                            { Text(stringResource(R.string.setup_male)) })
                        FilterChip(WatchSetup.female(ctx), { Prefs.setWBool(ctx, "female", true); saved(WatchSetup.PROFILE) { WatchSetup.pushProfile(ctx) } },
                            { Text(stringResource(R.string.setup_female)) })
                    }
                    ValueLine(stringResource(R.string.setup_birthday),
                        "%04d-%02d-%02d".format(WatchSetup.birthYear(ctx), WatchSetup.birthMonth(ctx), WatchSetup.birthDay(ctx))) {
                        DatePickerDialog(ctx, { _, y, m, d ->
                            Prefs.setWInt(ctx, "birthYear", y); Prefs.setWInt(ctx, "birthMonth", m + 1); Prefs.setWInt(ctx, "birthDay", d)
                            saved(WatchSetup.PROFILE) { WatchSetup.pushProfile(ctx) }
                        }, WatchSetup.birthYear(ctx), WatchSetup.birthMonth(ctx) - 1, WatchSetup.birthDay(ctx)).show()
                    }
                }
            }

            // ---- goals ----
            item {
                SetupSection(stringResource(R.string.setup_goals)) {
                    Note(stringResource(R.string.setup_goals_note, "%,d".format(Prefs.stepGoal(ctx))))
                    val sleep = WatchSetup.sleepGoalMin(ctx)
                    ValueLine(stringResource(R.string.setup_sleep_goal), "%d:%02d".format(sleep / 60, sleep % 60)) {
                        pickTime(ctx, sleep) { Prefs.setWInt(ctx, "sleepGoal", it.coerceIn(240, 720)); saved(WatchSetup.GOALS) { WatchSetup.pushGoals(ctx) } }
                    }
                    ValueLine(stringResource(R.string.setup_kcal_goal), "${WatchSetup.kcalGoal(ctx)} kcal") { edit = "kcal" }
                    ValueLine(stringResource(R.string.setup_distance_goal), "%.1f km".format(WatchSetup.distanceGoalM(ctx) / 1000.0)) { edit = "distance" }
                    ValueLine(stringResource(R.string.setup_active_goal), stringResource(R.string.minutes_n, WatchSetup.activeGoalMin(ctx))) { edit = "active" }
                }
            }

            // ---- units & wrist ----
            item {
                SetupSection(stringResource(R.string.setup_units)) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(WatchSetup.metric(ctx), { Prefs.setWBool(ctx, "metric", true); saved(WatchSetup.UNITS) { WatchSetup.pushUnits(ctx) } },
                            { Text("km · kg · °C") })
                        FilterChip(!WatchSetup.metric(ctx), { Prefs.setWBool(ctx, "metric", false); saved(WatchSetup.UNITS) { WatchSetup.pushUnits(ctx) } },
                            { Text("mi · lb · °F") })
                    }
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(WatchSetup.h24(ctx), { Prefs.setWBool(ctx, "h24", true); saved(WatchSetup.UNITS) { WatchSetup.pushUnits(ctx) } },
                            { Text("24 h") })
                        FilterChip(!WatchSetup.h24(ctx), { Prefs.setWBool(ctx, "h24", false); saved(WatchSetup.UNITS) { WatchSetup.pushUnits(ctx) } },
                            { Text("12 h") })
                    }
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(WatchSetup.wristLeft(ctx), { Prefs.setWBool(ctx, "wristLeft", true); saved(WatchSetup.UNITS) { WatchSetup.pushUnits(ctx) } },
                            { Text(stringResource(R.string.setup_wrist_left)) })
                        FilterChip(!WatchSetup.wristLeft(ctx), { Prefs.setWBool(ctx, "wristLeft", false); saved(WatchSetup.UNITS) { WatchSetup.pushUnits(ctx) } },
                            { Text(stringResource(R.string.setup_wrist_right)) })
                    }
                }
            }

            // ---- do not disturb ----
            item {
                SetupSection(stringResource(R.string.setup_dnd)) {
                    SwitchLine(stringResource(R.string.setup_dnd_switch), stringResource(R.string.setup_dnd_detail), WatchSetup.dndOn(ctx)) {
                        Prefs.setWBool(ctx, "dndOn", it); saved(WatchSetup.DND) { WatchSetup.pushDnd(ctx) }
                    }
                    ValueLine(stringResource(R.string.setup_from), hm(WatchSetup.dndStart(ctx))) {
                        pickTime(ctx, WatchSetup.dndStart(ctx)) { Prefs.setWInt(ctx, "dndStart", it); saved(WatchSetup.DND) { WatchSetup.pushDnd(ctx) } }
                    }
                    ValueLine(stringResource(R.string.setup_until), hm(WatchSetup.dndEnd(ctx))) {
                        pickTime(ctx, WatchSetup.dndEnd(ctx)) { Prefs.setWInt(ctx, "dndEnd", it); saved(WatchSetup.DND) { WatchSetup.pushDnd(ctx) } }
                    }
                }
            }

            // ---- bedtime ----
            item {
                SetupSection(stringResource(R.string.setup_bedtime)) {
                    SwitchLine(stringResource(R.string.setup_bedtime_switch), stringResource(R.string.setup_bedtime_detail), WatchSetup.bedOn(ctx)) {
                        Prefs.setWBool(ctx, "bedOn", it); saved(WatchSetup.BEDTIME) { WatchSetup.pushBedtime(ctx) }
                    }
                    ValueLine(stringResource(R.string.setup_bed), hm(WatchSetup.bedStart(ctx))) {
                        pickTime(ctx, WatchSetup.bedStart(ctx)) { Prefs.setWInt(ctx, "bedStart", it); saved(WatchSetup.BEDTIME) { WatchSetup.pushBedtime(ctx) } }
                    }
                    ValueLine(stringResource(R.string.setup_wake), hm(WatchSetup.bedEnd(ctx))) {
                        pickTime(ctx, WatchSetup.bedEnd(ctx)) { Prefs.setWInt(ctx, "bedEnd", it); saved(WatchSetup.BEDTIME) { WatchSetup.pushBedtime(ctx) } }
                    }
                }
            }

            // ---- brightness ----
            item {
                SetupSection(stringResource(R.string.setup_brightness)) {
                    SliderLine(stringResource(R.string.setup_brightness_level), WatchSetup.brightLevel(ctx), 10..100, 10, true) {
                        Prefs.setWInt(ctx, "brightLevel", it); saved(WatchSetup.BRIGHTNESS) { WatchSetup.pushBrightness(ctx) }
                    }
                    SwitchLine(stringResource(R.string.setup_night_dim), stringResource(R.string.setup_night_dim_detail), WatchSetup.nightDim(ctx)) {
                        Prefs.setWBool(ctx, "nightDim", it); saved(WatchSetup.BRIGHTNESS) { WatchSetup.pushBrightness(ctx) }
                    }
                    if (WatchSetup.nightDim(ctx)) {
                        ValueLine(stringResource(R.string.setup_from), hm(WatchSetup.nightStart(ctx))) {
                            pickTime(ctx, WatchSetup.nightStart(ctx)) { Prefs.setWInt(ctx, "nightStart", it); saved(WatchSetup.BRIGHTNESS) { WatchSetup.pushBrightness(ctx) } }
                        }
                        ValueLine(stringResource(R.string.setup_until), hm(WatchSetup.nightEnd(ctx))) {
                            pickTime(ctx, WatchSetup.nightEnd(ctx)) { Prefs.setWInt(ctx, "nightEnd", it); saved(WatchSetup.BRIGHTNESS) { WatchSetup.pushBrightness(ctx) } }
                        }
                        SliderLine(stringResource(R.string.setup_night_level), WatchSetup.nightLevel(ctx), 0..60, 10, true) {
                            Prefs.setWInt(ctx, "nightLevel", it); saved(WatchSetup.BRIGHTNESS) { WatchSetup.pushBrightness(ctx) }
                        }
                    }
                }
            }

            // ---- sports, quick replies, weather ----
            item {
                SetupSection(stringResource(R.string.setup_more)) {
                    val sports = WatchSetup.sports(ctx)
                    ValueLine(stringResource(R.string.setup_sports), stringResource(R.string.setup_sports_n, sports.size)) { sportsDialog = true }
                    SwitchLine(stringResource(R.string.setup_quick_replies), stringResource(R.string.setup_quick_replies_detail), QuickReplies.enabled(ctx)) {
                        Prefs.setWBool(ctx, "quickRepliesOn", it); WatchLink.pushQuickReplies(); version++
                    }
                    if (QuickReplies.enabled(ctx)) ValueLine(stringResource(R.string.setup_quick_replies_edit),
                        stringResource(R.string.setup_sports_n, QuickReplies.list(ctx).size)) { repliesDialog = true }
                    SwitchLine(stringResource(R.string.setup_weather), stringResource(R.string.setup_weather_detail), Weather.on(ctx)) {
                        Weather.setOn(ctx, it); version++
                    }
                }
            }
        }
    } }

    when (edit) {
        "height" -> NumberDialog(stringResource(R.string.setup_height) + " (cm)", WatchSetup.heightCm(ctx).toString(), { edit = null }) { v ->
            v.toIntOrNull()?.takeIf { it in 100..230 }?.let { Prefs.setWInt(ctx, "height", it); saved(WatchSetup.PROFILE) { WatchSetup.pushProfile(ctx) } }
        }
        "weight" -> NumberDialog(stringResource(R.string.setup_weight) + " (kg)", "%.1f".format(java.util.Locale.ROOT, WatchSetup.weightKg10(ctx) / 10.0), { edit = null }) { v ->
            v.replace(',', '.').toDoubleOrNull()?.takeIf { it in 30.0..250.0 }?.let {
                Prefs.setWInt(ctx, "weight10", (it * 10).toInt()); saved(WatchSetup.PROFILE) { WatchSetup.pushProfile(ctx) }
            }
        }
        "kcal" -> NumberDialog(stringResource(R.string.setup_kcal_goal), WatchSetup.kcalGoal(ctx).toString(), { edit = null }) { v ->
            v.toIntOrNull()?.takeIf { it in 50..3000 }?.let { Prefs.setWInt(ctx, "kcalGoal", it); saved(WatchSetup.GOALS) { WatchSetup.pushGoals(ctx) } }
        }
        "distance" -> NumberDialog(stringResource(R.string.setup_distance_goal) + " (km)", "%.1f".format(java.util.Locale.ROOT, WatchSetup.distanceGoalM(ctx) / 1000.0), { edit = null }) { v ->
            v.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.5..100.0 }?.let {
                Prefs.setWInt(ctx, "distanceGoal", (it * 1000).toInt()); saved(WatchSetup.GOALS) { WatchSetup.pushGoals(ctx) }
            }
        }
        "active" -> NumberDialog(stringResource(R.string.setup_active_goal), WatchSetup.activeGoalMin(ctx).toString(), { edit = null }) { v ->
            v.toIntOrNull()?.takeIf { it in 5..300 }?.let { Prefs.setWInt(ctx, "activeGoal", it); saved(WatchSetup.GOALS) { WatchSetup.pushGoals(ctx) } }
        }
    }
    if (sportsDialog) SportsDialog(ctx) { sportsDialog = false; version++ }
    if (repliesDialog) RepliesDialog(ctx) { repliesDialog = false; version++ }
}

@Composable
private fun SportsDialog(ctx: Context, onClose: () -> Unit) {
    var list by remember { mutableStateOf(WatchSetup.sports(ctx)) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.setup_sports)) },
        text = {
            LazyColumn {
                item { Note(stringResource(R.string.setup_sports_note, WatchSetup.MAX_SPORTS)) }
                val all = list + WatchSetup.CHOOSABLE_SPORTS.filter { it !in list }
                all.forEach { t ->
                    item(key = t) {
                        val i = list.indexOf(t)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(i >= 0, { on ->
                                list = if (on) (if (list.size < WatchSetup.MAX_SPORTS) list + t else list) else list - t
                            })
                            Text(WatchSetup.sportName(ctx, t), Modifier.weight(1f))
                            if (i >= 0) {
                                IconButton(onClick = { if (i > 0) list = list.toMutableList().also { it.add(i - 1, it.removeAt(i)) } }, enabled = i > 0) {
                                    Icon(Icons.Filled.KeyboardArrowUp, null)
                                }
                                IconButton(onClick = { if (i < list.size - 1) list = list.toMutableList().also { it.add(i + 1, it.removeAt(i)) } },
                                    enabled = i < list.size - 1) { Icon(Icons.Filled.KeyboardArrowDown, null) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (list.isNotEmpty()) { WatchSetup.setSports(ctx, list); WatchSetup.pushSports(ctx) }
                onClose()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun RepliesDialog(ctx: Context, onClose: () -> Unit) {
    var text by remember { mutableStateOf(QuickReplies.list(ctx).joinToString("\n")) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.setup_quick_replies_edit)) },
        text = {
            Column {
                Note(stringResource(R.string.setup_quick_replies_note))
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 6)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                QuickReplies.setList(ctx, text.split('\n')); WatchLink.pushQuickReplies(); onClose()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Event reminders stored on the watch. */
@Composable
fun EventRemindersScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val connected = WatchLink.state == WatchLink.State.CONNECTED
    LaunchedEffect(connected) { EventReminders.read() }
    var adding by remember { mutableStateOf(false) }
    SubScreen(stringResource(R.string.event_reminders), onBack) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { Note(stringResource(if (connected) R.string.event_reminders_note else R.string.setup_offline)) }
            val list = EventReminders.list.orEmpty()
            list.forEach { r ->
                item {
                    ListItem(
                        headlineContent = { Text(r.title) },
                        supportingContent = { Text(r.time.toString().replace('T', ' ').take(16)) },
                        trailingContent = {
                            IconButton(onClick = { EventReminders.delete(r) }, enabled = connected) { Icon(Icons.Filled.Delete, stringResource(R.string.delete)) }
                        },
                    )
                }
            }
            item {
                FilledTonalButton(onClick = { adding = true }, enabled = connected) { Text(stringResource(R.string.event_reminder_add)) }
            }
        }
    }
    if (adding) {
        var title by remember { mutableStateOf("") }
        var time by remember { mutableStateOf(LocalDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0)) }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(stringResource(R.string.event_reminder_add)) },
            text = {
                Column {
                    OutlinedTextField(title, { title = it.take(40) }, label = { Text(stringResource(R.string.event_reminder_title)) }, singleLine = true)
                    ValueLine(stringResource(R.string.event_reminder_date), time.toLocalDate().toString()) {
                        DatePickerDialog(ctx, { _, y, m, d -> time = time.withYear(y).withMonth(m + 1).withDayOfMonth(d) },
                            time.year, time.monthValue - 1, time.dayOfMonth).show()
                    }
                    ValueLine(stringResource(R.string.event_reminder_time), hm(time.hour * 60 + time.minute)) {
                        pickTime(ctx, time.hour * 60 + time.minute) { time = time.withHour(it / 60).withMinute(it % 60) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { if (title.isNotBlank()) EventReminders.add(time, title.trim()); adding = false }) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
