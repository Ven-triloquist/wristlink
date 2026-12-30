package dev.wristlink.ui

import android.Manifest
import android.app.LocaleManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.LocaleList
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.wristlink.Advice
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.Reminders
import dev.wristlink.Setup
import dev.wristlink.WatchLink
import dev.wristlink.WorkoutGps
import dev.wristlink.health.Backup
import dev.wristlink.health.HealthAlerts
import dev.wristlink.health.HealthSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Position of the Updates card in the Settings list, for opening it from the update notification. */
private const val UPDATES_ITEM = 4

private enum class Dialog { NONE, GOAL, WEEK_GOAL, SYNC, MOVE, DRINK, LANGUAGE, HR_HIGH, HR_LOW, SPO2_LOW, ENERGY_LOW, BUTTON }

@Composable
fun SettingsTab(
    refresh: Int, changed: () -> Unit, modifier: Modifier, onOpenAdvanced: () -> Unit, onOpenProfile: () -> Unit, onOpenWidgets: () -> Unit,
    scrollToUpdates: Boolean = false, onScrolled: () -> Unit = {},
) {
    val ctx = LocalContext.current
    var dialog by remember { mutableStateOf(Dialog.NONE) }
    val version = remember {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
    }
    val connected = WatchLink.state == WatchLink.State.CONNECTED
    var gpsTick by remember { mutableIntStateOf(0) }
    val askGps = rememberGpsRequest { gpsTick++ }

    // Backup of the health data: the result shows in the row itself.
    val scope = rememberCoroutineScope()
    var backupBusy by remember { mutableStateOf(false) }
    var backupResult by remember { mutableStateOf<String?>(null) }
    var restoreResult by remember { mutableStateOf<String?>(null) }
    fun failed(e: Exception) = ctx.getString(R.string.backup_failed, e.message ?: e.javaClass.simpleName)
    val saveTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            backupBusy = true
            backupResult = try { withContext(Dispatchers.IO) { Backup.save(ctx, uri) }; ctx.getString(R.string.backup_saved) } catch (e: Exception) { failed(e) }
            backupBusy = false
        }
    }
    // The weekly backup: a first one right away proves the folder works.
    var autoResult by remember { mutableStateOf<String?>(null) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            backupBusy = true
            autoResult = try {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                withContext(Dispatchers.IO) { Backup.saveToFolder(ctx, uri.toString()) }
                null
            } catch (e: Exception) { failed(e) }
            backupBusy = false
            changed()
        }
    }
    val restoreFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            backupBusy = true
            restoreResult = try {
                val n = withContext(Dispatchers.IO) { Backup.restore(ctx, uri) }
                if (n > 0) ctx.getString(R.string.restore_done, "%,d".format(n)) else ctx.getString(R.string.restore_nothing)
            } catch (e: Exception) { failed(e) }
            backupBusy = false
            changed()
        }
    }

    val list = rememberLazyListState()
    LaunchedEffect(scrollToUpdates) {
        if (scrollToUpdates) { list.animateScrollToItem(UPDATES_ITEM); onScrolled() }
    }

    LazyColumn(
        modifier,
        state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.displaySmall,
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        }

        // ---- health ----
        item {
            PlainCard(Modifier.fillMaxWidth()) {
                SectionTitle(stringResource(R.string.section_health))
                SettingRow(Icons.Filled.Star, null, MetricColors.steps, stringResource(R.string.step_goal),
                    stringResource(R.string.steps_n, "%,d".format(Prefs.stepGoal(ctx)))) { dialog = Dialog.GOAL }
                SettingRow(null, R.drawable.ic_fitness, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.exercise_goal),
                    stringResource(R.string.exercise_goal_detail, Prefs.exerciseGoal(ctx))) { dialog = Dialog.WEEK_GOAL }
                SettingRow(Icons.Filled.Refresh, null, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.auto_sync),
                    intervalLabel(Prefs.syncInterval(ctx))) { dialog = Dialog.SYNC }
                SettingRow(Icons.Filled.Refresh, null, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.sync_now),
                    if (connected) syncLabel(ctx) else stringResource(R.string.connect_first)) {
                    if (!HealthSync.running) WatchLink.syncHealthNow()
                }
                SettingRow(null, R.drawable.ic_heart, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.backup_title),
                    if (backupBusy) stringResource(R.string.backup_busy) else backupResult ?: stringResource(R.string.backup_detail)) {
                    if (!backupBusy) { backupResult = null; saveTo.launch("wristlink-health-" + java.time.LocalDate.now() + ".db") }
                }
                val folder = Prefs.backupFolder(ctx)
                ToggleSettingRow(null, R.drawable.ic_heart, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.auto_backup),
                    when {
                        backupBusy -> stringResource(R.string.backup_busy)
                        autoResult != null -> autoResult!!
                        Prefs.backupFailed(ctx) -> stringResource(R.string.auto_backup_failed)
                        else -> stringResource(R.string.auto_backup_on, java.time.Instant.ofEpochMilli(Prefs.backupAt(ctx)).atZone(java.time.ZoneId.systemDefault())
                            .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM))) +
                            if (Prefs.syncInterval(ctx) == 0) ". " + stringResource(R.string.waits_for_sync) else ""
                    }, folder != null, off = autoResult ?: stringResource(R.string.auto_backup_off),
                    onClick = { if (!backupBusy) { autoResult = null; pickFolder.launch(null) } },
                ) { on -> if (!backupBusy) { autoResult = null; if (on) pickFolder.launch(null) else { Prefs.setBackupFolder(ctx, null); changed() } } }
                SettingRow(null, R.drawable.ic_heart, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.restore_title),
                    if (backupBusy) stringResource(R.string.backup_busy) else restoreResult ?: stringResource(R.string.restore_detail)) {
                    if (!backupBusy) { restoreResult = null; restoreFrom.launch(arrayOf("*/*")) }
                }
            }
        }

        // ---- reminders ----
        item {
            PlainCard(Modifier.fillMaxWidth()) {
                SectionTitle(stringResource(R.string.section_reminders))
                val morningTitle = stringResource(R.string.morning_advice)
                val morningAt = Prefs.morningAt(ctx)
                fun saveMorning(on: Boolean, at: Int) { Prefs.setMorning(ctx, on, at); Advice.schedule(ctx); changed() }
                ToggleSettingRow(
                    null, R.drawable.ic_bulb, MaterialTheme.colorScheme.onSurfaceVariant, morningTitle,
                    stringResource(R.string.morning_advice_detail, Setup.hm(morningAt)) +
                        if (Prefs.syncInterval(ctx) == 0) ". " + stringResource(R.string.waits_for_sync) else "", Prefs.morningOn(ctx),
                    onClick = { pickTime(ctx, morningTitle, morningAt) { saveMorning(true, it) } },
                ) { saveMorning(it, morningAt) }
                val reviewTitle = stringResource(R.string.week_review)
                val weekAt = Prefs.weekAt(ctx)
                fun saveWeek(on: Boolean, at: Int) { Prefs.setWeek(ctx, on, at); Advice.schedule(ctx); changed() }
                ToggleSettingRow(
                    null, R.drawable.ic_bulb, MaterialTheme.colorScheme.onSurfaceVariant, reviewTitle,
                    stringResource(R.string.week_review_detail, Setup.hm(weekAt)), Prefs.weekOn(ctx),
                    onClick = { pickTime(ctx, reviewTitle, weekAt) { saveWeek(true, it) } },
                ) { saveWeek(it, weekAt) }
                val moveOn = Prefs.moveOn(ctx)
                ToggleSettingRow(
                    null, R.drawable.ic_steps, MetricColors.steps, stringResource(R.string.move_reminder),
                    stringResource(R.string.reminder_summary, Prefs.moveInterval(ctx), Setup.hm(Prefs.moveStart(ctx)), Setup.hm(Prefs.moveEnd(ctx))) +
                        " · " + daysLabel(Prefs.moveDays(ctx)),
                    moveOn, onClick = { dialog = Dialog.MOVE },
                ) {
                    Prefs.setMove(ctx, it, Prefs.moveStart(ctx), Prefs.moveEnd(ctx), Prefs.moveInterval(ctx), Prefs.moveDays(ctx))
                    Reminders.pushMoveReminder(ctx); changed()
                }
                val drinkOn = Prefs.drinkOn(ctx)
                ToggleSettingRow(
                    null, R.drawable.ic_drop, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.drink_reminder),
                    stringResource(R.string.reminder_summary, Prefs.drinkInterval(ctx), Setup.hm(Prefs.drinkStart(ctx)), Setup.hm(Prefs.drinkEnd(ctx))),
                    drinkOn, onClick = { dialog = Dialog.DRINK },
                ) {
                    Prefs.setDrink(ctx, it, Prefs.drinkStart(ctx), Prefs.drinkEnd(ctx), Prefs.drinkInterval(ctx))
                    Reminders.scheduleDrink(ctx); changed()
                }
            }
        }

        // ---- health alerts ----
        item {
            PlainCard(Modifier.fillMaxWidth()) {
                SectionTitle(stringResource(R.string.section_alerts))
                AlertRow(HealthAlerts.Kind.HR_HIGH, Icons.Filled.Favorite, null, MetricColors.heart,
                    R.string.alert_hr_high, R.string.alert_hr_high_detail, changed) { dialog = Dialog.HR_HIGH }
                AlertRow(HealthAlerts.Kind.HR_LOW, Icons.Filled.Favorite, null, MetricColors.heart,
                    R.string.alert_hr_low, R.string.alert_hr_low_detail, changed) { dialog = Dialog.HR_LOW }
                AlertRow(HealthAlerts.Kind.SPO2_LOW, null, R.drawable.ic_drop, MetricColors.spo2,
                    R.string.alert_spo2, R.string.alert_spo2_detail, changed) { dialog = Dialog.SPO2_LOW }
                AlertRow(HealthAlerts.Kind.STRESS_HIGH, null, R.drawable.ic_bolt, MetricColors.stress,
                    R.string.alert_stress, R.string.alert_stress_detail, changed, onClick = null)
                AlertRow(HealthAlerts.Kind.ENERGY_LOW, null, R.drawable.ic_battery, MetricColors.energy,
                    R.string.alert_energy, R.string.alert_energy_detail, changed) { dialog = Dialog.ENERGY_LOW }
                Text(
                    stringResource(R.string.alerts_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 4.dp),
                )
            }
        }

        // ---- updates ---- (item UPDATES_ITEM: title, health, reminders, alerts, updates)
        item {
            PlainCard(Modifier.fillMaxWidth()) {
                SectionTitle(stringResource(R.string.updates))
                UpdateSection(version, refresh)
            }
        }

        // ---- language & more ----
        item {
            PlainCard(Modifier.fillMaxWidth()) {
                SectionTitle(stringResource(R.string.section_more))
                SettingRow(null, R.drawable.ic_widgets, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.widgets_title),
                    stringResource(R.string.widgets_detail), onOpenWidgets)
                @Suppress("UNUSED_VARIABLE") val shortcutSave = WatchLink.lastSave // re-read the label once the watch confirms
                SettingRow(null, R.drawable.ic_watch, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.watch_shortcut),
                    shortcutLabel(Prefs.watchShortcut(ctx))) { dialog = Dialog.BUTTON }
                SaveLine(setOf(R.string.watch_shortcut), Modifier.padding(start = 72.dp, end = 16.dp, bottom = 8.dp))
                @Suppress("UNUSED_VARIABLE") val tick = gpsTick // re-read the permission after a request
                val gpsDetail = when {
                    WorkoutGps.hasBackgroundPermission(ctx) -> R.string.phone_gps_on
                    WorkoutGps.hasPermission(ctx) -> R.string.phone_gps_foreground
                    else -> R.string.phone_gps_off
                }
                val birth = Prefs.birthYear(ctx); val kg10 = Prefs.weight10(ctx)
                SettingRow(Icons.Filled.Person, null, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.profile_title),
                    if (birth == 0 && kg10 == 0) stringResource(R.string.profile_row_empty)
                    else listOfNotNull(birth.takeIf { it > 0 }?.let { stringResource(R.string.profile_row_year, it) },
                        kg10.takeIf { it > 0 }?.let { "%.1f kg".format(it / 10.0) }).joinToString(" · "), onOpenProfile)
                SettingRow(Icons.Filled.LocationOn, null, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.phone_gps),
                    stringResource(gpsDetail), askGps)
                SettingRow(null, R.drawable.ic_wave, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.section_language),
                    languageLabel(currentLanguage(ctx))) { dialog = Dialog.LANGUAGE }
                SettingRow(Icons.Filled.Build, null, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.advanced),
                    stringResource(R.string.advanced_detail), onOpenAdvanced)
                SettingRow(Icons.Filled.Info, null, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.about),
                    stringResource(R.string.about_detail, version)) {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Ven-triloquist/wristlink/releases")))
                }
            }
        }
        item {
            Text(
                stringResource(R.string.footer), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }

    val close = { dialog = Dialog.NONE; changed() }
    when (dialog) {
        Dialog.NONE -> Unit
        Dialog.GOAL -> SliderDialog(stringResource(R.string.step_goal), Prefs.stepGoal(ctx), 2000, 20000, 500,
            { stringResource(R.string.steps_n, "%,d".format(it)) }, close) { Prefs.setStepGoal(ctx, it); dev.wristlink.WatchSetup.pushStepGoal(ctx) }
        Dialog.WEEK_GOAL -> SliderDialog(stringResource(R.string.exercise_goal), Prefs.exerciseGoal(ctx), 30, 450, 15,
            { stringResource(R.string.minutes_n, it) }, close, stringResource(R.string.exercise_goal_note)) { Prefs.setExerciseGoal(ctx, it) }
        Dialog.SYNC -> ChoiceDialog(stringResource(R.string.auto_sync), Prefs.SYNC_CHOICES, Prefs.syncInterval(ctx),
            { intervalLabel(it) }, stringResource(R.string.auto_sync_note), close) {
            Prefs.setSyncInterval(ctx, it); WatchLink.rescheduleSync()
        }
        Dialog.BUTTON -> ChoiceDialog(stringResource(R.string.watch_shortcut), Prefs.SHORTCUT_CHOICES, Prefs.watchShortcut(ctx),
            { shortcutLabel(it) }, stringResource(R.string.watch_shortcut_note), close) { WatchLink.setShortcut(it) }
        Dialog.LANGUAGE -> ChoiceDialog(stringResource(R.string.section_language), listOf("", "en", "nl"), currentLanguage(ctx),
            { languageLabel(it) }, null, close) { setLanguage(ctx, it) }
        Dialog.MOVE -> ReminderDialog(
            stringResource(R.string.move_reminder), stringResource(R.string.move_reminder_info), Prefs.MOVE_INTERVALS,
            Prefs.moveInterval(ctx), Prefs.moveStart(ctx), Prefs.moveEnd(ctx), Prefs.moveDays(ctx), close,
        ) { interval, start, end, days ->
            Prefs.setMove(ctx, true, start, end, interval, days ?: Prefs.moveDays(ctx))
            Reminders.pushMoveReminder(ctx)
        }
        Dialog.DRINK -> ReminderDialog(
            stringResource(R.string.drink_reminder), stringResource(R.string.drink_reminder_info), Prefs.DRINK_INTERVALS,
            Prefs.drinkInterval(ctx), Prefs.drinkStart(ctx), Prefs.drinkEnd(ctx), null, close,
        ) { interval, start, end, _ ->
            Prefs.setDrink(ctx, true, start, end, interval)
            Reminders.scheduleDrink(ctx)
        }
        Dialog.HR_HIGH -> LimitDialog(HealthAlerts.Kind.HR_HIGH, R.string.alert_hr_high, R.string.alert_hr_high_detail, 90, 180, close)
        Dialog.HR_LOW -> LimitDialog(HealthAlerts.Kind.HR_LOW, R.string.alert_hr_low, R.string.alert_hr_low_detail, 35, 70, close)
        Dialog.SPO2_LOW -> LimitDialog(HealthAlerts.Kind.SPO2_LOW, R.string.alert_spo2, R.string.alert_spo2_detail, 80, 96, close)
        Dialog.ENERGY_LOW -> LimitDialog(HealthAlerts.Kind.ENERGY_LOW, R.string.alert_energy, R.string.alert_energy_detail, 10, 60, close)
    }
}

// ---- helpers ----

/** Asks for location, then for "all the time"; opens Android's own page when there is nothing left to ask. */
@Composable
internal fun rememberGpsRequest(onAnswer: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val background = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onAnswer() }
    val location = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        onAnswer()
        // Android only offers "Allow all the time" on a second, separate request.
        if (r[Manifest.permission.ACCESS_FINE_LOCATION] == true) background.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    }
    return {
        when {
            WorkoutGps.hasBackgroundPermission(ctx) -> ctx.startActivity(Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
            WorkoutGps.hasPermission(ctx) -> background.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            else -> location.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
}

@Composable
private fun intervalLabel(minutes: Int): String = when {
    minutes <= 0 -> stringResource(R.string.manual_only)
    minutes < 60 -> stringResource(R.string.every_min, minutes)
    minutes == 60 -> stringResource(R.string.every_hour)
    else -> stringResource(R.string.every_hours, minutes / 60)
}

private fun daysLabel(days: Int): String {
    val locale = Locale.getDefault()
    return DayOfWeek.values().toList().filter { days and (1 shl it.ordinal) != 0 }
        .joinToString(" ") { it.getDisplayName(TextStyle.SHORT, locale) }
}

private fun currentLanguage(ctx: Context): String =
    ctx.getSystemService(LocaleManager::class.java)?.applicationLocales?.toLanguageTags()?.substringBefore('-').orEmpty()

private fun setLanguage(ctx: Context, tag: String) {
    ctx.getSystemService(LocaleManager::class.java)?.applicationLocales =
        if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
}

@Composable
private fun shortcutLabel(v: Int) = when (v) {
    0 -> stringResource(R.string.shortcut_off)
    1 -> stringResource(R.string.shortcut_camera)
    2 -> stringResource(R.string.shortcut_workouts)
    3 -> stringResource(R.string.shortcut_dnd)
    else -> stringResource(R.string.shortcut_unknown)
}

@Composable
private fun languageLabel(tag: String) = when (tag) {
    "en" -> stringResource(R.string.lang_en)
    "nl" -> stringResource(R.string.lang_nl)
    else -> stringResource(R.string.lang_system)
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp))
}

@Composable
private fun SettingRow(icon: ImageVector?, @DrawableRes painter: Int?, color: Color, title: String, detail: String, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { RowIcon(icon, color, painter) },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun ToggleSettingRow(
    icon: ImageVector?, @DrawableRes painter: Int?, color: Color, title: String, detail: String,
    checked: Boolean, onClick: () -> Unit, off: String = stringResource(R.string.off), onToggle: (Boolean) -> Unit,
) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { RowIcon(icon, color, painter) },
        headlineContent = { Text(title) },
        supportingContent = { Text(if (checked) detail else off) },
        trailingContent = { Switch(checked, onToggle) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun AlertRow(
    kind: HealthAlerts.Kind, icon: ImageVector?, @DrawableRes painter: Int?, color: Color,
    title: Int, detail: Int, changed: () -> Unit, onClick: (() -> Unit)?, // null: nothing to set, a tap just switches it
) {
    val ctx = LocalContext.current
    val limit = Prefs.alertLimit(ctx, kind.key, kind.defaultLimit)
    val on = Prefs.alertOn(ctx, kind.key, kind.defaultOn)
    fun set(v: Boolean) { Prefs.setAlert(ctx, kind.key, v, limit); changed() }
    ToggleSettingRow(icon, painter, color, stringResource(title), stringResource(detail, limit), on, onClick ?: { set(!on) }, onToggle = ::set)
}

// ---- dialogs ----

@Composable
internal fun SliderDialog(
    title: String, initial: Int, min: Int, max: Int, step: Int, label: @Composable (Int) -> String,
    onClose: () -> Unit, note: String? = null, onSave: (Int) -> Unit,
) {
    var value by remember { mutableFloatStateOf(initial.toFloat()) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column {
                Text(label((value / step).roundToInt() * step), style = MaterialTheme.typography.headlineSmall)
                Slider(value = value, onValueChange = { value = it }, valueRange = min.toFloat()..max.toFloat())
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onSave((value / step).roundToInt() * step); onClose() }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun <T> ChoiceDialog(
    title: String, choices: List<T>, current: T, label: @Composable (T) -> String, note: String?,
    onClose: () -> Unit, onPick: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column {
                choices.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = c == current, onClick = { onPick(c); onClose() })
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = c == current, onClick = null)
                        Text(label(c), modifier = Modifier.padding(start = 12.dp))
                    }
                }
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderDialog(
    title: String, info: String, intervals: List<Int>, interval0: Int, start0: Int, end0: Int, days0: Int?,
    onClose: () -> Unit, onSave: (interval: Int, start: Int, end: Int, days: Int?) -> Unit,
) {
    val ctx = LocalContext.current
    var interval by remember { mutableIntStateOf(interval0) }
    var start by remember { mutableIntStateOf(start0) }
    var end by remember { mutableIntStateOf(end0) }
    var days by remember { mutableIntStateOf(days0 ?: 0) }
    val fromLabel = stringResource(R.string.from)
    val untilLabel = stringResource(R.string.until)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.interval), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    intervals.forEach { m ->
                        FilterChip(selected = m == interval, onClick = { interval = m }, label = { Text(stringResource(R.string.minutes_n, m)) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickTime(ctx, fromLabel, start) { start = it } }) { Text("$fromLabel ${Setup.hm(start)}") }
                    OutlinedButton(onClick = { pickTime(ctx, untilLabel, end) { end = it } }) { Text("$untilLabel ${Setup.hm(end)}") }
                }
                if (days0 != null) {
                    Text(stringResource(R.string.days), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        DayOfWeek.values().toList().forEach { d ->
                            val bit = 1 shl d.ordinal
                            FilterChip(
                                selected = days and bit != 0, onClick = { days = days xor bit },
                                label = { Text(d.getDisplayName(TextStyle.SHORT, Locale.getDefault())) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(interval, start, end, if (days0 != null) days else null); onClose() }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun LimitDialog(kind: HealthAlerts.Kind, title: Int, detail: Int, min: Int, max: Int, onClose: () -> Unit) {
    val ctx = LocalContext.current
    SliderDialog(stringResource(title), Prefs.alertLimit(ctx, kind.key, kind.defaultLimit), min, max, 1,
        { stringResource(detail, it) }, onClose) { Prefs.setAlert(ctx, kind.key, true, it) }
}

private fun pickTime(ctx: Context, title: String, minutes: Int, onPick: (Int) -> Unit) {
    TimePickerDialog(ctx, { _, h, m -> onPick(h * 60 + m) }, minutes / 60, minutes % 60, true)
        .apply { setTitle(title) }.show()
}
