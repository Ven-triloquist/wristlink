package dev.wristlink.ui

import android.Manifest
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.wristlink.Ido
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.Setup
import dev.wristlink.WatchLink
import dev.wristlink.WatchService

/** The watch: battery and connection, setup checklist, notifications and what the watch can do. */
@Composable
fun WatchTab(@Suppress("UNUSED_PARAMETER") refresh: Int, changed: () -> Unit, modifier: Modifier, onOpenApps: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { changed() }
    val hasBluetooth = Setup.hasBluetooth(ctx)
    val hasAccess = Setup.hasNotificationAccess(ctx)
    val veryFit = Setup.veryFitForwards(ctx)
    val forwarding = Prefs.forwarding(ctx)
    val openAccess = { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(stringResource(R.string.watch_title), style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        }
        item { WatchHero(forwarding) }

        if (!hasBluetooth || !hasAccess || veryFit || (forwarding && !Setup.hasPostNotifications(ctx))) item {
            PlainCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.finish_setup), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp))
                SetupStep(hasBluetooth, stringResource(R.string.setup_bt), stringResource(R.string.setup_bt_detail), stringResource(R.string.allow)) {
                    permission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                }
                SetupStep(hasAccess, stringResource(R.string.setup_access), stringResource(R.string.setup_access_detail), stringResource(R.string.open), openAccess)
                if (veryFit) SetupStep(false, stringResource(R.string.setup_veryfit), stringResource(R.string.setup_veryfit_detail), stringResource(R.string.open), openAccess)
                if (forwarding && !Setup.hasPostNotifications(ctx)) {
                    SetupStep(false, stringResource(R.string.setup_status), stringResource(R.string.setup_status_detail), stringResource(R.string.allow)) {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
        }

        item {
            PlainCard(Modifier.fillMaxWidth()) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { RowIcon(Icons.Filled.Notifications, MaterialTheme.colorScheme.onSurfaceVariant) },
                    headlineContent = { Text(stringResource(R.string.notif_on_watch), style = MaterialTheme.typography.titleMedium) },
                    supportingContent = { Text(stringResource(if (forwarding) R.string.notif_on_detail else R.string.off)) },
                    trailingContent = {
                        Switch(checked = forwarding, onCheckedChange = { on ->
                            if (on && !hasBluetooth) permission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                            else {
                                Setup.setForwarding(ctx, on)
                                if (on && !Setup.hasPostNotifications(ctx)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            changed()
                        })
                    },
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                NavRow(Icons.AutoMirrored.Filled.List, stringResource(R.string.apps), stringResource(R.string.apps_detail, Prefs.apps(ctx).size), onOpenApps)
                var pickDefault by remember { mutableStateOf(false) }
                NavRow(Icons.Filled.Notifications, stringResource(R.string.default_icon), stringResource(R.string.default_icon_detail, iconLabel(Prefs.defaultIcon(ctx)))) {
                    pickDefault = true
                }
                if (pickDefault) IconDialog(
                    stringResource(R.string.default_icon_apps), Prefs.defaultIcon(ctx), false,
                    onSave = { if (it != null) Prefs.setDefaultIcon(ctx, it); pickDefault = false },
                    onDismiss = { pickDefault = false },
                )
                ToggleRow(
                    Icons.Filled.Call, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.calls), stringResource(R.string.calls_detail),
                    Prefs.forwardCalls(ctx),
                ) { Prefs.setForwardCalls(ctx, it); changed() }
                val quietOn = Prefs.quietOn(ctx)
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { RowIcon(null, MaterialTheme.colorScheme.onSurfaceVariant, painter = R.drawable.ic_moon) },
                    headlineContent = { Text(stringResource(R.string.quiet)) },
                    supportingContent = {
                        Text("${Setup.hm(Prefs.quietStart(ctx))} – ${Setup.hm(Prefs.quietEnd(ctx))}" + if (quietOn) "" else stringResource(R.string.quiet_off))
                    },
                    trailingContent = { Switch(quietOn, { Prefs.setQuietOn(ctx, it); changed() }) },
                    modifier = Modifier.clickable { pickQuietHours(ctx, changed) },
                )
            }
        }

        item { WatchSettingsCard(ctx, onOpen) }

        item {
            PlainCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.from_watch), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp))
                InfoRow(Icons.Filled.PlayArrow, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.music_control),
                    stringResource(R.string.music_detail))
                InfoRow(Icons.Filled.Search, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.find_phone),
                    stringResource(R.string.find_phone_detail))
            }
        }
    }
}

@Composable
private fun WatchHero(forwarding: Boolean) {
    val state = WatchLink.state
    val battery = WatchLink.battery?.takeIf { state == WatchLink.State.CONNECTED }
    val (label, dot) = when (state) {
        WatchLink.State.CONNECTED -> stringResource(R.string.status_connected) to StatusColors.goodOnGradient
        WatchLink.State.CONNECTING -> stringResource(R.string.status_connecting) to StatusColors.warnOnGradient
        WatchLink.State.DISCONNECTED -> stringResource(if (forwarding) R.string.status_searching else R.string.status_not_connected) to StatusColors.warnOnGradient
    }
    val ctx = LocalContext.current
    Column {
        GradientCard(Gradients.watch, onClick = {}, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(172.dp), contentAlignment = Alignment.Center) {
                    ActivityRing(
                        (battery ?: 0) / 100f,
                        if ((battery ?: 100) <= 20) StatusColors.warnOnGradient else Color.White,
                        Modifier.size(172.dp), stroke = 11.dp, trackAlpha = 0.25f,
                    )
                    Box(
                        Modifier.size(124.dp).background(Color.White.copy(alpha = 0.16f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(painterResource(R.drawable.ic_watch), null, Modifier.size(52.dp), tint = Color.White)
                            if (battery != null) Text("$battery%", style = MaterialTheme.typography.titleLarge, color = Color.White)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(Ido.DEVICE_NAME, style = MaterialTheme.typography.headlineSmall, color = Color.White)
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.background(OnGradient.chip, RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(9.dp).background(dot, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White)
                }
                if (state == WatchLink.State.CONNECTED) {
                    val live = WatchLink.live
                    val info = WatchLink.batteryInfo
                    // The AR-01 never answers the live-data request (02 a0), so show today's steps and the
                    // latest heart rate from the last sync instead, reloaded whenever a sync finishes.
                    val syncing = dev.wristlink.health.HealthSync.running
                    val synced by androidx.compose.runtime.produceState<Pair<Int, Int?>?>(null, syncing) {
                        if (!syncing) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            val db = dev.wristlink.health.HealthDb.get(ctx)
                            val today = java.time.LocalDate.now()
                            db.steps(today).sumOf { it.steps } to
                                db.samples(dev.wristlink.health.HealthParser.HEART_RATE, today).lastOrNull()?.value
                        }
                    }
                    val lastSync = dev.wristlink.health.HealthSync.lastSync(ctx)
                    val parts = buildList {
                        val hr = live?.heartRate?.takeIf { it > 0 } ?: synced?.second
                        val steps = live?.steps ?: synced?.first
                        if (hr != null) add(stringResource(R.string.live_hr, hr))
                        if (steps != null) add(stringResource(R.string.steps_n, "%,d".format(steps)))
                        if (live == null && synced != null && lastSync > 0) add(
                            stringResource(
                                R.string.updated_at,
                                java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(lastSync)),
                            ),
                        )
                        if (info != null && info.status == 1) add(stringResource(R.string.battery_charging))
                        if (info != null && info.saver) add(stringResource(R.string.battery_saver_on))
                    }
                    if (parts.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val finding = WatchLink.findingWatch
                        androidx.compose.material3.Button(
                            onClick = { WatchLink.findWatch(!finding) },
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                containerColor = Color.White, contentColor = Gradients.watch.first(),
                            ),
                        ) { Text(stringResource(if (finding) R.string.find_watch_stop else R.string.find_watch)) }
                        androidx.compose.material3.Button(
                            onClick = { ctx.startActivity(dev.wristlink.CameraRemote.intent(ctx)) },
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                containerColor = OnGradient.chip, contentColor = Color.White,
                            ),
                        ) { Text(stringResource(R.string.camera_remote)) }
                    }
                }
                if (state == WatchLink.State.DISCONNECTED) {
                    Spacer(Modifier.height(14.dp))
                    androidx.compose.material3.Button(
                        onClick = {
                            if (forwarding) WatchService.ensureRunning(ctx) else WatchLink.connect()
                        },
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = Color.White, contentColor = Gradients.watch.first(),
                        ),
                    ) { Text(stringResource(R.string.connect_now)) }
                }
            }
        }
        Spacer(Modifier.height(0.dp))
        if (WatchLink.otherAppActive) {
            val doubles = Setup.veryFitForwards(ctx)
            val bg = if (doubles) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh
            val fg = if (doubles) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier.fillMaxWidth().background(bg, RoundedCornerShape(20.dp))
                    .clickable { Setup.openVeryFitSettings(ctx) }.padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (doubles) Icons.Filled.Warning else Icons.Filled.Info, null, tint = fg)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        stringResource(if (doubles) R.string.veryfit_doubles else R.string.veryfit_running),
                        color = fg, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Start,
                    )
                }
                if (Setup.veryFitInstalled(ctx)) Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    androidx.compose.material3.OutlinedButton(onClick = { Setup.uninstallVeryFit(ctx) }) {
                        Text(stringResource(R.string.veryfit_uninstall))
                    }
                    FilledTonalButton(onClick = { Setup.openVeryFitSettings(ctx) }) {
                        Text(stringResource(R.string.veryfit_stop))
                    }
                }
            }
        }
    }
}

/** Leading icon of a settings row: a plain icon, coloured only when the row is about one measurement. */
@Composable
fun RowIcon(icon: ImageVector?, color: Color, painter: Int? = null) {
    if (painter != null) Icon(painterResource(painter), null, Modifier.size(24.dp), tint = color)
    else if (icon != null) Icon(icon, null, Modifier.size(24.dp), tint = color)
}

@Composable
private fun SetupStep(done: Boolean, title: String, detail: String, action: String, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            if (done) Icon(Icons.Filled.CheckCircle, null, tint = StatusColors.good)
            else Icon(Icons.Filled.Warning, null, tint = StatusColors.warn)
        },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = { if (!done) FilledTonalButton(onClick = onClick) { Text(action) } },
    )
}

@Composable
fun NavRow(icon: ImageVector?, title: String, detail: String, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { RowIcon(icon ?: Icons.Filled.Notifications, MaterialTheme.colorScheme.onSurfaceVariant) },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun ToggleRow(
    icon: ImageVector?, color: Color, title: String, detail: String, checked: Boolean,
    painter: Int? = null, onChange: (Boolean) -> Unit,
) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { RowIcon(icon, color, painter) },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = { Switch(checked, onChange) },
    )
}

@Composable
private fun InfoRow(icon: ImageVector, color: Color, title: String, detail: String) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { RowIcon(icon, color) },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
    )
}

/** Settings stored on the watch itself: raise to wake and automatic workout detection. */
@Composable
private fun WatchSettingsCard(ctx: Context, onOpen: (String) -> Unit) {
    val connected = WatchLink.state == WatchLink.State.CONNECTED
    val raise = WatchLink.raiseWake
    val sport = WatchLink.autoSport
    PlainCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.on_watch), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp))
        val alarms = WatchLink.alarms?.filter { it.used }
        NavRow(Icons.Filled.DateRange, stringResource(R.string.alarms),
            when {
                alarms == null -> stringResource(R.string.alarms_detail)
                alarms.isEmpty() -> stringResource(R.string.alarms_none_short)
                else -> alarms.sortedBy { it.hour * 60 + it.minute }.joinToString { "%02d:%02d".format(it.hour, it.minute) + if (it.on) "" else " ⏸" }
            }) { onOpen("alarms") }
        NavRow(Icons.Filled.Favorite, stringResource(R.string.watch_health), stringResource(R.string.watch_health_detail)) { onOpen("watch-health") }
        NavRow(Icons.AutoMirrored.Filled.List, stringResource(R.string.watch_pages),
            WatchLink.pages?.let { stringResource(R.string.watch_pages_detail_n, it.shown) } ?: stringResource(R.string.watch_pages_detail)) { onOpen("watch-pages") }
        var faceDialog by remember { mutableStateOf(false) }
        NavRow(Icons.Filled.Face, stringResource(R.string.watch_face),
            WatchLink.faces?.first?.let { faceName(it) } ?: stringResource(R.string.watch_face_detail)) {
            WatchLink.readFaces(); faceDialog = true
        }
        if (faceDialog) FaceDialog { faceDialog = false }
        var langDialog by remember { mutableStateOf(false) }
        NavRow(Icons.Filled.Info, stringResource(R.string.watch_language), languageName(Prefs.watchLanguage(ctx))) { langDialog = true }
        if (langDialog) LanguageDialog(ctx) { langDialog = false }
        NavRow(Icons.Filled.Settings, stringResource(R.string.watch_setup), stringResource(R.string.watch_setup_detail)) { onOpen("watch-setup") }
        val reminders = dev.wristlink.EventReminders.list
        NavRow(Icons.Filled.Notifications, stringResource(R.string.event_reminders),
            if (reminders == null) stringResource(R.string.event_reminders_detail)
            else stringResource(R.string.event_reminders_n, reminders.size)) { onOpen("watch-reminders") }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        if (!connected || raise == null && sport == null) {
            Text(stringResource(if (connected) R.string.on_watch_reading else R.string.on_watch_offline),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
            return@Card
        }
        if (raise != null) {
            ToggleRow(null, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.raise_wake),
                stringResource(R.string.raise_wake_detail), raise.on, painter = R.drawable.ic_watch) { WatchLink.setRaiseWake(raise.copy(on = it)) }
            if (raise.on) {
                // The watch stores when the gesture works; people think in when it should rest.
                val pause = stringResource(R.string.raise_pause_range, Setup.hm(raise.endMin), Setup.hm(raise.startMin))
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { RowIcon(null, MaterialTheme.colorScheme.onSurfaceVariant, painter = R.drawable.ic_moon) },
                    headlineContent = { Text(stringResource(R.string.raise_pause)) },
                    supportingContent = { Text(if (raise.ranged) pause else stringResource(R.string.raise_pause_off)) },
                    trailingContent = { Switch(raise.ranged, { WatchLink.setRaiseWake(raise.copy(ranged = it)) }) },
                    modifier = Modifier.clickable { pickRaisePause(ctx, raise) },
                )
            }
        }
        if (sport != null) {
            if (raise != null) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ToggleRow(null, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.auto_walk),
                stringResource(R.string.auto_walk_detail), WatchLink.autoSportOn(Ido.AUTO_WALK), painter = R.drawable.ic_steps) { WatchLink.setAutoSport(Ido.AUTO_WALK, it) }
            ToggleRow(null, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.auto_run),
                stringResource(R.string.auto_run_detail), WatchLink.autoSportOn(Ido.AUTO_RUN), painter = R.drawable.ic_fitness) { WatchLink.setAutoSport(Ido.AUTO_RUN, it) }
            ToggleRow(null, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.auto_bike),
                stringResource(R.string.auto_bike_detail), WatchLink.autoSportOn(Ido.AUTO_BIKE), painter = R.drawable.ic_fitness) { WatchLink.setAutoSport(Ido.AUTO_BIKE, it) }
        }
        SaveLine(setOf(R.string.raise_wake, R.string.auto_workouts, R.string.auto_bike),
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
    }
}

/** "Saved on the watch ✓" / "kept its old setting" for the last change to one of [only]. */
@Composable
fun SaveLine(only: Set<Int>, modifier: Modifier = Modifier) {
    val s = WatchLink.lastSave?.takeIf { it.what in only } ?: return
    val what = stringResource(s.what)
    val ok = s.result == WatchLink.Save.SAVED || s.result == WatchLink.Save.SAVING
    Text(
        when (s.result) {
            WatchLink.Save.SAVING -> stringResource(R.string.save_saving)
            WatchLink.Save.SAVED -> stringResource(R.string.save_saved, what)
            WatchLink.Save.REFUSED -> stringResource(R.string.save_refused, what)
            WatchLink.Save.NO_ANSWER -> stringResource(R.string.save_no_answer)
            WatchLink.Save.OFFLINE -> stringResource(R.string.save_offline)
            WatchLink.Save.NOT_SUPPORTED -> stringResource(R.string.save_bike_unsupported)
        },
        style = MaterialTheme.typography.bodySmall,
        color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        modifier = modifier,
    )
}

/** IDO language codes we offer; 0 = follow the app. */
private val WATCH_LANGUAGES = listOf(0, 2, 12, 4, 3, 6, 23)

@Composable
private fun languageName(code: Int): String = when (code) {
    0 -> stringResource(R.string.watch_language_follow)
    2 -> "English"; 12 -> "Nederlands"; 4 -> "Deutsch"; 3 -> "Français"; 6 -> "Español"; 23 -> "Português"
    else -> "#$code"
}

@Composable
private fun LanguageDialog(ctx: Context, onClose: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.watch_language)) },
        text = {
            Column {
                Text(stringResource(R.string.watch_language_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                WATCH_LANGUAGES.forEach { code ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(languageName(code)) },
                        leadingContent = { androidx.compose.material3.RadioButton(Prefs.watchLanguage(ctx) == code, null) },
                        modifier = Modifier.clickable {
                            val send = if (code == 0) (if (dev.wristlink.exercise.Library.lang(ctx) == "nl") 12 else 2) else code
                            if (WatchLink.sendSetting(dev.wristlink.WatchSetup.unitsPacket(ctx, send), "watch language")) Prefs.setWatchLanguage(ctx, code)
                            onClose()
                        },
                    )
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun FaceDialog(onClose: () -> Unit) {
    val faces = WatchLink.faces
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.watch_face)) },
        text = {
            Column {
                if (faces == null) Text(stringResource(R.string.on_watch_reading))
                else faces.second.sortedBy { faceName(it).lowercase() }.forEach { f ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(faceName(f)) },
                        leadingContent = { androidx.compose.material3.RadioButton(faces.first == f, null) },
                        modifier = Modifier.clickable { WatchLink.setFace(f) },
                    )
                }
                SaveLine(setOf(R.string.watch_face), Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
    )
}

/** Asks "rest from" then "until"; stored on the watch as the opposite window (until → from). */
private fun pickRaisePause(ctx: Context, r: Ido.RaiseWake) {
    TimePickerDialog(ctx, { _, fh, fm ->
        TimePickerDialog(ctx, { _, uh, um ->
            WatchLink.setRaiseWake(r.copy(ranged = true, startMin = uh * 60 + um, endMin = fh * 60 + fm))
        }, r.startMin / 60, r.startMin % 60, true).apply { setTitle(ctx.getString(R.string.raise_pause_until)) }.show()
    }, r.endMin / 60, r.endMin % 60, true).apply { setTitle(ctx.getString(R.string.raise_pause_from)) }.show()
}

private fun pickQuietHours(ctx: Context, changed: () -> Unit) {
    val s = Prefs.quietStart(ctx)
    val e = Prefs.quietEnd(ctx)
    TimePickerDialog(ctx, { _, sh, sm ->
        TimePickerDialog(ctx, { _, eh, em ->
            Prefs.setQuietHours(ctx, sh * 60 + sm, eh * 60 + em)
            Prefs.setQuietOn(ctx, true)
            changed()
        }, e / 60, e % 60, true).apply { setTitle(ctx.getString(R.string.quiet_end)) }.show()
    }, s / 60, s % 60, true).apply { setTitle(ctx.getString(R.string.quiet_start)) }.show()
}
