package dev.wristlink

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app updates from the public GitHub releases: checks the latest release, downloads its APK
 * into the app's cache, hands it to Android's installer and deletes it again. Nothing is left in
 * Downloads. Android refuses an APK signed with another key, and this class checks that too.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/Ven-triloquist/wristlink/releases/latest"
    const val RELEASES = "https://github.com/Ven-triloquist/wristlink/releases/latest"

    data class Release(val version: String, val notes: String, val apkUrl: String, val size: Long)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val percent: Int) : State
        data object Installing : State
        data class Failed(val message: String) : State
    }

    /** What the Settings screen and the home banner show. */
    val state = mutableStateOf<State>(State.Idle)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var lastRelease: Release? = null

    /** Writes to logcat and to WristLink's own log, so a failed update shows up in a saved log. */
    private fun log(msg: String) {
        Log.i("Updater", msg)
        WatchLink.log("Updater: $msg")
    }

    fun installed(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    /** True if [remote] (e.g. "0.5.0") is higher than [local] ("0.4.0"). */
    fun newer(remote: String, local: String): Boolean {
        val r = remote.split('.').map { it.toIntOrNull() ?: 0 }
        val l = local.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /** Asks GitHub for the latest release. [quiet]: background check, keeps errors out of sight. */
    fun check(ctx: Context, quiet: Boolean = false) {
        val app = ctx.applicationContext
        if (state.value is State.Downloading || state.value is State.Installing || state.value is State.Checking) return
        if (!quiet) state.value = State.Checking
        scope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { fetchLatest() } }
            val rel = result.getOrNull()
            if (rel != null) saveLatest(app, rel)
            if (quiet && (state.value is State.Downloading || state.value is State.Installing)) return@launch // started meanwhile
            state.value = when {
                rel == null -> {
                    log("update check failed: ${result.exceptionOrNull()?.message}")
                    if (quiet) state.value else State.Failed(result.exceptionOrNull()?.message ?: "?")
                }
                newer(rel.version, installed(app)) -> {
                    lastRelease = rel
                    log("update available: ${rel.version} (installed ${installed(app)})")
                    State.Available(rel)
                }
                else -> if (quiet) State.Idle else State.UpToDate
            }
        }
    }

    /** At most once an hour when the app is opened, so the pop-up and the home screen can say an update is waiting. */
    fun checkNowAndThen(ctx: Context) {
        restore(ctx)
        val at = prefs(ctx).getLong("updateCheckedAt", 0)
        if (System.currentTimeMillis() - at > 3600_000L) check(ctx, quiet = true)
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("app", Context.MODE_PRIVATE)

    /** Keeps the latest release found, so a new app process still knows an update is waiting. */
    private fun saveLatest(ctx: Context, rel: Release) {
        prefs(ctx).edit().putLong("updateCheckedAt", System.currentTimeMillis())
            .putString("latestVersion", rel.version).putString("latestNotes", rel.notes)
            .putString("latestApk", rel.apkUrl).putLong("latestSize", rel.size).apply()
    }

    /** Shows the remembered release as Available if it is still newer than the installed version. */
    private fun restore(ctx: Context) {
        if (state.value != State.Idle) return
        val p = prefs(ctx)
        val v = p.getString("latestVersion", null) ?: return
        val apk = p.getString("latestApk", null) ?: return
        if (!newer(v, installed(ctx))) return
        val rel = Release(v, p.getString("latestNotes", "") ?: "", apk, p.getLong("latestSize", 0))
        lastRelease = rel
        state.value = State.Available(rel)
    }

    // ---- background check (alarm every few hours) + one notification per version ----

    private const val CHANNEL = "updates"
    private const val NOTIFICATION_ID = 4711
    const val EXTRA_OPEN = "dev.wristlink.OPEN"
    const val OPEN_UPDATES = "updates"

    /** Inexact alarm every 3 hours, first 15 minutes from now. Always set again: that also repairs an alarm that got lost. */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        val intent = Intent(app, UpdateCheckReceiver::class.java)
        val pi = PendingIntent.getBroadcast(app, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        app.getSystemService(AlarmManager::class.java)?.setInexactRepeating(
            AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 15 * 60_000L, 3 * AlarmManager.INTERVAL_HOUR, pi,
        )
    }

    private fun online(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /** Runs from [UpdateCheckReceiver]: asks GitHub, updates the state and notifies once per new version. */
    suspend fun backgroundCheck(ctx: Context) {
        val app = ctx.applicationContext
        if (System.currentTimeMillis() - prefs(app).getLong("updateCheckedAt", 0) < 2 * 3600_000L) return
        if (!online(app)) { log("background update check skipped: no internet"); return }
        val rel = try {
            withContext(Dispatchers.IO) { fetchLatest() }
        } catch (e: Exception) {
            log("background update check failed: ${e.message}")
            return
        }
        saveLatest(app, rel)
        if (!newer(rel.version, installed(app))) { log("background update check: ${installed(app)} is the newest"); return }
        lastRelease = rel
        withContext(Dispatchers.Main) {
            val s = state.value
            if (s !is State.Downloading && s != State.Installing && s != State.Checking) state.value = State.Available(rel)
        }
        notifyOnce(app, rel)
    }

    private fun notifyOnce(ctx: Context, rel: Release) {
        when {
            !Prefs.updateNotify(ctx) -> log("update ${rel.version}: notifications for updates are off, only shown in the app")
            Prefs.updateNotified(ctx) == rel.version -> log("update ${rel.version}: already notified, no notification")
            Prefs.updateDismissed(ctx) == rel.version -> log("update ${rel.version}: Later was chosen in the app, no notification")
            !Setup.hasPostNotifications(ctx) -> log("update ${rel.version}: notifications not allowed, no notification")
            else -> {
                val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, ctx.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT)
                )
                val open = PendingIntent.getActivity(
                    ctx, NOTIFICATION_ID,
                    Intent(ctx, MainActivity::class.java).putExtra(EXTRA_OPEN, OPEN_UPDATES)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                val text = ctx.getString(R.string.update_banner, rel.version)
                val n = Notification.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.ic_watch)
                    .setContentTitle(text)
                    .setAutoCancel(true)
                    .setContentIntent(open)
                    .build()
                try {
                    nm.notify(NOTIFICATION_ID, n)
                    Prefs.setUpdateNotified(ctx, rel.version)
                    log("update ${rel.version}: notification posted")
                } catch (e: SecurityException) {
                    log("update ${rel.version}: notification refused (${e.message})")
                }
            }
        }
    }

    /** The in-app pop-up was shown for [version]: no notification for it afterwards. */
    fun markPrompted(ctx: Context, version: String) {
        Prefs.setUpdateNotified(ctx, version)
        ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun fetchLatest(): Release {
        val c = URL(LATEST).openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "WristLink-app")
        c.connectTimeout = 15_000
        c.readTimeout = 15_000
        try {
            if (c.responseCode != 200) throw Exception("GitHub answered ${c.responseCode}")
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val arr: JSONArray = o.getJSONArray("assets")
            val assets = (0 until arr.length()).map { arr.getJSONObject(it) }
            val apk = assets.firstOrNull { it.optString("name").endsWith(".apk") } ?: throw Exception("no APK in the latest release")
            return Release(
                version = o.getString("tag_name").removePrefix("v"),
                notes = o.optString("body"),
                apkUrl = apk.getString("browser_download_url"),
                size = apk.optLong("size"),
            )
        } finally {
            c.disconnect()
        }
    }

    private fun dir(ctx: Context) = File(ctx.cacheDir, "updates")

    /** Removes downloaded APKs (after an install, a cancel or a failure). */
    fun cleanup(ctx: Context) {
        dir(ctx).deleteRecursively()
    }

    /** Downloads the release and starts the install. Android asks you to confirm. */
    fun update(ctx: Context, rel: Release) {
        val app = ctx.applicationContext
        lastRelease = rel
        state.value = State.Downloading(rel, 0)
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { download(app, rel) }
                verify(app, file)
                state.value = State.Installing
                log("update ${rel.version} downloaded (${file.length() / 1024} KB); starting install")
                withContext(Dispatchers.IO) { install(app, file) }
            } catch (e: Exception) {
                log("update failed: ${e.message}")
                cleanup(app)
                state.value = State.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private suspend fun download(ctx: Context, rel: Release): File {
        cleanup(ctx)
        val d = dir(ctx).apply { mkdirs() }
        val file = File(d, "WristLink-${rel.version}.apk")
        val c = URL(rel.apkUrl).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", "WristLink-app")
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        try {
            if (c.responseCode != 200) throw Exception("download failed: ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: rel.size
            var done = 0L
            var shown = -1
            c.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        if (pct != shown) {
                            shown = pct
                            withContext(Dispatchers.Main) { state.value = State.Downloading(rel, pct) }
                        }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        return file
    }

    /** Same app, higher version, signed with the same key as the installed app. */
    private fun verify(ctx: Context, file: File) {
        val pm = ctx.packageManager
        val info = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: throw Exception("the download is not a valid app")
        if (info.packageName != ctx.packageName) throw Exception("the download is another app (${info.packageName})")
        val mine = pm.getPackageInfo(ctx.packageName, 0).longVersionCode
        if (info.longVersionCode <= mine) throw Exception("the download is not newer than this version")
        val certs = info.signingInfo?.apkContentsSigners ?: throw Exception("the download is not signed")
        if (certs.none { pm.hasSigningCertificate(ctx.packageName, it.toByteArray(), PackageManager.CERT_INPUT_RAW_X509) }) {
            throw Exception("the download is signed with another key")
        }
    }

    private fun install(ctx: Context, file: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(file.length())
            // After the first update through the app, Android may skip the confirmation screen.
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("app.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val pi = PendingIntent.getBroadcast(
                ctx, id, Intent(ctx, UpdateReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pi.intentSender)
        }
    }

    /** Android's confirmation screen can disappear without an answer; this gets the button back. */
    fun installAgain() { if (state.value == State.Installing) state.value = lastRelease?.let { State.Available(it) } ?: State.Idle }

    internal fun onResult(ctx: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android's own "Do you want to update this app?" screen.
                val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (confirm != null) ctx.startActivity(confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                log("update installed")
                cleanup(ctx)
                state.value = State.Idle
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                log("update cancelled")
                cleanup(ctx)
                state.value = lastRelease?.let { State.Available(it) } ?: State.Idle
            }
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
                log("update failed: $msg")
                cleanup(ctx)
                state.value = State.Failed(msg)
            }
        }
    }
}

/** The alarm from [Updater.schedule]: a quiet update check in the background. */
class UpdateCheckReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Updater.backgroundCheck(ctx)
            } finally {
                pending.finish()
            }
        }
    }
}

/** Receives the installer's answer for an update started by [Updater]. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Updater.onResult(ctx, intent)
    }
}
