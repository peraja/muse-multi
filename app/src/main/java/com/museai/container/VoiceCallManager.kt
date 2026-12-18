package com.museai.container

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Local text-to-speech for Muse Space voice calls. Replies are read aloud on
 * the device; nothing is sent to a speech server by this class.
 */
internal class VoiceCallManager(context: Context) {
    @Volatile
    private var ready = false

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            val result = tts.setLanguage(Locale("id", "ID"))
            if (result == TextToSpeech.LANG_MISSING_DATA ||
                result == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                tts.language = Locale.getDefault()
            }
            ready = true
        }
    }

    fun speak(rawText: String) {
        if (!ready) return
        val clean = rawText
            .replace(Regex("(?m)^#{1,6}\\s*"), "")
            .replace(Regex("[*_`>#]+"), "")
            .replace(Regex("""\[(.*?)]\(.*?\)"""), "$1")
            .trim()
        if (clean.isEmpty()) return
        // TextToSpeech has an utterance length limit; queue in chunks.
        clean.chunked(1800).forEachIndexed { index, chunk ->
            tts.speak(
                chunk,
                if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                null,
                "muse-call-$index"
            )
        }
    }

    fun stop() {
        runCatching { tts.stop() }
    }

    fun shutdown() {
        runCatching { tts.stop() }
        runCatching { tts.shutdown() }
        ready = false
    }
}
