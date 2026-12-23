package technology.tiny.quack.wear

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reads answers aloud on the watch, in the language they are written in. Other sound gets quieter meanwhile. */
class WatchSpeaker(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val kind = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(kind).build()
    private var voice: TextToSpeech? = null
    private var ready = false
    private var waiting: String? = null
    private var saying: Job? = null

    fun open() {
        if (voice != null) return
        voice = TextToSpeech(context) { status -> scope.launch { ready = status == TextToSpeech.SUCCESS; waiting?.let(::say) } }.apply {
            setAudioAttributes(kind)
            setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) = done()
                @Deprecated("Deprecated in Java") override fun onError(id: String?) = done()
                override fun onStop(id: String?, interrupted: Boolean) = done()
                private fun done() { audio.abandonAudioFocusRequest(focus) }
            })
        }
    }
    fun say(text: String) {
        if (text.isEmpty()) return
        if (!ready) { waiting = text; return open() }
        waiting = null
        saying?.cancel()
        saying = scope.launch {
            val language = withContext(Dispatchers.Default) { language(text) }
            val voice = voice ?: return@launch
            voice.language = if (language != null && voice.isLanguageAvailable(language) >= TextToSpeech.LANG_AVAILABLE) language else Locale.getDefault()
            audio.requestAudioFocus(focus)
            voice.speak(text.take(TextToSpeech.getMaxSpeechInputLength() - 1), TextToSpeech.QUEUE_FLUSH, null, "answer")
        }
    }
    private fun language(text: String): Locale? = runCatching {
        val found = context.getSystemService(TextClassificationManager::class.java).textClassifier.detectLanguage(TextLanguage.Request.Builder(text).build())
        if (found.localeHypothesisCount > 0) found.getLocale(0).toLocale() else null
    }.getOrNull()
    fun stop() { waiting = null; saying?.cancel(); voice?.stop() }
    fun close() { stop(); voice?.shutdown(); voice = null; ready = false; scope.cancel() }
}
