package dev.wristlink.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import dev.wristlink.health.HealthDb
import dev.wristlink.health.LogImport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wristlink.Ido
import dev.wristlink.Prefs
import dev.wristlink.Setup
import dev.wristlink.WatchLink
import dev.wristlink.parseHex

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvancedScreen(@Suppress("UNUSED_PARAMETER") refresh: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val connected = WatchLink.state == WatchLink.State.CONNECTED
    val forwarding = Prefs.forwarding(ctx)
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    var message by remember { mutableStateOf("Hello from WristLink 👋") }
    var iconText by remember { mutableStateOf("%04x".format(Prefs.defaultIcon(ctx))) }
    var raw by remember { mutableStateOf("") }
    val icon = iconText.trim().toIntOrNull(16)?.takeIf { it in 0..0xFFFF }

    // Workouts the watch sent before WristLink could read them are still in an old log.
    val scope = rememberCoroutineScope()
    fun importLog(read: () -> String?) = scope.launch {
        val n = withContext(Dispatchers.IO) {
            val text = try { read() } catch (e: Exception) { null } ?: return@withContext -1
            LogImport.workouts(text).onEach { HealthDb.get(ctx).addWorkout(it) }.size
        }
        toast(when (n) {
            -1 -> "Couldn't read that log"
            0 -> "No watch workouts found in that log"
            else -> "Imported $n watch workout(s). They're in Exercise → Done recently."
        })
    }
    val pickLog = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importLog { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Advanced") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ToolCard("Connection") {
                    Text(
                        when {
                            forwarding -> "Managed automatically while forwarding is on."
                            connected -> "Connected."
                            else -> "Not connected."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!forwarding) {
                            Button(onClick = {
                                if (WatchLink.state == WatchLink.State.DISCONNECTED) WatchLink.connect() else WatchLink.disconnect("Disconnect tapped")
                            }) { Text(if (WatchLink.state == WatchLink.State.DISCONNECTED) "Connect" else "Disconnect") }
                        }
                        FilledTonalButton(enabled = connected, onClick = { WatchLink.requestStatus() }) { Text("Status") }
                        FilledTonalButton(enabled = connected, onClick = { WatchLink.readSwitches() }) { Text("Switches") }
                        FilledTonalButton(enabled = connected, onClick = { WatchLink.send(Ido.setTime(), "set time") }) { Text("Set time") }
                    }
                }
            }

            item {
                ToolCard("Test notification") {
                    OutlinedTextField(message, { message = it }, label = { Text("Message") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        iconText, { iconText = it }, label = { Text("Icon ID (hex)") }, singleLine = true,
                        isError = icon == null, modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = connected && icon != null, onClick = {
                            WatchLink.forward("WristLink", "Test", message.ifBlank { "Hello from WristLink" }, icon!!)
                        }) { Text("Send test") }
                        TextButton(enabled = icon != null, onClick = {
                            Prefs.setDefaultIcon(ctx, icon!!)
                            toast("Apps without their own icon now use %04x".format(icon))
                        }) { Text("Use for all other apps") }
                    }
                }
            }

            item {
                ToolCard("Icon tour") {
                    Text(
                        "Sends one test notification per icon your watch knows (${WatchLink.icons.size}), 6 s apart, " +
                            "each labelled with its ID. Then set the right icon per app under Apps.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(enabled = connected && WatchLink.icons.isNotEmpty(), onClick = {
                        if (WatchLink.tourRunning) WatchLink.stopIconTour() else WatchLink.startIconTour()
                    }) { Text(if (WatchLink.tourRunning) "Stop tour" else "Start tour") }
                }
            }

            item {
                ToolCard("Raw command") {
                    OutlinedTextField(
                        raw, { raw = it }, label = { Text("Hex bytes, e.g. 02 01") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FilledTonalButton(enabled = connected, onClick = {
                        val bytes = parseHex(raw)
                        if (bytes == null) toast("Not valid hex") else WatchLink.send(bytes, "raw")
                    }) { Text("Send") }
                }
            }

            item {
                ToolCard("Log") {
                    Text(
                        "Everything the watch sends, also while VeryFit uses it. Button presses on the watch show up as “WATCH EVENT”.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = {
                            try { toast("Saved to Downloads/" + Setup.saveLog(ctx)) } catch (e: Exception) { toast("Couldn't save: ${e.message}") }
                        }) { Text("Save") }
                        OutlinedButton(onClick = {
                            ctx.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("WristLink log", WatchLink.logText()))
                            toast("Log copied")
                        }) { Text("Copy") }
                        OutlinedButton(onClick = { WatchLink.clearLog() }) { Text("Clear") }
                    }
                    Text(
                        "Import watch workouts from an older log, saved or copied, for workouts the watch sent before WristLink could read them.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedButton(onClick = { pickLog.launch(arrayOf("text/*")) }) { Text("Import from file") }
                        OutlinedButton(onClick = {
                            importLog {
                                ctx.getSystemService(ClipboardManager::class.java).primaryClip
                                    ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
                            }
                        }) { Text("Import copied log") }
                    }
                }
            }

            // Newest first.
            items(WatchLink.recentEntries(300).asReversed()) { line ->
                Text(line, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
            }
        }
    }
}

@Composable
private fun ToolCard(title: String, content: @Composable () -> Unit) {
    PlainCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
