package dev.wristlink

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import dev.wristlink.ui.WristLinkApp
import dev.wristlink.ui.WristLinkTheme
import dev.wristlink.widget.Widgets

class MainActivity : ComponentActivity() {

    /** Bumped on every resume, so permission/access changes made in Settings show up right away. */
    private val resumeTick = mutableIntStateOf(0)

    /** Bumped when the update notification opened the app: show Settings → Updates. */
    private val openUpdates = mutableIntStateOf(0)

    /** Page to open because its notification was tapped; the app clears it once it's open. */
    private val openRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WatchLink.init(this)
        // Delete a leftover update APK (unless one is being installed right now).
        if (Updater.state.value !is Updater.State.Downloading && Updater.state.value != Updater.State.Installing) Updater.cleanup(this)
        Updater.schedule(this)
        Advice.schedule(this)
        Widgets.publishPreviews(applicationContext)
        if (savedInstanceState == null) handleOpen(intent)
        enableEdgeToEdge()
        setContent {
            WristLinkTheme {
                WristLinkApp(resumeTick.intValue, openUpdates.intValue, openRoute.value) { openRoute.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpen(intent)
    }

    private fun handleOpen(intent: Intent?) {
        intent?.getStringExtra(EXTRA_ROUTE)?.let { openRoute.value = it; intent.removeExtra(EXTRA_ROUTE) }
        if (intent == null || intent.getStringExtra(Updater.EXTRA_OPEN) != Updater.OPEN_UPDATES) return
        intent.removeExtra(Updater.EXTRA_OPEN)
        openUpdates.intValue++
        Updater.check(this) // fresh answer from GitHub for the Updates card
    }

    override fun onResume() {
        super.onResume()
        // The app is in the foreground here, so Android allows (re)starting the background link.
        WatchService.ensureRunning(this)
        WatchLink.syncIfStale(this)
        Updater.checkNowAndThen(this)
        resumeTick.intValue++
    }

    /** Goals, language or your details may have changed in the app. */
    override fun onPause() {
        super.onPause()
        Widgets.update(applicationContext)
    }

    companion object {
        const val EXTRA_ROUTE = "route"
        /** The Today tab itself, with no page on top. */
        const val ROUTE_TODAY = ""
    }
}
