package technology.tiny.quack.call

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import technology.tiny.quack.app.Permit
import technology.tiny.quack.kit.LiveSessionNeed.Permission
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.look.Theme

/**
 * Why Quack wants the microphone or the camera. Android asks without a reason, so Quack gives it first, once.
 *
 * @param needed what it cannot do without
 * @param liked what Android is asked for along the way. A no to that changes nothing.
 */
internal class PhoneReason private constructor(val title: String, val text: String, private val needed: List<String>, private val liked: List<String> = emptyList()) {
    /** True when everything needed is allowed. "Not now" is like a cancel: nobody needs a message about their own answer. */
    suspend fun ask(context: Context): Boolean {
        val missing = needed.filterNot { Permit.has(context, it) }
        // What is only liked is asked for once, and not again before every call.
        val asked = missing + liked.filterNot { Permit.has(context, it) || Vault.defaults[key(it)] != null }
        if (asked.isEmpty()) return true
        val words = if (missing.isEmpty()) notice else this
        if (asked.any { Vault.defaults[key(it)] == null } && !words.explain()) { if (missing.isEmpty()) return true; throw CancellationException("The person said not now") }
        Permit.ask(*asked.toTypedArray())
        for (one in asked) Vault.defaults[key(one)] = "asked"
        return needed.all { Permit.has(context, it) }
    }
    private suspend fun explain(): Boolean {
        waiting?.complete(false)
        val answer = CompletableDeferred<Boolean>()
        waiting = answer; question = this
        try { return answer.await() } finally { if (waiting === answer) { waiting = null; question = null } }
    }

    companion object {
        private val notices = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
        val microphone = PhoneReason(
            "Quack needs the microphone", "Quack sends your voice to your own dashboard while you talk to your duck. Android asks you next.",
            listOf(Manifest.permission.RECORD_AUDIO),
        )
        val call = PhoneReason(
            "Before your first call",
            "Quack sends your voice to your own dashboard while you talk to your duck." +
                if (notices.isEmpty()) " Android asks you next." else " A notification keeps End and Stop in reach while the phone is locked. Android asks you about both next.",
            listOf(Manifest.permission.RECORD_AUDIO), notices,
        )
        private val notice = PhoneReason("Before your first call", "A notification keeps End and Stop in reach while the phone is locked. Android asks you about it next.", emptyList())
        val live = PhoneReason(
            "Before your first live session", "Your duck sees through the camera and hears through the microphone. Quack sends both to your own dashboard while the session runs. Android asks you next.",
            listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
        )

        var question by mutableStateOf<PhoneReason?>(null); private set
        private var waiting: CompletableDeferred<Boolean>? = null
        fun answer(yes: Boolean) { waiting?.complete(yes) }

        private fun key(permission: String) = "asked " + permission.substringAfterLast('.')
        /** Once somebody said no for good, Android does not show its question any more, and only the Settings help. */
        fun state(activity: Activity, permission: String): Permission = when {
            Permit.has(activity, permission) -> Permission.granted
            Vault.defaults[key(permission)] == null || activity.shouldShowRequestPermissionRationale(permission) -> Permission.askable
            else -> Permission.denied
        }
        fun openSettings(context: Context) {
            try { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) } catch (_: ActivityNotFoundException) {}
        }
    }
}

/** The question itself. The call screen and the live screen show it. */
@Composable
internal fun PhoneReasonView() {
    val reason = PhoneReason.question ?: return
    AlertDialog(
        { PhoneReason.answer(false) }, containerColor = Theme.paper, titleContentColor = Theme.ink, textContentColor = Theme.sub,
        title = { Text(reason.title, style = MaterialTheme.typography.titleLarge) }, text = { Text(reason.text, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = { Button({ PhoneReason.answer(true) }) { Text("Continue") } },
        dismissButton = { TextButton({ PhoneReason.answer(false) }) { Text("Not now") } },
    )
}
