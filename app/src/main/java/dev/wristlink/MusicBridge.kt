package dev.wristlink

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import kotlin.math.roundToInt

/**
 * Links the watch's music screen to whatever is playing on the phone (Spotify, YouTube Music, …):
 * watch buttons control playback and volume, and the watch gets the current title/artist.
 * Needs notification access (Android only shares media sessions with notification listeners).
 */
@SuppressLint("StaticFieldLeak")
object MusicBridge {
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private var controller: MediaController? = null
    private var attached = false
    private var lastSent: ByteArray? = null

    fun attach(ctx: Context) {
        app = ctx.applicationContext
        if (attached) { pushState(force = true); return }
        val mgr = app.getSystemService(MediaSessionManager::class.java) ?: return
        val component = ComponentName(app, NotifyListener::class.java)
        try {
            mgr.addOnActiveSessionsChangedListener(sessionsChanged, component, main)
            manager = mgr
            attached = true
            sessionsChanged.onActiveSessionsChanged(mgr.getActiveSessions(component))
        } catch (e: SecurityException) {
            WatchLink.log("Music control needs notification access for WristLink")
        }
        sendVolume()
    }

    fun detach() {
        if (!attached) return
        manager?.removeOnActiveSessionsChangedListener(sessionsChanged)
        controller?.unregisterCallback(callback)
        controller = null
        manager = null
        attached = false
        lastSent = null
        main.removeCallbacks(tick)
    }

    // ---- watch → phone ----

    fun playPause() {
        val c = controller
        if (c == null) { WatchLink.log("Music button: nothing is playing on the phone"); return }
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
        else c.transportControls.play()
    }

    fun onWatchButton(v: ByteArray) {
        val c = controller
        when (v[2]) {
            Ido.MUSIC_PLAY_PAUSE -> playPause()
            Ido.MUSIC_NEXT -> c?.transportControls?.skipToNext()
            Ido.MUSIC_PREVIOUS -> c?.transportControls?.skipToPrevious()
            Ido.MUSIC_VOLUME -> if (v.size >= 4) setVolumePercent(v[3].toInt() and 0xFF)
            else -> WatchLink.log("Unknown music button 0x%02x".format(v[2]))
        }
    }

    private fun setVolumePercent(pct: Int) {
        val audio = app.getSystemService(AudioManager::class.java) ?: return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (pct.coerceIn(0, 100) * max / 100f).roundToInt(), 0)
        sendVolume()
    }

    private fun sendVolume() {
        val audio = app.getSystemService(AudioManager::class.java) ?: return
        WatchLink.send(
            Ido.setVolume(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), audio.getStreamVolume(AudioManager.STREAM_MUSIC)),
            "volume",
        )
    }

    // ---- phone → watch ----

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        val next = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
        if (next?.sessionToken == controller?.sessionToken) return@OnActiveSessionsChangedListener
        controller?.unregisterCallback(callback)
        controller = next
        next?.registerCallback(callback, main)
        pushState(force = true)
    }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = pushState()
        override fun onMetadataChanged(metadata: MediaMetadata?) = pushState()
        override fun onSessionDestroyed() {
            controller?.unregisterCallback(this)
            controller = null
            pushState()
        }
    }

    /** While playing, refresh every 10 s so the watch's progress bar stays roughly right. */
    private val tick = Runnable { pushState() }

    private fun pushState(force: Boolean = false) {
        if (!attached || WatchLink.state != WatchLink.State.CONNECTED) return
        val c = controller
        val state = c?.playbackState
        val meta = c?.metadata
        val playing = state?.state == PlaybackState.STATE_PLAYING
        val status = when {
            c == null || meta == null -> 0
            playing -> 1
            else -> 2
        }
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
        val lengthS = ((meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L) / 1000).toInt()
        val positionS = ((state?.position ?: 0L).coerceAtLeast(0L) / 1000).toInt()
        val payload = IdoV3.musicInfo(status, positionS, lengthS, title, artist)
        // Skip repeats that differ only by position, unless forced or on the periodic tick.
        val key = payload.copyOf().also { it[1] = 0; it[2] = 0 }
        if (force || lastSent == null || !key.contentEquals(lastSent) || playing) {
            // Only the position moved (the 10 s tick while playing): send it, but keep it out of the log.
            val onlyPosition = !force && lastSent != null && key.contentEquals(lastSent)
            lastSent = key
            WatchLink.sendV3(IdoV3.CMD_MUSIC_INFO, payload, "now playing", quiet = onlyPosition)
        }
        main.removeCallbacks(tick)
        if (playing) main.postDelayed(tick, 10_000)
    }
}
