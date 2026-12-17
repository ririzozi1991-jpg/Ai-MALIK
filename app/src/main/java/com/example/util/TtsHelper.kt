package com.example.util

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

private const val TAG = "TtsHelper"

class TtsHelper(context: Context) : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var isReady = false

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isReady = true
            // Try Arabic first, fallback to default
            val arResult = tts?.setLanguage(Locale("ar"))
            if (arResult == TextToSpeech.LANG_MISSING_DATA || arResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.setLanguage(Locale.getDefault())
            }
        } else {
            Log.w(TAG, "TTS Initialization failed")
        }
    }

    fun speak(text: String) {
        if (!isReady || text.isBlank()) return
        // Strip markdown code fences or asterisks for speech
        val clean = text.replace(Regex("```[\\s\\S]*?```"), "كود برمجي")
            .replace(Regex("[*#_`~]"), "")
            .take(600) // Keep speech snippet concise
        tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "malik_speech_id")
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
