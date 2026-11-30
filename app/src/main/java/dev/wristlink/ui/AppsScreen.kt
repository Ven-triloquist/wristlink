package dev.wristlink.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.wristlink.R
import dev.wristlink.Prefs
import dev.wristlink.WatchLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class AppInfo(val pkg: String, val label: String, val icon: ImageBitmap)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppInfo>?>(null) }
    var selected by remember { mutableStateOf(Prefs.apps(ctx)) }
    // Sort by the selection at opening time, so rows don't jump while ticking boxes.
    val initiallySelected = remember { Prefs.apps(ctx) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<AppInfo?>(null) }
    var iconTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { loadApps(ctx) } }

    fun toggle(pkg: String) {
        val on = pkg !in selected
        Prefs.setApp(ctx, pkg, on)
        selected = Prefs.apps(ctx)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.apps_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.search_apps)) }, singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Text(
                stringResource(R.string.apps_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            val list = apps
            if (list == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                val shown = list
                    .filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }
                    .sortedWith(compareBy<AppInfo> { it.pkg !in initiallySelected }.thenBy { it.label.lowercase() })
                LazyColumn(Modifier.fillMaxSize()) {
                    items(shown, key = { it.pkg }) { app ->
                        val on = app.pkg in selected
                        @Suppress("UNUSED_VARIABLE") val t = iconTick // re-read icon after edits
                        val icon = Prefs.iconFor(ctx, app.pkg)
                        ListItem(
                            leadingContent = { Image(app.icon, null, Modifier.size(40.dp)) },
                            headlineContent = { Text(app.label) },
                            supportingContent = {
                                if (on) AssistChip(
                                    onClick = { editing = app },
                                    label = { Text(stringResource(R.string.watch_icon, iconLabel(icon))) },
                                )
                            },
                            trailingContent = { Checkbox(checked = on, onCheckedChange = { toggle(app.pkg) }) },
                            modifier = Modifier.clickable { toggle(app.pkg) },
                        )
                    }
                }
            }
        }
    }

    editing?.let { app ->
        IconDialog(app.label, Prefs.iconFor(ctx, app.pkg), Prefs.appIcon(ctx, app.pkg) != null,
            onSave = { Prefs.setAppIcon(ctx, app.pkg, it); iconTick++; editing = null },
            onDismiss = { editing = null })
    }
}

/** "038d · WhatsApp" for icons we can name, otherwise the hex ID. */
fun iconLabel(id: Int): String = "%04x".format(id) + (Prefs.iconName(id)?.let { " · $it" } ?: "")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IconDialog(appLabel: String, current: Int, custom: Boolean, onSave: (Int?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("%04x".format(current)) }
    val parsed = text.trim().toIntOrNull(16)?.takeIf { it in 0..0xFFFF }
    val known = WatchLink.icons
    val tryTitle = stringResource(R.string.app_name)
    val tryText = stringResource(R.string.icon_try_text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.icon_dialog_title, appLabel)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (known.isEmpty()) {
                    Text(stringResource(R.string.icon_dialog_none))
                } else {
                    Text(
                        stringResource(R.string.icon_dialog_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        known.forEach { id ->
                            FilterChip(
                                selected = parsed == id,
                                onClick = {
                                    text = "%04x".format(id)
                                    // Show it on the watch right away, so picking is just looking.
                                    WatchLink.forward(tryTitle, "%04x".format(id), tryText, id)
                                },
                                label = {
                                    Text(iconLabel(id) + if (id in WatchLink.missingIcons) " ★" else "",
                                        fontFamily = FontFamily.Monospace)
                                },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    label = { Text(stringResource(R.string.icon_id)) }, isError = parsed == null,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(parsed) }, enabled = parsed != null) { Text(stringResource(R.string.save)) } },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                if (custom) TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.reset)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

@Suppress("DEPRECATION")
private fun loadApps(ctx: Context): List<AppInfo> {
    val pm = ctx.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(launcher, 0)
        .map { it.activityInfo.packageName }
        .distinct()
        .filter { it != ctx.packageName }
        .mapNotNull { pkg ->
            try {
                val info = pm.getApplicationInfo(pkg, 0)
                AppInfo(pkg, pm.getApplicationLabel(info).toString(), toBitmap(pm.getApplicationIcon(info)).asImageBitmap())
            } catch (e: Exception) {
                null
            }
        }
        .sortedBy { it.label.lowercase() }
}

private fun toBitmap(d: Drawable, size: Int = 96): Bitmap {
    val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    d.setBounds(0, 0, size, size)
    d.draw(Canvas(b))
    return b
}
