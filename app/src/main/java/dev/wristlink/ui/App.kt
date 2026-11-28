package dev.wristlink.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.wristlink.R
import dev.wristlink.WatchLink
import dev.wristlink.health.HealthSync

enum class Tab { TODAY, WATCH, SETTINGS }
enum class Screen { TABS, APPS, ADVANCED, HEALTH }

@Composable
fun WristLinkApp(resumeTick: Int) {
    // Redraw whenever the watch link reports a change (state, battery, log line) or a sync finishes.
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

    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    var screen by rememberSaveable { mutableStateOf(Screen.TABS) }
    BackHandler(enabled = screen != Screen.TABS || tab != Tab.TODAY) {
        if (screen != Screen.TABS) screen = Screen.TABS else tab = Tab.TODAY
    }

    when (screen) {
        Screen.APPS -> AppsScreen(onBack = { screen = Screen.TABS; changed() })
        Screen.ADVANCED -> AdvancedScreen(refresh, onBack = { screen = Screen.TABS })
        Screen.HEALTH -> HealthScreen(refresh, onBack = { screen = Screen.TABS })
        Screen.TABS -> Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    NavigationBarItem(
                        selected = tab == Tab.TODAY, onClick = { tab = Tab.TODAY },
                        icon = { Icon(Icons.Filled.Favorite, null) }, label = { Text(stringResource(R.string.tab_today)) }, colors = navColors(),
                    )
                    NavigationBarItem(
                        selected = tab == Tab.WATCH, onClick = { tab = Tab.WATCH },
                        icon = { Icon(painterResource(R.drawable.ic_watch), null, Modifier.size(24.dp)) }, label = { Text(stringResource(R.string.tab_watch)) }, colors = navColors(),
                    )
                    NavigationBarItem(
                        selected = tab == Tab.SETTINGS, onClick = { tab = Tab.SETTINGS },
                        icon = { Icon(Icons.Filled.Settings, null) }, label = { Text(stringResource(R.string.tab_settings)) }, colors = navColors(),
                    )
                }
            },
        ) { pad ->
            val m = Modifier.padding(pad)
            when (tab) {
                Tab.TODAY -> TodayTab(refresh, m, onOpenDetails = { screen = Screen.HEALTH }, onOpenWatch = { tab = Tab.WATCH })
                Tab.WATCH -> WatchTab(refresh, changed, m, onOpenApps = { screen = Screen.APPS })
                Tab.SETTINGS -> SettingsTab(refresh, changed, m, onOpenAdvanced = { screen = Screen.ADVANCED })
            }
        }
    }
}

@Composable
private fun navColors() = NavigationBarItemDefaults.colors(
    indicatorColor = MaterialTheme.colorScheme.primary,
    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
    selectedTextColor = MaterialTheme.colorScheme.primary,
)
