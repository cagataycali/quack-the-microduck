package technology.tiny.quack.talk

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import java.util.Locale
import technology.tiny.quack.kit.DictatedText

/** Turns speech into text for the message field, on the phone itself where it can. */
class Dictation internal constructor(private val context: Context) {
    enum class State { off, starting, on }
    var state by mutableStateOf(State.off); private set
    /** Why it stopped, in words. */
    var problem by mutableStateOf("")
    /** The way out is in the phone's settings. */
    var refused by mutableStateOf(false); private set
    /** How loud it is, 0…1. */
    var level by mutableFloatStateOf(0f); private set
    val isOn: Boolean get() = state != State.off

    /** Asks for the microphone. The answer comes back in [answered]. */
    internal var ask: () -> Unit = {}
    private var recognizer: SpeechRecognizer? = null
    private var text = DictatedText()
    private var names: List<String> = emptyList()
    private var write: (String) -> Unit = {}
    /** The phone's own recognizer does not know the language, so the other one is used. */
    private var online = false
    /** When the last word came. After a long silence it ends by itself. */
    private var heard = 0L
    private val audio = context.getSystemService(AudioManager::class.java)
    private val later = Handler(Looper.getMainLooper())
    /** Music gets quiet meanwhile, and a phone call ends it. A tap starts it again. */
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS) stop() }.build()

    /** @param names words the recognizer would not expect, such as the ducks' names */
    fun start(after: String, names: List<String>, write: (String) -> Unit) {
        if (isOn) return
        problem = ""; refused = false
        if (!onDevice && !SpeechRecognizer.isRecognitionAvailable(context)) {
            problem = "This phone has no speech recognition. The microphone on your keyboard may work instead."
            return
        }
        state = State.starting
        text = DictatedText(after); this.names = names; this.write = write
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen() else ask()
    }
    internal fun answered(yes: Boolean) {
        if (state != State.starting) return
        if (yes) listen() else end("Quack may not use the microphone.", refused = true)
    }
    fun stop() {
        if (!isOn) return
        recognizer?.run { setRecognitionListener(null); cancel(); destroy() }
        recognizer = null; level = 0f; state = State.off
        isListening = false
        audio.abandonAudioFocusRequest(focus)
    }
    private fun end(why: String, refused: Boolean = false) { stop(); problem = why; this.refused = refused }

    private val onDevice: Boolean get() = !online && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    private fun listen() {
        isListening = true
        audio.requestAudioFocus(focus)
        heard = SystemClock.elapsedRealtime()
        recognizer?.destroy()
        val new = if (onDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = new
        new.setRecognitionListener(Ear(new))
        new.startListening(wish())
    }
    private fun wish() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_LATENCY)
            putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(names.distinct().take(100)))
            // One session for many sentences, where the recognizer knows how. The others end after each and start again.
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE)
        }
    }

    private inner class Ear(private val mine: SpeechRecognizer) : RecognitionListener {
        /** One that was ended may still have something to say. */
        private val isMine: Boolean get() = recognizer === mine
        /** How often it was busy since the last word. */
        private var tries = 0
        override fun onReadyForSpeech(params: Bundle?) { if (isMine) state = State.on }
        override fun onRmsChanged(rmsdB: Float) { if (isMine) level = ((rmsdB + 2) / 12).coerceIn(0f, 1f) }
        override fun onPartialResults(results: Bundle?) = hear(results, final = false)
        override fun onResults(results: Bundle?) {
            hear(results, final = true)
            // It ends after each sentence. The person decides when there are enough.
            if (isMine) mine.startListening(wish())
        }
        override fun onSegmentResults(segmentResults: Bundle) = hear(segmentResults, final = true)
        override fun onEndOfSegmentedSession() { if (isMine) stop() }
        private fun hear(results: Bundle?, final: Boolean) {
            if (!isMine) return
            val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (words.isNotEmpty()) { heard = SystemClock.elapsedRealtime(); tries = 0 }
            text.hear(words, final)
            write(text.text)
        }
        override fun onError(error: Int) {
            if (!isMine) return
            // Some need a moment between two sentences.
            if (tries < 5 && (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT)) {
                tries += 1; later.postDelayed({ if (isMine) mine.startListening(wish()) }, 250)
                return
            }
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> if (SystemClock.elapsedRealtime() - heard < SILENCE) mine.startListening(wish()) else stop()
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> end("Quack may not use the microphone.", refused = true)
                SpeechRecognizer.ERROR_AUDIO -> end("The microphone is not available now.")
                else -> if (onDevice && SpeechRecognizer.isRecognitionAvailable(context)) { online = true; listen() } else end(
                    if (error == LANGUAGE_NOT_SUPPORTED || error == LANGUAGE_UNAVAILABLE) "Speech recognition on this phone does not know your language yet." else "Speech recognition is not available now.",
                )
            }
        }
        override fun onBeginningOfSpeech() {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { if (isMine) level = 0f }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    companion object {
        /** The microphone is in use, so nothing else may change the audio setup. */
        var isListening by mutableStateOf(false); private set
        private const val SILENCE = 12_000
        // `SpeechRecognizer` has names for these since Android 12.
        private const val LANGUAGE_NOT_SUPPORTED = 12
        private const val LANGUAGE_UNAVAILABLE = 13

        internal fun openSettings(context: Context) = context.start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    }
}

/** Ends when the screen closes or the person leaves the app. */
@Composable
fun rememberDictation(): Dictation {
    val context = LocalContext.current
    val dictation = remember(context) { Dictation(context) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), dictation::answered)
    dictation.ask = { permission.launch(Manifest.permission.RECORD_AUDIO) }
    LifecycleStartEffect(dictation) { onStopOrDispose { dictation.stop() } }
    return dictation
}
