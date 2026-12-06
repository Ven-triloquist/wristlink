package dev.wristlink

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Test for voice replies: can the phone use the watch's microphone outside a call? Opens the
 * Bluetooth call audio link to the watch, records 5 s, closes the link and plays the recording
 * back on the phone's own speaker. Everything stays on the phone; nothing is saved.
 */
object MicTest {
    var status by mutableStateOf("")
        private set
    var running by mutableStateOf(false)
        private set

    private const val RATE = 16_000
    private const val SECONDS = 5

    private fun say(s: String) {
        status = s
        WatchLink.log("Mic test: $s")
    }

    fun start(ctx: Context, viaCall: Boolean = false) {
        if (running) return
        running = true
        val app = ctx.applicationContext
        Thread {
            try {
                run(app, viaCall)
            } catch (e: Exception) {
                say("failed: ${e.javaClass.simpleName} ${e.message ?: ""}")
            } finally {
                running = false
            }
        }.start()
    }

    private class Recording(val pcm: ShortArray, val samples: Int, val from: AudioDeviceInfo?)

    private fun run(app: Context, viaCall: Boolean) {
        val am = app.getSystemService(AudioManager::class.java)
        say("checking the Bluetooth call link…")
        WatchLink.log("Mic test: Bluetooth calls: " + headsetState(app))
        WatchLink.log("Mic test: all audio devices: " + am.getDevices(AudioManager.GET_DEVICES_ALL)
            .joinToString { "${it.productName} ${if (it.isSource) "in" else "out"} (${typeName(it.type)})" })
        val devices = am.availableCommunicationDevices
        WatchLink.log("Mic test: call audio devices: " +
            devices.joinToString { "${it.productName} (${typeName(it.type)})" })
        var sco = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
        if (sco == null) {
            // Android doesn't make a watch its active call device by itself. A Bluetooth voice-assistant
            // request does, even when the watch answers that it has no assistant (seen 6 Dec 2026).
            say("asking Android to use the watch for call audio…")
            nudgeActive(app)
            val until = SystemClock.elapsedRealtime() + 3_000
            while (sco == null && SystemClock.elapsedRealtime() < until) {
                sco = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                if (sco == null) Thread.sleep(100)
            }
            WatchLink.log("Mic test: watch " + (if (sco != null) "now offered" else "still not offered") + " as a call device")
        }
        val start = SystemClock.elapsedRealtime()
        val routeLog = AudioManager.OnCommunicationDeviceChangedListener { d ->
            WatchLink.log("Mic test: call audio now goes to " + (d?.let { "${it.productName} (${typeName(it.type)})" } ?: "nothing"))
        }
        am.addOnCommunicationDeviceChangedListener(app.mainExecutor, routeLog)
        val rec = try { if (viaCall) {
            callRecord(app, am) ?: return
        } else if (sco != null) {
            say("opening the watch microphone (${sco.productName})…")
            try {
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                if (!am.setCommunicationDevice(sco)) {
                    say("Android refused to switch call audio to the watch")
                    return
                }
                val until = start + 4_000
                while (am.communicationDevice?.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO && SystemClock.elapsedRealtime() < until)
                    Thread.sleep(100)
                if (am.communicationDevice?.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                    say("the watch didn’t accept the audio link (waited 4 s)")
                    return
                }
                WatchLink.log("Mic test: audio link to the watch open after %d ms".format(SystemClock.elapsedRealtime() - start))
                Thread.sleep(800) // let the link settle before recording
                record(am) ?: return
            } finally {
                am.clearCommunicationDevice()
                am.mode = AudioManager.MODE_NORMAL
            }
        } else {
            say("trying the older way…")
            legacySco(app, am, start) ?: return
        } } finally {
            am.removeOnCommunicationDeviceChangedListener(routeLog)
        }

        val fromWatch = rec.from?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        var sum = 0.0
        var peak = 0
        for (i in 0 until rec.samples) {
            val s = rec.pcm[i].toInt()
            sum += s.toDouble() * s
            peak = maxOf(peak, abs(s))
        }
        val rms = sqrt(sum / maxOf(1, rec.samples))
        val db = if (rms < 1) -96.0 else 20 * log10(rms / 32768.0)
        WatchLink.log("Mic test: recorded %d ms from %s (%s), level %.0f dB, peak %d".format(
            rec.samples * 1000 / RATE, rec.from?.productName ?: "?", rec.from?.type?.let(::typeName) ?: "?", db, peak))
        val verdict = when {
            !fromWatch -> "Android recorded from ${rec.from?.let { typeName(it.type) } ?: "an unknown microphone"}, not from the watch."
            peak < 50 -> "The watch link opened, but the recording is silent."
            db < -50 -> "Recorded from the watch, but very quietly (%.0f dB).".format(db)
            else -> "It works: recorded from the watch (%.0f dB).".format(db)
        }
        say("$verdict Playing it back on the phone…")
        playBack(am, rec, peak)
        say("$verdict Played back. Did you hear your voice?")
    }

    /** Which devices Bluetooth has connected for phone calls (the hands-free profile), and whether call audio is on. */
    @SuppressLint("MissingPermission") // WristLink has BLUETOOTH_CONNECT for the watch link
    private fun headsetState(app: Context): String {
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter ?: return "no Bluetooth adapter"
        val done = CountDownLatch(1)
        var result = "no answer from Bluetooth"
        val asked = adapter.getProfileProxy(app, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                val hs = proxy as BluetoothHeadset
                val devs = hs.connectedDevices
                result = if (devs.isEmpty()) "no device connected for calls"
                else devs.joinToString { d ->
                    "${d.name ?: d.address} connected for calls, call audio ${if (hs.isAudioConnected(d)) "on" else "off"}"
                }
                adapter.closeProfileProxy(BluetoothProfile.HEADSET, proxy)
                done.countDown()
            }

            override fun onServiceDisconnected(profile: Int) {}
        }, BluetoothProfile.HEADSET)
        if (!asked) return "couldn’t ask Bluetooth"
        done.await(3, TimeUnit.SECONDS)
        return result
    }

    /** Records during a short WristLink call, so the watch keeps its microphone open. */
    private fun callRecord(app: Context, am: AudioManager): Recording? {
        say("starting a short WristLink call so the watch keeps its microphone open…")
        val why = VoiceCall.start(app)
        if (why != null) {
            say(why)
            VoiceCall.end()
            return null
        }
        try {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                val until = SystemClock.elapsedRealtime() + 2_000
                while (VoiceCall.endpoints.isEmpty() && SystemClock.elapsedRealtime() < until) Thread.sleep(100)
                WatchLink.log("Mic test: " + VoiceCall.toBluetooth(app))
            }
            Thread.sleep(1_000) // let the watch open its audio
            WatchLink.log("Mic test: call audio in use: " +
                (am.communicationDevice?.let { "${it.productName} (${typeName(it.type)})" } ?: "none"))
            if (VoiceCall.connection == null) {
                say("the call was hung up before recording")
                return null
            }
            return record(am)
        } finally {
            VoiceCall.end()
            WatchLink.log("Mic test: WristLink call ended")
        }
    }

    /** Bluetooth's hands-free connection, kept open while the caller needs it (close with closeProfileProxy). */
    @SuppressLint("MissingPermission")
    private fun headsetProxy(app: Context): Pair<BluetoothAdapter, BluetoothHeadset>? {
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        val done = CountDownLatch(1)
        var headset: BluetoothHeadset? = null
        val asked = adapter.getProfileProxy(app, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                headset = proxy as BluetoothHeadset
                done.countDown()
            }

            override fun onServiceDisconnected(profile: Int) {}
        }, BluetoothProfile.HEADSET)
        if (!asked) return null
        done.await(3, TimeUnit.SECONDS)
        return headset?.let { adapter to it }
    }

    /**
     * Makes the watch Android's active call device: a Bluetooth voice-assistant request does that before
     * the watch is even asked, so it works although this watch has no assistant and answers no.
     */
    @SuppressLint("MissingPermission")
    private fun nudgeActive(app: Context) {
        val (adapter, hs) = headsetProxy(app) ?: return
        try {
            val watch = hs.connectedDevices.firstOrNull() ?: return
            val ok = hs.startVoiceRecognition(watch)
            WatchLink.log("Mic test: voice assistant request to ${watch.name ?: "the watch"}: " + (if (ok) "accepted" else "declined"))
            if (ok) hs.stopVoiceRecognition(watch)
        } finally {
            adapter.closeProfileProxy(BluetoothProfile.HEADSET, hs)
        }
    }

    /** The pre-Android 12 way to open the Bluetooth call audio link, for when the watch isn't offered as a call device. */
    @Suppress("DEPRECATION")
    private fun legacySco(app: Context, am: AudioManager, start: Long): Recording? {
        val connected = CountDownLatch(1)
        var last = -99
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val s = i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1)
                last = s
                WatchLink.log("Mic test: call audio link " + scoName(s))
                if (s == AudioManager.SCO_AUDIO_STATE_CONNECTED) connected.countDown()
            }
        }
        app.registerReceiver(receiver, IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED), Context.RECEIVER_EXPORTED)
        try {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            am.startBluetoothSco()
            if (!connected.await(6, TimeUnit.SECONDS)) {
                say("the watch didn’t open the call audio link (last state: ${scoName(last)}).")
                return null
            }
            WatchLink.log("Mic test: call audio link open after %d ms".format(SystemClock.elapsedRealtime() - start))
            Thread.sleep(800) // let the link settle before recording
            // With the link open, does Android now list the watch as an audio device?
            WatchLink.log("Mic test: inputs now: " + am.getDevices(AudioManager.GET_DEVICES_INPUTS)
                .joinToString { "${it.productName} (${typeName(it.type)})" })
            WatchLink.log("Mic test: call devices now: " + am.availableCommunicationDevices
                .joinToString { "${it.productName} (${typeName(it.type)})" } +
                "; in use: " + (am.communicationDevice?.let { "${it.productName} (${typeName(it.type)})" } ?: "none"))
            return record(am)
        } finally {
            am.clearCommunicationDevice()
            am.stopBluetoothSco()
            am.mode = AudioManager.MODE_NORMAL
            runCatching { app.unregisterReceiver(receiver) }
        }
    }

    private fun scoName(s: Int) = when (s) {
        AudioManager.SCO_AUDIO_STATE_CONNECTED -> "connected"
        AudioManager.SCO_AUDIO_STATE_CONNECTING -> "connecting"
        AudioManager.SCO_AUDIO_STATE_DISCONNECTED -> "disconnected"
        AudioManager.SCO_AUDIO_STATE_ERROR -> "error"
        else -> "unknown ($s)"
    }

    @SuppressLint("MissingPermission") // checked by the Advanced screen before starting
    private fun record(am: AudioManager): Recording? {
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, RATE),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            say("couldn’t start recording")
            return null
        }
        am.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
            .let { WatchLink.log("Mic test: watch microphone as input: " + (it?.let { d -> rec.setPreferredDevice(d).toString() } ?: "not listed")) }
        val pcm = ShortArray(RATE * SECONDS)
        say("recording 5 seconds: talk to your watch now")
        val t0 = SystemClock.elapsedRealtime()
        rec.addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener { r ->
            WatchLink.log("Mic test: after %d ms the recording comes from %s".format(SystemClock.elapsedRealtime() - t0,
                r.routedDevice?.let { "${it.productName} (${typeName(it.type)})" } ?: "nothing"))
        }, null)
        rec.startRecording()
        var n = 0
        while (n < pcm.size) {
            val r = rec.read(pcm, n, minOf(1024, pcm.size - n))
            if (r <= 0) break
            n += r
        }
        val from = rec.routedDevice
        rec.stop()
        rec.release()
        return Recording(pcm, n, from)
    }

    /** Plays on the phone's own speaker (not the watch), made louder if the recording was quiet. */
    private fun playBack(am: AudioManager, rec: Recording, peak: Int) {
        if (rec.samples == 0) return
        val gain = if (peak in 1..3_999) minOf(8.0, 16_000.0 / peak) else 1.0
        if (gain > 1.0) for (i in 0 until rec.samples)
            rec.pcm[i] = (rec.pcm[i] * gain).toInt().coerceIn(-32768, 32767).toShort()
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(rec.samples * 2)
            .build()
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?.let { track.setPreferredDevice(it) }
        track.write(rec.pcm, 0, rec.samples)
        track.play()
        Thread.sleep(rec.samples * 1000L / RATE + 300)
        track.stop()
        track.release()
    }

    private fun typeName(t: Int) = when (t) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth call audio"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE headset"
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "phone microphone"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "phone earpiece"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "phone speaker"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "wired headset"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth media audio"
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth LE speaker"
        AudioDeviceInfo.TYPE_TELEPHONY -> "phone network"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> "phone speaker (safe)"
        AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> "internal mix"
        28 -> "echo reference"
        else -> "type $t"
    }
}
