package am.homeros.codeswitch.ime

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Voice typing through the phone's speech recognizer (Google supports Armenian, English, Russian). */
class VoiceInput(private val context: Context, private val callback: Callback) {

    interface Callback {
        fun onVoicePartial(text: String)
        fun onVoiceFinal(text: String)
        fun onVoiceState(listening: Boolean, message: String?)
    }

    private var recognizer: SpeechRecognizer? = null
    var listening = false
        private set

    fun available() = SpeechRecognizer.isRecognitionAvailable(context)

    fun start(languageTag: String) {
        stop()
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listening = true; callback.onVoiceState(true, "🎤 Խոսիր… (սեղմիր 🎤՝ կանգնեցնելու համար)") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { callback.onVoiceState(true, "⏳ Ճանաչում եմ…") }
            override fun onError(error: Int) {
                listening = false
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Ոչինչ չլսեցի"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Ինտերնետ չկա"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Միկրոֆոնի թույլտվություն չկա"
                    else -> "Ձայնային ներածման սխալ ($error)"
                }
                callback.onVoiceState(false, msg)
                release()
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) callback.onVoiceFinal(text)
                callback.onVoiceState(false, null)
                release()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) callback.onVoicePartial(text)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        callback.onVoiceState(true, "🎤 …")
        r.startListening(intent)
    }

    /** Stops listening; the recognizer still delivers what it heard. */
    fun finish() { recognizer?.stopListening() }

    fun stop() {
        listening = false
        release()
    }

    private fun release() {
        try { recognizer?.destroy() } catch (_: Exception) { }
        recognizer = null
    }
}
