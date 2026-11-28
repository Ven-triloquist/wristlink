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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
fun WatchTab(@Suppress("UNUSED_PARAMETER") refresh: Int, changed: () -> Unit, modifier: Modifier, onOpenApps: () -> Unit) {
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
            Text("Watch", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        }
        item { WatchHero(forwarding) }

        if (!hasBluetooth || !hasAccess || veryFit || (forwarding && !Setup.hasPostNotifications(ctx))) item {
            Card(Modifier.fillMaxWidth()) {
                Text("Finish setup", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp))
                SetupStep(hasBluetooth, "Bluetooth access", "Needed to talk to the watch", "Allow") {
                    permission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                }
                SetupStep(hasAccess, "Notification access", "Lets WristLink forward notifications and control music", "Open", openAccess)
                if (veryFit) SetupStep(false, "Turn off VeryFit’s access", "Otherwise every notification arrives twice", "Open", openAccess)
                if (forwarding && !Setup.hasPostNotifications(ctx)) {
                    SetupStep(false, "Status notification", "Optional: shows the connection in the status bar", "Allow") {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { IconBadge(Icons.Filled.Notifications, MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text("Notifications on the watch", style = MaterialTheme.typography.titleMedium) },
                    supportingContent = { Text(if (forwarding) "On · keeps the watch connected" else "Off") },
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
                NavRow(Icons.AutoMirrored.Filled.List, "Apps", "${Prefs.apps(ctx).size} apps send notifications to the watch", onOpenApps)
                ToggleRow(
                    Icons.Filled.Call, MetricColors.battery, "Incoming calls", "Show the caller on the watch",
                    Prefs.forwardCalls(ctx),
                ) { Prefs.setForwardCalls(ctx, it); changed() }
                val quietOn = Prefs.quietOn(ctx)
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { IconBadge(null, MetricColors.sleep, painter = R.drawable.ic_moon) },
                    headlineContent = { Text("Quiet hours") },
                    supportingContent = {
                        Text("${Setup.hm(Prefs.quietStart(ctx))} – ${Setup.hm(Prefs.quietEnd(ctx))}" + if (quietOn) "" else " · off")
                    },
                    trailingContent = { Switch(quietOn, { Prefs.setQuietOn(ctx, it); changed() }) },
                    modifier = Modifier.clickable { pickQuietHours(ctx, changed) },
                )
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Text("From the watch", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp))
                InfoRow(Icons.Filled.PlayArrow, MetricColors.steps, "Music control",
                    "Play, pause, skip and volume for whatever plays on the phone")
                InfoRow(Icons.Filled.Search, MetricColors.spo2, "Find phone",
                    "Rings the phone, even on silent. Press again on the watch to stop")
            }
        }
    }
}

@Composable
private fun WatchHero(forwarding: Boolean) {
    val state = WatchLink.state
    val battery = WatchLink.battery?.takeIf { state == WatchLink.State.CONNECTED }
    val (label, dot) = when (state) {
        WatchLink.State.CONNECTED -> "Connected" to Color(0xFF6CF0A4)
        WatchLink.State.CONNECTING -> "Connecting…" to MetricColors.stress
        WatchLink.State.DISCONNECTED -> (if (forwarding) "Searching for the watch…" else "Not connected") to Color(0xFFFFD166)
    }
    val ctx = LocalContext.current
    Column {
        GradientCard(Gradients.watch, onClick = {}, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(172.dp), contentAlignment = Alignment.Center) {
                    ActivityRing(
                        (battery ?: 0) / 100f,
                        if ((battery ?: 100) <= 20) Color(0xFFFFD166) else Color.White,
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
                    Modifier.background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(9.dp).background(dot, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White)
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
                    ) { Text("Connect now") }
                }
            }
        }
        Spacer(Modifier.height(0.dp))
        if (WatchLink.otherAppActive) {
            val doubles = Setup.veryFitForwards(ctx)
            val bg = if (doubles) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh
            val fg = if (doubles) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().background(bg, RoundedCornerShape(20.dp)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (doubles) Icons.Filled.Warning else Icons.Filled.Info, null, tint = fg)
                Spacer(Modifier.width(12.dp))
                Text(
                    if (doubles) "VeryFit is also using the watch and can read notifications, so they arrive twice. " +
                        "Turn off its notification access or force-stop it."
                    else "VeryFit is still running in the background. Notifications won’t double, but it may take " +
                        "last night’s sleep before WristLink does (the watch hands sleep out once). Force-stop or " +
                        "uninstall VeryFit when you no longer need it.",
                    color = fg, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Start,
                )
            }
        }
    }
}

@Composable
fun IconBadge(icon: ImageVector?, color: Color, painter: Int? = null) {
    Box(
        Modifier.size(40.dp).background(Brush.linearGradient(listOf(color.copy(alpha = 0.85f), color)), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (painter != null) Icon(painterResource(painter), null, Modifier.size(22.dp), tint = Color.White)
        else if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = Color.White)
    }
}

@Composable
private fun SetupStep(done: Boolean, title: String, detail: String, action: String, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            if (done) Icon(Icons.Filled.CheckCircle, null, tint = MetricColors.battery)
            else Icon(Icons.Filled.Warning, null, tint = MetricColors.stress)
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
        leadingContent = { IconBadge(icon ?: Icons.Filled.Notifications, MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun ToggleRow(icon: ImageVector, color: Color, title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { IconBadge(icon, color) },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = { Switch(checked, onChange) },
    )
}

@Composable
private fun InfoRow(icon: ImageVector, color: Color, title: String, detail: String) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { IconBadge(icon, color) },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
    )
}

private fun pickQuietHours(ctx: Context, changed: () -> Unit) {
    val s = Prefs.quietStart(ctx)
    val e = Prefs.quietEnd(ctx)
    TimePickerDialog(ctx, { _, sh, sm ->
        TimePickerDialog(ctx, { _, eh, em ->
            Prefs.setQuietHours(ctx, sh * 60 + sm, eh * 60 + em)
            Prefs.setQuietOn(ctx, true)
            changed()
        }, e / 60, e % 60, true).apply { setTitle("Quiet hours end") }.show()
    }, s / 60, s % 60, true).apply { setTitle("Quiet hours start") }.show()
}
