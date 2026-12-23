package technology.tiny.quack.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.kit.PairingLink
import technology.tiny.quack.kit.ScannedCode
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** Pairing without the camera: the link from Copy link on the dashboard, or its address and the code typed by hand. */
@Composable
fun LinkSheet(onDismiss: () -> Unit, found: (PairingLink) -> Unit) = Sheet(onDismiss, "Pairing link") { close ->
    // Neither is kept when the system ends the app: a code is a key for five minutes.
    var text by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    val read = ScannedCode(text)
    // Nobody types a whole link. An address and the code say the same.
    val typed = read is ScannedCode.Page
    val code = if (typed && secret.isNotBlank()) ScannedCode(pairingText(text, secret)) else read
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    fun pair() { (code as? ScannedCode.Link)?.let { close { onDismiss(); found(it.link) } } }

    val plain = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, KeyboardType.Uri, ImeAction.Go)
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), Arrangement.spacedBy(16.dp)) {
        OutlinedTextField(
            text, { text = it.take(1000) }, Modifier.fillMaxWidth(), label = { Text("Link or address") }, placeholder = { Text("quack://pair?…") },
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace), keyboardOptions = plain, keyboardActions = KeyboardActions { pair() }, minLines = 2, maxLines = 5,
        )
        if (typed) OutlinedTextField(
            secret, { secret = it.take(100) }, Modifier.fillMaxWidth(), label = { Text("Code") }, supportingText = { Text("The last part of the dashboard's link, after “code=”.") },
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace), keyboardOptions = plain, keyboardActions = KeyboardActions { pair() }, singleLine = true,
        )
        val advice = code.advice
        if (text.isNotBlank() && advice != null) Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(symbol("exclamationmark.triangle.fill"), null, tint = Theme.amberText)
            Text(advice, style = MaterialTheme.typography.bodyMedium, color = Theme.amberText)
        } else Text(marked("On your dashboard, open **Settings → Phones**, choose **Pair a phone** and then **Copy link**. The link works once, within five minutes."), style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        FilledTonalButton({ scope.launch { clipboard.getClipEntry()?.clipData?.let { if (it.itemCount > 0) it.getItemAt(0).text else null }?.let { text = it.toString().trim().take(1000); secret = "" } } }, Modifier.heightIn(min = 56.dp)) {
            Icon(symbol("doc.on.doc"), null); Text("Paste", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
        }
        NextButton("Pair", Modifier.weight(1f), enabled = code is ScannedCode.Link) { pair() }
    }
}

/** The link that the dashboard would show for this address and code. Without a scheme it is https, and http only at home. */
internal fun pairingText(address: String, secret: String): String {
    val whole = address.trim().let { text ->
        if ("://" in text) text else "https://$text".toHttpUrlOrNull()?.let { if (PairingLink.isLocal(it.host)) "http://$text" else "https://$text" } ?: text
    }
    val origin = whole.toHttpUrlOrNull()?.let { HttpUrl.Builder().scheme(it.scheme).host(it.host).port(it.port).build() }?.toString() ?: whole
    val query = HttpUrl.Builder().scheme("https").host("pair").addQueryParameter("url", origin.trimEnd('/')).addQueryParameter("code", secret.trim().substringAfter("code=")).build().encodedQuery
    return "quack://pair?$query"
}
