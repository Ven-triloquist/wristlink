package dev.wristlink

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import dev.wristlink.ui.WristLinkApp
import dev.wristlink.ui.WristLinkTheme

class MainActivity : ComponentActivity() {

    /** Bumped on every resume, so permission/access changes made in Settings show up right away. */
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WatchLink.init(this)
        enableEdgeToEdge()
        setContent {
            WristLinkTheme {
                WristLinkApp(resumeTick.intValue)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The app is in the foreground here, so Android allows (re)starting the background link.
        WatchService.ensureRunning(this)
        WatchLink.syncIfStale(this)
        resumeTick.intValue++
    }
}
