package dev.wristlink

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wristlink.ui.WristLinkTheme

/** Full-screen "your watch is looking for this phone" with a big Stop button, also over the lock screen. */
class FindPhoneActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        setContent {
            WristLinkTheme {
                val ringing = FindPhone.ringing
                // Stopped from the watch, the notification or the timeout: close this screen too.
                LaunchedEffect(ringing) { if (!ringing) finish() }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(R.string.fp_title), style = MaterialTheme.typography.headlineMedium,
                            textAlign = TextAlign.Center)
                        Text(stringResource(R.string.fp_text), style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(
                            onClick = { FindPhone.stop(); finish() },
                            modifier = Modifier.fillMaxWidth().height(96.dp),
                        ) { Text(stringResource(R.string.stop), fontSize = 28.sp) }
                    }
                }
            }
        }
    }
}
