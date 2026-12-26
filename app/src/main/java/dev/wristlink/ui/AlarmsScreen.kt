package dev.wristlink.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wristlink.IdoV3
import dev.wristlink.R
import dev.wristlink.WatchLink
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/** The watch's own alarms (it vibrates on the wrist; the phone isn't needed). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmsScreen(onBack: () -> Unit) {
    val connected = WatchLink.state == WatchLink.State.CONNECTED
    val alarms = WatchLink.alarms
    var editing by remember { mutableStateOf<IdoV3.Alarm?>(null) }
    LaunchedEffect(connected) { if (connected) WatchLink.readAlarms() }

    fun replace(a: IdoV3.Alarm) {
        val list = alarms ?: return
        WatchLink.saveAlarms(list.map { if (it.id == a.id) a else it })
    }

    val used = alarms?.filter { it.used }.orEmpty().sortedBy { it.hour * 60 + it.minute }
    val free = alarms?.firstOrNull { !it.used }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.alarms)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
        floatingActionButton = {
            if (connected && free != null) ExtendedFloatingActionButton(
                onClick = { editing = free.copy(used = true, on = true, hour = 7, minute = 0, days = 0, name = "") },
                icon = { Icon(Icons.Filled.Add, null) }, text = { Text(stringResource(R.string.alarm_add)) },
            )
        },
    ) { pad ->
        when {
            !connected || alarms == null -> Box(Modifier.padding(pad).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(if (connected) R.string.alarms_reading else R.string.on_watch_offline), textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            used.isEmpty() -> Box(Modifier.padding(pad).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.alarms_none), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(
                Modifier.padding(pad).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(used, key = { it.id }) { a ->
                    PlainCard(Modifier.fillMaxWidth().clickable { editing = a }) {
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("%02d:%02d".format(a.hour, a.minute), fontSize = 40.sp, fontWeight = FontWeight.Light,
                                    color = if (a.on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(listOf(a.name, daysText(a.days)).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(a.on, { replace(a.copy(on = it)) })
                        }
                    }
                }
            }
        }
    }

    editing?.let { a ->
        AlarmDialog(a, isNew = alarms?.firstOrNull { it.id == a.id }?.used != true,
            onSave = { replace(it); editing = null },
            onDelete = { replace(a.copy(used = false, on = false)); editing = null },
            onDismiss = { editing = null })
    }
}

@Composable
private fun daysText(days: Int): String {
    if (days == 0) return stringResource(R.string.alarm_once)
    if (days == 0x7F) return stringResource(R.string.every_day)
    if (days == 0x1F) return stringResource(R.string.weekdays)
    if (days == 0x60) return stringResource(R.string.weekends)
    return DayOfWeek.entries.filterIndexed { i, _ -> (days and (1 shl i)) != 0 }
        .joinToString(" ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlarmDialog(start: IdoV3.Alarm, isNew: Boolean, onSave: (IdoV3.Alarm) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var a by remember { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (isNew) R.string.alarm_add else R.string.alarm_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = {
                    TimePickerDialog(ctx, { _, h, m -> a = a.copy(hour = h, minute = m) }, a.hour, a.minute, true).show()
                }, modifier = Modifier.fillMaxWidth()) {
                    Text("%02d:%02d".format(a.hour, a.minute), fontSize = 32.sp, fontWeight = FontWeight.Light)
                }
                Text(stringResource(R.string.alarm_repeat), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to R.string.alarm_once, 0x1F to R.string.weekdays, 0x7F to R.string.every_day).forEach { (days, label) ->
                        FilterChip(selected = a.days == days, onClick = { a = a.copy(days = days) }, label = { Text(stringResource(label)) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayOfWeek.entries.forEachIndexed { i, d ->
                        val bit = 1 shl i
                        FilterChip(
                            selected = (a.days and bit) != 0,
                            onClick = { a = a.copy(days = a.days xor bit) },
                            label = { Text(d.getDisplayName(TextStyle.NARROW, Locale.getDefault())) },
                        )
                    }
                }
                Text(if (a.days == 0) stringResource(R.string.alarm_repeat_once_hint) else daysText(a.days),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = a.name, onValueChange = { if (it.toByteArray().size <= 23) a = a.copy(name = it) },
                    label = { Text(stringResource(R.string.alarm_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(a.copy(used = true, on = true)) }) { Text(stringResource(R.string.save)) } },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}
