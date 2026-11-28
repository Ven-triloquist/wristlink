package dev.wristlink.ui

import android.Manifest
import android.app.TimePickerDialog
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.wristlink.Ido
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.Setup
import dev.wristlink.WatchLink

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(refresh: Int, changed: () -> Unit, onOpen: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { changed() }

    val hasBluetooth = Setup.hasBluetooth(ctx)
    val hasAccess = Setup.hasNotificationAccess(ctx)
    val veryFit = Setup.veryFitForwards(ctx)
    val forwarding = Prefs.forwarding(ctx)
    val openAccess = { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }

    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeTopAppBar(title = { Text("WristLink") }, scrollBehavior = scroll) },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { StatusCard(forwarding) }
            item { TodayHealthCard(refresh) { onOpen(Screen.HEALTH) } }

            if (!hasBluetooth || !hasAccess || veryFit || (forwarding && !Setup.hasPostNotifications(ctx))) {
                item {
                    SectionCard("Finish setup") {
                        SetupStep(hasBluetooth, "Bluetooth access", "Needed to talk to the watch", "Allow") {
                            permission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                        SetupStep(hasAccess, "Notification access", "Lets WristLink read notifications to forward", "Open", openAccess)
                        if (veryFit) {
                            SetupStep(false, "Turn off VeryFit’s access", "Otherwise every notification arrives twice", "Open", openAccess)
                        }
                        if (forwarding && !Setup.hasPostNotifications(ctx)) {
                            SetupStep(false, "Status notification", "Optional: shows the connection in the status bar", "Allow") {
                                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    }
                }
            }

            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Forward notifications", fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text("Keeps the watch connected in the background") },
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
                }
            }

            item {
                SectionCard(null) {
                    NavRow(Icons.Filled.Notifications, "Apps", "${Prefs.apps(ctx).size} apps forward to the watch") { onOpen(Screen.APPS) }
                    HorizontalDivider()
                    val quietOn = Prefs.quietOn(ctx)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(painterResource(R.drawable.ic_moon), null, Modifier.size(24.dp)) },
                        headlineContent = { Text("Quiet hours") },
                        supportingContent = {
                            Text("${Setup.hm(Prefs.quietStart(ctx))} – ${Setup.hm(Prefs.quietEnd(ctx))}" +
                                if (quietOn) "" else " (off)")
                        },
                        trailingContent = { Switch(quietOn, { Prefs.setQuietOn(ctx, it); changed() }) },
                        modifier = Modifier.clickable { pickQuietHours(ctx, changed) },
                    )
                    HorizontalDivider()
                    val calls = Prefs.forwardCalls(ctx)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(Icons.Filled.Call, null) },
                        headlineContent = { Text("Incoming calls") },
                        supportingContent = { Text("Show the caller on the watch") },
                        trailingContent = { Switch(calls, { Prefs.setForwardCalls(ctx, it); changed() }) },
                    )
                    HorizontalDivider()
                    NavRow(Icons.Filled.Build, "Advanced", "Log, test tools, icon tour") { onOpen(Screen.ADVANCED) }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(forwarding: Boolean) {
    val state = WatchLink.state
    val scheme = MaterialTheme.colorScheme
    val (label, color) = when (state) {
        WatchLink.State.CONNECTED -> "Connected" to scheme.primary
        WatchLink.State.CONNECTING -> "Connecting…" to scheme.tertiary
        WatchLink.State.DISCONNECTED -> (if (forwarding) "Searching for the watch…" else "Not connected") to scheme.outline
    }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(56.dp).background(scheme.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_watch), null, Modifier.size(30.dp), tint = scheme.onSecondaryContainer)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(Ido.DEVICE_NAME, style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(color, CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
            }
            WatchLink.battery?.takeIf { state == WatchLink.State.CONNECTED }?.let { pct ->
                Column(horizontalAlignment = Alignment.End) {
                    Text("$pct%", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.size(4.dp))
                    LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.width(52.dp))
                }
            }
        }
        if (WatchLink.otherAppActive) {
            Row(
                Modifier.fillMaxWidth().background(scheme.errorContainer).padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Warning, null, tint = scheme.onErrorContainer)
                Spacer(Modifier.width(12.dp))
                Text(
                    "VeryFit is also using the watch. Force-stop it so notifications don’t arrive twice.",
                    color = scheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
fun SectionCard(title: String?, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                title, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp),
            )
        }
        content()
    }
}

@Composable
private fun SetupStep(done: Boolean, title: String, detail: String, action: String, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            if (done) Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
            else Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error)
        },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = { if (!done) FilledTonalButton(onClick = onClick) { Text(action) } },
    )
}

@Composable
private fun NavRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

private fun pickQuietHours(ctx: android.content.Context, changed: () -> Unit) {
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
