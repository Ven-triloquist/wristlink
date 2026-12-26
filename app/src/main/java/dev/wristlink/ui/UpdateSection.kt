package dev.wristlink.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.wristlink.R
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import dev.wristlink.Prefs
import dev.wristlink.Setup
import dev.wristlink.Updater

/**
 * Settings → Updates: check, download and install a new version from inside the app.
 * [refresh] changes on every resume (see MainActivity), so the install permission is read again
 * after a trip to Android's "Install unknown apps" screen.
 */
@Composable
fun UpdateSection(version: String, refresh: Int) {
    val ctx = LocalContext.current
    val st = Updater.state.value
    val mayInstall = remember(refresh, st) { ctx.packageManager.canRequestPackageInstalls() }

    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
        Text(
            stringResource(R.string.updates_body, version), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        when (st) {
            is Updater.State.Available -> Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(Gradients.update)).padding(16.dp),
            ) {
                Text(
                    stringResource(R.string.update_available, st.release.version), color = OnGradient.text,
                    fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
                )
                val notes = st.release.notes.lines().filter { it.isNotBlank() }.take(6).joinToString("\n").take(600)
                if (notes.isNotBlank()) {
                    Text(
                        notes.replace("**", ""), color = OnGradient.text, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (!mayInstall) {
                    Text(
                        stringResource(R.string.allow_installs), color = OnGradient.text, fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp),
                    )
                }
                Button(
                    onClick = {
                        if (ctx.packageManager.canRequestPackageInstalls()) Updater.update(ctx, st.release)
                        else ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Ink),
                    modifier = Modifier.padding(top = 12.dp),
                ) { Text(stringResource(if (mayInstall) R.string.update_now else R.string.allow_installs_button)) }
            }
            is Updater.State.Downloading -> Column {
                Text(stringResource(R.string.downloading_update, st.release.version, st.percent), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { st.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
            Updater.State.Installing -> Column {
                Busy(stringResource(R.string.installing_update))
                TextButton(onClick = { Updater.installAgain() }) { Text(stringResource(R.string.installing_stuck)) }
            }
            Updater.State.Checking -> Busy(stringResource(R.string.checking_updates))
            Updater.State.UpToDate -> {
                Text(stringResource(R.string.up_to_date), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                OutlinedButton(onClick = { Updater.check(ctx) }, modifier = Modifier.padding(top = 6.dp)) { Text(stringResource(R.string.check_updates)) }
            }
            is Updater.State.Failed -> {
                Text(stringResource(R.string.update_failed, st.message), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { Updater.check(ctx) }, modifier = Modifier.padding(top = 6.dp)) { Text(stringResource(R.string.check_updates)) }
            }
            Updater.State.Idle -> Button(onClick = { Updater.check(ctx) }) { Text(stringResource(R.string.check_updates)) }
        }
        var notify by remember { mutableStateOf(Prefs.updateNotify(ctx)) }
        val blocked = remember(refresh) { !Setup.hasPostNotifications(ctx) }
        fun set(on: Boolean) { notify = on; Prefs.setUpdateNotify(ctx, on) }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).toggleable(notify, role = Role.Switch, onValueChange = ::set), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(stringResource(R.string.update_notify), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(when { !notify -> R.string.update_notify_off; blocked -> R.string.update_notify_blocked; else -> R.string.update_notify_on }),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(notify, onCheckedChange = null)
        }
        TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.RELEASES))) }) {
            Text(stringResource(R.string.open_github))
        }
    }
}

@Composable
private fun Busy(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
