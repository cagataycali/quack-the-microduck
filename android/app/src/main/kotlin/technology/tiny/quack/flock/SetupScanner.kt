package technology.tiny.quack.flock

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.camera.compose.CameraXViewfinder
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import technology.tiny.quack.app.DarkInside
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.RoundButton
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.kit.SetupCode
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.onboarding.CodeReader
import technology.tiny.quack.onboarding.CodeScanner
import technology.tiny.quack.settings.appSettings

/** Reads the setup code from the QR label on the duck's card, with the camera or from a photo. The picture stays on the phone. */
@Composable
internal fun SetupScanner(onDismiss: () -> Unit, found: (String) -> Unit) = Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val scanner = remember { CodeScanner(context.applicationContext) }
    var trouble by remember { mutableStateOf("") }
    val choose = rememberLauncherForActivityResult(PickVisualMedia()) { picture ->
        if (picture != null) scope.launch { CodeReader.read(picture, context)?.let(SetupCode::find)?.let(found) ?: run { trouble = "No setup code found. Try a closer photo." } }
    }
    val settings = appSettings()
    val sees = scanner.access == CodeScanner.Access.ready
    LaunchedEffect(Unit) { if (scanner.access == CodeScanner.Access.asking) scanner.ask() }
    if (sees) LaunchedEffect(Unit) {
        scanner.run(owner) { text -> SetupCode.find(text)?.let(found) ?: run { trouble = "That is another QR code. Look for the one on the duck's card." } }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scanner.look() }

    DarkInside(sees) {
        Box(Modifier.fillMaxSize().background(if (sees) Color.Black else Theme.stage)) {
            scanner.picture?.let { CameraXViewfinder(it, Modifier.fillMaxSize()) }
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    RoundButton("xmark", "Cancel", onClick = onDismiss)
                    Text("Setup code", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = if (sees) Color.White else Theme.ink)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                    when (scanner.access) {
                        CodeScanner.Access.ready -> Box(Modifier.sizeIn(maxWidth = 240.dp, maxHeight = 240.dp).aspectRatio(1f).border(3.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(28.dp)))
                        CodeScanner.Access.denied, CodeScanner.Access.blocked -> Unavailable("No camera access", "video.slash", text = "Allow the camera in Settings, or choose a photo of the card.") {
                            Button({ if (scanner.access == CodeScanner.Access.denied) scope.launch { scanner.ask() } else settings() }) { Text(if (scanner.access == CodeScanner.Access.denied) "Allow the camera" else "Open Settings") }
                        }
                        CodeScanner.Access.missing -> Unavailable("Choose a photo", "qrcode", text = "This device cannot scan live. Take a close photo of the card and choose it below.")
                        CodeScanner.Access.asking -> CircularProgressIndicator()
                    }
                }
                if (trouble.isNotEmpty()) Floating(Modifier.widthIn(max = 480.dp).semantics { liveRegion = LiveRegionMode.Assertive }, RoundedCornerShape(16.dp)) {
                    Text(trouble, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                }
                Button({ trouble = ""; choose.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, Modifier.heightIn(min = 52.dp)) {
                    Icon(symbol("photo"), null)
                    Text("Choose a photo", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}
