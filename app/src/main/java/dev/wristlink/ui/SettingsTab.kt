package dev.wristlink.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.wristlink.Prefs
import dev.wristlink.WatchLink
import dev.wristlink.health.HealthSync
import kotlin.math.roundToInt

@Composable
fun SettingsTab(@Suppress("UNUSED_PARAMETER") refresh: Int, changed: () -> Unit, modifier: Modifier, onOpenAdvanced: () -> Unit) {
    val ctx = LocalContext.current
    var editGoal by remember { mutableStateOf(false) }
    val version = remember {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
    }

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                SectionTitle("Health")
                SettingRow(Icons.Filled.Star, MetricColors.steps, "Daily step goal", "%,d steps".format(Prefs.stepGoal(ctx))) { editGoal = true }
                SettingRow(
                    Icons.Filled.Refresh, MetricColors.spo2, "Sync health data now",
                    if (WatchLink.state == WatchLink.State.CONNECTED) syncLabel(ctx) else "Connect the watch first",
                ) { if (!HealthSync.running) WatchLink.syncHealthNow() }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                SectionTitle("More")
                SettingRow(Icons.Filled.Build, MaterialTheme.colorScheme.secondary, "Advanced", "Log, test tools, icon tour", onOpenAdvanced)
                SettingRow(Icons.Filled.Info, MaterialTheme.colorScheme.primary, "About WristLink", "Version $version · releases on GitHub") {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Ven-triloquist/wristlink/releases")))
                }
            }
        }
        item {
            Text(
                "WristLink is an independent app and isn’t affiliated with Fitpolo, IDO or VeryFit.\nNo ads, no account, your data stays on this phone.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }

    if (editGoal) {
        var value by remember { mutableFloatStateOf(Prefs.stepGoal(ctx).toFloat()) }
        AlertDialog(
            onDismissRequest = { editGoal = false },
            title = { Text("Daily step goal") },
            text = {
                Column {
                    Text("%,d steps".format(value.roundToInt()), style = MaterialTheme.typography.headlineSmall)
                    Slider(value = value, onValueChange = { value = (it / 500).roundToInt() * 500f }, valueRange = 2000f..20000f)
                }
            },
            confirmButton = {
                TextButton(onClick = { Prefs.setStepGoal(ctx, value.roundToInt()); editGoal = false; changed() }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editGoal = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp))
}

@Composable
private fun SettingRow(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, title: String, detail: String, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { IconBadge(icon, color) },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
