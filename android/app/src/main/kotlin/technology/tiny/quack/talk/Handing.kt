package technology.tiny.quack.talk

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel

// Handing something over to the clipboard or to another app, and how long ago something was.

/** Newer phones show themselves what was copied. */
fun Context.copy(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Quack", text))
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) AppModel.shared.say("Copied")
}
/** A key: the phone does not show it, and it is gone from the clipboard after two minutes if nothing else was copied. */
fun Context.copySecret(text: String) {
    val clips = getSystemService(ClipboardManager::class.java)
    val label = "Quack key ${System.nanoTime()}"
    clips.setPrimaryClip(ClipData.newPlainText(label, text).apply {
        // Known by this name since Android 13; older ones ignore it.
        description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    })
    AppModel.shared.say("Copied for two minutes")
    AppModel.shared.scope.launch {
        delay(120_000)
        // Only an app on screen may look, and what somebody copied since then is theirs.
        while (true) {
            val now: ClipDescription? = clips.primaryClipDescription
            if (now != null) { if (now.label == label) clips.clearPrimaryClip(); break }
            delay(5_000)
        }
    }
}
fun Context.share(text: String) = start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
/** Opens another app, and says so when there is none for it. */
fun Context.start(intent: Intent) {
    try { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) { AppModel.shared.say("No app on this phone can open that.", bad = true) }
}

/** "5 minutes ago", "yesterday", "in 10 minutes". */
internal fun ago(moment: Instant, now: Instant = Instant.now()): String {
    val seconds = moment.epochSecond - now.epochSecond
    val away = abs(seconds)
    val days = moment.atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay() - now.atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    fun said(count: Long, unit: String): String = "$count $unit${if (count == 1L) "" else "s"}".let { if (seconds < 0) "$it ago" else "in $it" }
    return when {
        away < 45 -> "now"
        away < 3570 -> said((away + 30) / 60, "minute")
        away < 86_400 && (days == 0L || away < 6 * 3600) -> said((away + 1800) / 3600, "hour")
        days == -1L -> "yesterday"
        days == 1L -> "tomorrow"
        else -> said(abs(days), "day")
    }
}
