package dev.wristlink.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.Updater
import dev.wristlink.WatchLink
import dev.wristlink.exercise.Library
import dev.wristlink.health.HealthSync

enum class Tab { TODAY, EXERCISE, WATCH, SETTINGS }

@Composable
fun WristLinkApp(resumeTick: Int, openUpdates: Int, openRoute: String?, onRouteOpened: () -> Unit) {
    // linkTick: the watch link reports a change (state, battery, log line), dozens of times during a sync, so only
    // for pages that show that. dataTick: new health data is stored, for pages that read the database.
    var linkTick by remember { mutableIntStateOf(0) }
    var dataTick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val listener: () -> Unit = { linkTick++ }
        WatchLink.addListener(listener)
        HealthSync.onUpdated = { dataTick++ }
        onDispose {
            WatchLink.removeListener(listener)
            HealthSync.onUpdated = null
        }
    }
    var localTick by remember { mutableIntStateOf(0) }
    val refresh = linkTick + resumeTick + localTick
    val data = dataTick + resumeTick + localTick
    val changed: () -> Unit = { localTick++ }

    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    // Full-screen pages on top of the tabs: "apps", "advanced", "metric/HEART", "exercise/<id>", "workout/<id>",
    // "play/<workout id>", "practice/<exercise id>", "breathe/<id>". Empty = the tabs.
    var stackText by rememberSaveable { mutableStateOf("") }
    val stack = stackText.split('|').filter { it.isNotEmpty() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Library.init(ctx)
    // Every tab and page keeps its scroll position and choices while another one is on top; a closed page starts fresh.
    val places = rememberSaveableStateHolder()
    // Raised when a message or widget opens a page, so it starts fresh (today), even if it was already open.
    var opened by rememberSaveable { mutableIntStateOf(0) }
    fun show(pages: List<String>) {
        stack.forEachIndexed { i, r -> if (pages.getOrNull(i) != r) places.removeState("$i:$opened:$r") }
        stackText = pages.joinToString("|")
    }
    fun open(route: String) = show(stack + route)
    fun back() { show(stack.dropLast(1)); changed() }
    BackHandler(enabled = stack.isNotEmpty() || tab != Tab.TODAY) {
        if (stack.isNotEmpty()) back() else tab = Tab.TODAY
    }

    // The update notification was tapped: straight to Settings → Updates.
    var scrollToUpdates by remember { mutableStateOf(false) }
    // Never out of a running workout or breathing session: the page opens when that is closed.
    val onPlayer = stack.lastOrNull()?.substringBefore('/') in setOf("play", "practice", "breathe")
    var updatesOpened by remember { mutableIntStateOf(0) }
    // Tapped during the session: also leave its "done" screen up until you close it.
    var waiting by remember { mutableStateOf(false) }
    val inSession = onPlayer && (sessionBusy.value || waiting)
    LaunchedEffect(openRoute, openUpdates, onPlayer) {
        waiting = onPlayer && sessionBusy.value && (openRoute != null || openUpdates > updatesOpened)
    }
    LaunchedEffect(openUpdates, inSession) {
        if (openUpdates > updatesOpened && !inSession) { updatesOpened = openUpdates; show(emptyList()); tab = Tab.SETTINGS; scrollToUpdates = true }
    }

    /** Sport to have ready on the Exercise tab (the widget's Walk button). */
    var startSport by remember { mutableStateOf<Int?>(null) }
    // A message or widget was tapped: straight to its page or tab, or to Today when it has none.
    LaunchedEffect(openRoute, inSession) {
        if (openRoute != null && !inSession) {
            when (openRoute.substringBefore('/')) {
                "" -> { show(emptyList()); tab = Tab.TODAY }
                "tab" -> { show(emptyList()); tab = Tab.valueOf(openRoute.substringAfter('/')) }
                "start" -> { show(emptyList()); tab = Tab.EXERCISE; startSport = openRoute.substringAfter('/').toIntOrNull() }
                else -> { show(emptyList()); opened++; show(listOf(openRoute)) }
            }
            onRouteOpened()
        }
    }

    val route = stack.lastOrNull()
    val arg = route?.substringAfter('/', "").orEmpty()
    // The bottom bar stays put; only what is above it belongs to one tab.
    if (route != null) places.SaveableStateProvider("${stack.lastIndex}:$opened:$route") { when {
        route == "apps" -> AppsScreen(onBack = ::back)
        route == "alarms" -> AlarmsScreen(onBack = ::back)
        route == "watch-health" -> WatchHealthScreen(onBack = ::back)
        route == "watch-pages" -> WatchPagesScreen(onBack = ::back)
        route == "watch-setup" -> WatchSetupScreen(onBack = ::back)
        route == "watch-reminders" -> EventRemindersScreen(onBack = ::back)
        route == "advanced" -> AdvancedScreen(refresh, onBack = ::back)
        route == "activities" -> ActivitiesScreen(data, onBack = ::back, onOpen = ::open)
        route.startsWith("activity/") -> arg.toLongOrNull()?.let { ActivityScreen(it, onBack = ::back, onOpen = ::open) } ?: back()
        route == "widgets" -> WidgetsScreen(onBack = ::back)
        route == "profile" -> ProfileScreen(onBack = ::back)
        route == "fitness" -> FitnessScreen(data, onBack = ::back, onOpen = ::open)
        route.startsWith("metric/") ->
            MetricScreen(Metric.valueOf(arg), data, onBack = ::back, onOpen = ::open)
        route.startsWith("exercise/") -> Library.exercise(arg)?.let { e ->
            ExerciseDetailScreen(e, onBack = ::back, onPractice = { open("practice/" + e.id) })
        } ?: back()
        route.startsWith("workout/") -> Library.workout(arg)?.let { w ->
            WorkoutScreen(w, onBack = ::back, onStart = { open("play/" + w.id) }, onOpenExercise = { open("exercise/$it") })
        } ?: back()
        route.startsWith("play/") -> Library.workout(arg)?.let { w -> WorkoutPlayer(w, onClose = ::back) } ?: back()
        route.startsWith("practice/") -> Library.exercise(arg)?.let { e ->
            WorkoutPlayer(Library.practice(e), onClose = ::back)
        } ?: back()
        route.startsWith("breathe/") -> Library.breathingPattern(arg)?.let { b -> BreathingPlayer(b, onClose = ::back) } ?: back()
    } } else {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    NavigationBarItem(
                        selected = tab == Tab.TODAY, onClick = { tab = Tab.TODAY },
                        icon = { Icon(painterResource(R.drawable.ic_heart), null, Modifier.size(24.dp)) }, label = { Text(stringResource(R.string.tab_today)) }, colors = navColors(),
                    )
                    NavigationBarItem(
                        selected = tab == Tab.EXERCISE, onClick = { tab = Tab.EXERCISE },
                        icon = { Icon(painterResource(R.drawable.ic_fitness), null, Modifier.size(24.dp)) }, label = { Text(stringResource(R.string.tab_exercise)) }, colors = navColors(),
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
            places.SaveableStateProvider(tab.name) { when (tab) {
                Tab.TODAY -> TodayTab(data, m, onOpenMetric = { open("metric/" + it.name) }, onOpenWatch = { tab = Tab.WATCH },
                    onOpenExercise = { open("activities") }, onOpenSettings = { tab = Tab.SETTINGS }, onOpen = ::open)
                Tab.EXERCISE -> ExerciseTab(data, m, startSport, onStartSportShown = { startSport = null }, onOpen = ::open)
                Tab.WATCH -> WatchTab(refresh, changed, m, onOpenApps = { open("apps") }, onOpen = { open(it) })
                Tab.SETTINGS -> SettingsTab(refresh, changed, m, onOpenAdvanced = { open("advanced") }, onOpenProfile = { open("profile") }, onOpenWidgets = { open("widgets") },
                    scrollToUpdates = scrollToUpdates, onScrolled = { scrollToUpdates = false })
            } }
        }
    }

    // Pop-up once per new version, on the tabs only (not over a workout), and not when the notification opened the app.
    val update = Updater.state.value
    var promptedFor by rememberSaveable { mutableStateOf("") }
    if (update is Updater.State.Available && stack.isEmpty() && openUpdates == 0 &&
        promptedFor != update.release.version && Prefs.updateDismissed(ctx) != update.release.version
    ) {
        val rel = update.release
        LaunchedEffect(rel.version) { Updater.markPrompted(ctx, rel.version) }
        UpdateDialog(
            rel,
            onUpdate = {
                promptedFor = rel.version
                if (ctx.packageManager.canRequestPackageInstalls()) Updater.update(ctx, rel)
                else { tab = Tab.SETTINGS; scrollToUpdates = true } // the Updates card explains the one-time permission
            },
            onLater = { promptedFor = rel.version; Prefs.setUpdateDismissed(ctx, rel.version) },
            onClose = { promptedFor = rel.version },
        )
    }
}

@Composable
private fun UpdateDialog(rel: Updater.Release, onUpdate: () -> Unit, onLater: () -> Unit, onClose: () -> Unit) {
    val notes = rel.notes.lines().map { it.trim().removePrefix("-").trim().replace("**", "") }
        .filter { it.isNotBlank() }.take(3)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.update_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.update_dialog_text, rel.version))
                notes.forEach {
                    Text("• " + it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        confirmButton = { TextButton(onClick = onUpdate) { Text(stringResource(R.string.update_now)) } },
        dismissButton = { TextButton(onClick = onLater) { Text(stringResource(R.string.update_later)) } },
    )
}

@Composable
private fun navColors() = NavigationBarItemDefaults.colors(
    indicatorColor = MaterialTheme.colorScheme.primary,
    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
    selectedTextColor = MaterialTheme.colorScheme.primary,
)
