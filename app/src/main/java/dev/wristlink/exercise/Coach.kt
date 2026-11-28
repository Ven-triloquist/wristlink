package dev.wristlink.exercise

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import dev.wristlink.Prefs
import dev.wristlink.WatchLink
import java.util.Locale

/**
 * Cues during a guided session: spoken instructions (in the app language), beeps, a vibration on the phone
 * and, optionally, a short notification on the watch so it buzzes at each new exercise.
 */
class Coach(ctx: Context) {
    private val app = ctx.applicationContext
    private val lang = Library.lang(ctx)
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pending: String? = null
    private val tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 70) } catch (e: RuntimeException) { null }

    init {
        if (Prefs.cueVoice(app)) startTts()
    }

    private fun startTts() {
        if (tts != null) return
        tts = TextToSpeech(app) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val locale = if (lang == "nl") Locale("nl", "NL") else Locale.UK
                val r = tts?.setLanguage(locale)
                ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
                if (ttsReady) pending?.let { speak(it) }
                pending = null
            }
        }
    }

    fun speak(text: String) {
        if (!Prefs.cueVoice(app)) return
        startTts()
        if (!ttsReady) { pending = text; return }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "wristlink")
    }

    /** Short beep for the last seconds of an interval; a longer one when it ends. */
    fun beep(long: Boolean = false) {
        if (!Prefs.cueSound(app)) return
        tone?.startTone(if (long) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP, if (long) 350 else 120)
    }

    fun buzz() {
        if (!Prefs.cueSound(app)) return
        app.getSystemService(VibratorManager::class.java)?.defaultVibrator
            ?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
    }

    /** Sends a short notification to the watch, which vibrates it. */
    fun watch(title: String, text: String) {
        if (!Prefs.cueWatch(app) || WatchLink.state != WatchLink.State.CONNECTED) return
        WatchLink.forward("WristLink", title, text, Prefs.defaultIcon(app))
    }

    fun release() {
        tts?.stop(); tts?.shutdown(); tts = null
        tone?.release()
    }
}
