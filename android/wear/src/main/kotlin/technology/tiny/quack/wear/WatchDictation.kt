package technology.tiny.quack.wear

import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

private const val WORDS = "words"

/** Opens the watch's own input, which offers dictation, a keyboard and handwriting. `none`: this watch has nothing of it. */
@Composable
fun rememberDictation(question: String, said: (String) -> Unit, none: () -> Unit): () -> Unit {
    val now by rememberUpdatedState(said)
    val input = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult
        val typed = RemoteInput.getResultsFromIntent(data)?.getCharSequence(WORDS)?.toString()
        val spoken = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        (typed ?: spoken)?.let(now)
    }
    return {
        // Not in Android's own list of names, but the same on every watch since Wear OS 3.
        val watch = Intent("android.support.wearable.input.action.REMOTE_INPUT")
            .putExtra("android.support.wearable.input.extra.REMOTE_INPUTS", arrayOf(RemoteInput.Builder(WORDS).setLabel(question).setAllowFreeFormInput(true).build()))
            .putExtra("android.support.wearable.input.extra.TITLE", question)
        val speech = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PROMPT, question)
        try { input.launch(watch) } catch (_: ActivityNotFoundException) { try { input.launch(speech) } catch (_: ActivityNotFoundException) { none() } }
    }
}
