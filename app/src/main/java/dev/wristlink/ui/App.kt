package dev.wristlink.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.wristlink.WatchLink
import dev.wristlink.health.HealthSync

/** Material You colours from the phone's wallpaper (Android 12+, so always available here). */
@Composable
fun WristLinkTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialTheme(colorScheme = scheme, content = content)
}

enum class Screen { HOME, APPS, ADVANCED, HEALTH }

@Composable
fun WristLinkApp(resumeTick: Int) {
    // Redraw whenever the watch link reports a change (state, battery, log line).
    var linkTick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val listener: () -> Unit = { linkTick++ }
        WatchLink.addListener(listener)
        HealthSync.onUpdated = listener
        onDispose {
            WatchLink.removeListener(listener)
            HealthSync.onUpdated = null
        }
    }
    var localTick by remember { mutableIntStateOf(0) }
    val refresh = linkTick + resumeTick + localTick
    val changed: () -> Unit = { localTick++ }

    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }

    when (screen) {
        Screen.HOME -> HomeScreen(refresh, changed, onOpen = { screen = it })
        Screen.APPS -> AppsScreen(onBack = { screen = Screen.HOME; changed() })
        Screen.ADVANCED -> AdvancedScreen(refresh, onBack = { screen = Screen.HOME })
        Screen.HEALTH -> HealthScreen(refresh, onBack = { screen = Screen.HOME })
    }
}
