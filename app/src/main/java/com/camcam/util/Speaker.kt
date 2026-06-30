package com.camcam.util

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Minimal French text-to-speech wrapper. Init is async; calls before the engine is
 * ready are simply dropped (the next one will work). Always [shutdown] when done.
 */
class Speaker(context: Context) {
    private var engine: TextToSpeech? = null

    init {
        engine = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engine?.language = Locale.FRENCH
            }
        }
    }

    fun speak(text: String) {
        engine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "camcam")
    }

    fun stop() {
        engine?.stop()
    }

    fun shutdown() {
        engine?.stop()
        engine?.shutdown()
        engine = null
    }
}
