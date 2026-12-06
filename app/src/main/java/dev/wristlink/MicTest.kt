package dev.wristlink

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

    fun start(ctx: Context) {
        if (running) return
        running = true
        val app = ctx.applicationContext
        Thread {
            try {
                run(app)
            } catch (e: Exception) {
                say("failed: ${e.javaClass.simpleName} ${e.message ?: ""}")
            } finally {
                running = false
            }
        }.start()
    }

    private class Recording(val pcm: ShortArray, val samples: Int, val from: AudioDeviceInfo?)

    private fun run(app: Context) {
        val am = app.getSystemService(AudioManager::class.java)
        val devices = am.availableCommunicationDevices
        WatchLink.log("Mic test: call audio devices: " +
            devices.joinToString { "${it.productName} (${typeName(it.type)})" })
        val sco = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
        if (sco == null) {
            say("the watch isn’t available as a Bluetooth call device. Is it connected for calls (Bluetooth settings → the watch → Phone calls)?")
            return
        }
        say("opening the watch microphone (${sco.productName})…")
        val start = SystemClock.elapsedRealtime()
        val rec = try {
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
            ?.let { rec.setPreferredDevice(it) }
        val pcm = ShortArray(RATE * SECONDS)
        say("recording 5 seconds: talk to your watch now")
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
        else -> "type $t"
    }
}
