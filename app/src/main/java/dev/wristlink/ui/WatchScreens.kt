package dev.wristlink.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.wristlink.Ido
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.Setup
import dev.wristlink.WatchLink
import kotlin.math.roundToInt

private const val ON: Byte = 0xAA.toByte()
private const val OFF: Byte = 0x55
private fun flag(on: Boolean) = if (on) ON else OFF
private fun ByteArray.u(i: Int) = this[i].toInt() and 0xFF

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SubScreen(title: String, onBack: () -> Unit, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(title) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } })
    }, content = content)
}

@Composable
internal fun SwitchLine(title: String, detail: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { Switch(checked, onChange, enabled = enabled) },
    )
}

@Composable
internal fun SliderLine(label: String, value: Int, range: IntRange, step: Int, enabled: Boolean, onDone: (Int) -> Unit) {
    var v by remember(value) { mutableStateOf(value.toFloat()) }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(label.format(v.roundToInt()), style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = v, onValueChange = { v = it }, onValueChangeFinished = { onDone(v.roundToInt()) }, enabled = enabled,
            valueRange = range.first.toFloat()..range.last.toFloat(), steps = (range.last - range.first) / step - 1,
        )
    }
}

@Composable
internal fun SetupSection(title: String, content: @Composable () -> Unit) {
    PlainCard(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp))
        content()
        Box(Modifier.padding(bottom = 8.dp))
    }
}

/** All-day measurements and alerts the watch does by itself (heart rate, stress, SpO2). */
@Composable
fun WatchHealthScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val connected = WatchLink.state == WatchLink.State.CONNECTED
    var hr by remember { mutableStateOf(Prefs.watchHr(ctx)) }
    var stress by remember { mutableStateOf(Prefs.watchStress(ctx)) }
    var spo2 by remember { mutableStateOf(Prefs.watchSpo2(ctx)) }

    fun pushHr(b: ByteArray) { if (WatchLink.sendSetting(Ido.heartRatePacket(b), "heart rate settings")) { hr = b; Prefs.setWatchHr(ctx, b) } }
    fun pushStress(b: ByteArray) { if (WatchLink.sendSetting(Ido.stressPacket(b), "stress settings")) { stress = b; Prefs.setWatchStress(ctx, b) } }
    fun pushSpo2(b: ByteArray) { if (WatchLink.sendSetting(Ido.spo2Packet(b), "SpO2 settings")) { spo2 = b; Prefs.setWatchSpo2(ctx, b) } }
    fun ByteArray.with(vararg changes: Pair<Int, Int>) = copyOf().also { c -> changes.forEach { (i, v) -> c[i] = v.toByte() } }

    SubScreen(stringResource(R.string.watch_health), onBack) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(stringResource(if (connected) R.string.watch_health_intro else R.string.on_watch_offline),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                SetupSection(stringResource(R.string.heart_rate)) {
                    val allDay = hr[0] == ON
                    SwitchLine(stringResource(R.string.wh_allday_hr), stringResource(R.string.wh_allday_hr_detail), allDay, connected) {
                        // The official app switches both alerts with the measurement.
                        pushHr(hr.with(0 to flag(it).toInt(), 2 to flag(it).toInt(), 3 to flag(it).toInt()))
                    }
                    SwitchLine(stringResource(R.string.wh_high_alert), null, hr[2] == ON, connected && allDay) { pushHr(hr.with(2 to flag(it).toInt())) }
                    SliderLine(stringResource(R.string.wh_high_value), hr.u(4), 100..180, 5, connected && allDay && hr[2] == ON) { pushHr(hr.with(4 to it)) }
                    SwitchLine(stringResource(R.string.wh_low_alert), null, hr[3] == ON, connected && allDay) { pushHr(hr.with(3 to flag(it).toInt())) }
                    SliderLine(stringResource(R.string.wh_low_value), hr.u(5), 30..70, 5, connected && allDay && hr[3] == ON) { pushHr(hr.with(5 to it)) }
                }
            }
            item {
                SetupSection(stringResource(R.string.stress)) {
                    val on = stress[5] == ON
                    SwitchLine(stringResource(R.string.wh_stress_reminder), stringResource(R.string.wh_stress_reminder_detail,
                        Setup.hm(stress.u(1) * 60 + stress.u(2)), Setup.hm(stress.u(3) * 60 + stress.u(4))), on, connected) {
                        pushStress(stress.with(5 to flag(it).toInt()))
                    }
                    val interval = stress.u(7) or (stress.u(8) shl 8)
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(30, 60, 90, 120).forEach { m ->
                            FilterChip(selected = interval == m, enabled = connected && on,
                                onClick = { pushStress(stress.with(7 to (m and 0xFF), 8 to (m shr 8))) },
                                label = { Text(stringResource(R.string.minutes_n, m)) })
                        }
                    }
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(stringResource(R.string.wh_stress_hours)) },
                        supportingContent = { Text("${Setup.hm(stress.u(1) * 60 + stress.u(2))} – ${Setup.hm(stress.u(3) * 60 + stress.u(4))}") },
                        modifier = Modifier.clickable(enabled = connected && on) {
                            TimePickerDialog(ctx, { _, sh, sm ->
                                TimePickerDialog(ctx, { _, eh, em -> pushStress(stress.with(1 to sh, 2 to sm, 3 to eh, 4 to em)) },
                                    stress.u(3), stress.u(4), true).apply { setTitle(ctx.getString(R.string.until)) }.show()
                            }, stress.u(1), stress.u(2), true).apply { setTitle(ctx.getString(R.string.from)) }.show()
                        },
                    )
                }
            }
            item {
                SetupSection(stringResource(R.string.blood_oxygen)) {
                    val allDay = spo2[0] == ON
                    SwitchLine(stringResource(R.string.wh_allday_spo2), stringResource(R.string.wh_allday_spo2_detail), allDay, connected) {
                        pushSpo2(spo2.with(0 to flag(it).toInt(), 5 to flag(it).toInt()))
                    }
                    SwitchLine(stringResource(R.string.wh_spo2_alert), null, spo2[5] == ON, connected && allDay) { pushSpo2(spo2.with(5 to flag(it).toInt())) }
                    SliderLine(stringResource(R.string.wh_spo2_value), spo2.u(6), 80..95, 1, connected && allDay && spo2[5] == ON) { pushSpo2(spo2.with(6 to it)) }
                }
            }
        }
    }
}

/** Names for the watch page IDs seen so far. */
@Composable
private fun pageName(id: Int): String = when (id) {
    0x11 -> stringResource(R.string.page_health)
    0x01 -> stringResource(R.string.steps)
    0x10 -> stringResource(R.string.page_training)
    0x02 -> stringResource(R.string.heart_rate)
    0x0D -> stringResource(R.string.stress)
    0x03 -> stringResource(R.string.sleep)
    0x06 -> stringResource(R.string.music_control)
    0x0A -> stringResource(R.string.page_weather)
    else -> stringResource(R.string.page_other, "%02x".format(id))
}

/** Which pages you see when swiping on the watch, and in what order. */
@Composable
fun WatchPagesScreen(onBack: () -> Unit) {
    val connected = WatchLink.state == WatchLink.State.CONNECTED
    val pages = WatchLink.pages
    LaunchedEffect(connected) { if (connected) WatchLink.readPages() }
    var order by remember(pages) { mutableStateOf(pages?.ids.orEmpty()) }
    var shown by remember(pages) { mutableStateOf(pages?.let { it.ids.take(it.shown).toSet() }.orEmpty()) }

    SubScreen(stringResource(R.string.watch_pages), onBack) { pad ->
        if (!connected || pages == null) {
            Box(Modifier.padding(pad).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(if (connected) R.string.on_watch_reading else R.string.on_watch_offline),
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@SubScreen
        }
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Text(stringResource(R.string.watch_pages_intro), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
            }
            itemsIndexed(order, key = { _, id -> id }) { i, id ->
                PlainCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 4.dp)) {
                        Checkbox(id in shown, { on -> shown = if (on) shown + id else shown - id })
                        Text(pageName(id), Modifier.weight(1f))
                        IconButton(enabled = i > 0, onClick = { order = order.toMutableList().also { it.add(i - 1, it.removeAt(i)) } }) {
                            Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.move_up))
                        }
                        IconButton(enabled = i < order.size - 1, onClick = { order = order.toMutableList().also { it.add(i + 1, it.removeAt(i)) } }) {
                            Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.move_down))
                        }
                    }
                }
            }
            item {
                val visible = order.filter { it in shown }
                Button(
                    onClick = { WatchLink.savePages(visible, order) }, enabled = visible.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) { Text(stringResource(R.string.save)) }
                SaveLine(setOf(R.string.watch_pages), Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** Known face file names → what the official app calls them. */
fun faceName(file: String): String = when (file.substringBefore('.')) {
    "f301" -> "Dark tone"
    "w294" -> "Dazzling Tri-Domain"
    else -> file.substringBefore('.')
}
