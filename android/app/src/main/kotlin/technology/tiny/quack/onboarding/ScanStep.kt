package technology.tiny.quack.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.camera.compose.CameraXViewfinder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.DarkInside
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.app.LocalRoom
import technology.tiny.quack.app.RoundButton
import technology.tiny.quack.app.SystemBars
import technology.tiny.quack.app.low
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.kit.PairingLink
import technology.tiny.quack.kit.ScannedCode
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic
import technology.tiny.quack.settings.appSettings

/**
 * Finds the dashboard's code with the camera or in a picture, and says where to look for it.
 *
 * @param paused the camera rests while something lies over it
 */
@Composable
fun ScanStep(close: () -> Unit, typeInstead: () -> Unit, found: (PairingLink) -> Unit, paused: Boolean = false) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val scanner = remember { CodeScanner(context.applicationContext) }
    var advice by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    var wrong by remember { mutableIntStateOf(0) }

    fun refuse(words: String) { wrong += 1; advice = words }
    fun read(text: String) {
        if (done || paused) return
        when (val code = ScannedCode(text)) {
            is ScannedCode.Link -> { advice = ""; done = true; scope.launch { delay(450); found(code.link) } } // A moment to see that it worked.
            else -> refuse(code.advice.orEmpty())
        }
    }
    val choose = rememberLauncherForActivityResult(PickVisualMedia()) { picture ->
        if (picture != null) scope.launch { CodeReader.read(picture, context)?.let(::read) ?: refuse("There is no code in this picture. Choose one that shows the whole code, straight from the front.") }
    }
    val sees = scanner.access == CodeScanner.Access.ready
    if (sees && !paused) LaunchedEffect(Unit) { scanner.run(owner, ::read) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scanner.look() }
    // An emulator has nothing to scan: `--es scan <text>` pretends the camera saw a code.
    LaunchedEffect(Unit) { Args.string("scan")?.let { delay(1000); read(it) } }
    Haptic(HapticFeedbackType.Confirm, done)
    Haptic(HapticFeedbackType.Reject, wrong)

    if (sees) SystemBars(lightSigns = true)
    DarkInside(sees) {
        Box(Modifier.fillMaxSize().background(if (sees) Color.Black else Theme.stage)) {
            scanner.picture?.let { CameraXViewfinder(it, Modifier.fillMaxSize()) }
            val across = windowSize().low
            val big = bigText
            val finder: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier, Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    if (sees) FinderFrame(done, Modifier.weight(1f, fill = false)) else NoCamera(scanner.access, Modifier.weight(1f, fill = false)) { scope.launch { scanner.ask() } }
                    AnimatedVisibility(advice.isNotEmpty() && !big, enter = scaleIn(initialScale = 0.9f) + fadeIn(), exit = fadeOut()) { AdviceCard(advice) }
                }
            }
            val steps: @Composable (Modifier) -> Unit = { modifier ->
                Steps(if (big) advice else "", modifier, typeInstead) { choose.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
            }
            Box(Modifier.fillMaxSize().padding(LocalRoom.current)) {
                if (across) Row(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                    finder(Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp))
                    steps(Modifier.width(380.dp))
                } else Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 64.dp, bottom = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                    finder(Modifier.weight(1f).fillMaxWidth())
                    steps(Modifier.widthIn(max = 560.dp).heightIn(max = if (big) 380.dp else Dp.Infinity))
                }
                val light: @Composable () -> Unit = {
                    if (sees && scanner.hasTorch) RoundButton(if (scanner.torch) "flashlight.on.fill" else "flashlight.off.fill", if (scanner.torch) "Light off" else "Light on", on = scanner.torch) { scanner.torch = !scanner.torch }
                }
                // Sideways the steps stand on the right, so both buttons are on the left.
                if (across) Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp)) { RoundButton("xmark", "Close", onClick = close); light() }
                else Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.SpaceBetween) { RoundButton("xmark", "Close", onClick = close); light() }
            }
        }
    }
}

/** Where the code is, and the ways without a camera. The buttons stay in sight while the steps above them scroll. */
@Composable
private fun Steps(advice: String, modifier: Modifier, type: () -> Unit, choose: () -> Unit) = Floating(modifier.fillMaxWidth(), RoundedCornerShape(28.dp)) {
    Column(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            // Big text leaves no room above the panel, so the advice comes first in it.
            if (advice.isNotEmpty()) Text(advice, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, style = MaterialTheme.typography.titleSmall, color = Theme.amberText)
            Text("Scan the code on your dashboard", Modifier.padding(bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            StepLine(1, "Open your dashboard on a computer or tablet.")
            StepLine(2, "Go to **Settings → Phones**, give this phone a name and choose **Pair a phone**.")
            StepLine(3, "Hold this phone in front of the code. It works once, within five minutes.")
        }
        LimitedText(1.5f) {
            // Both as high as the one with more lines.
            Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) {
                WayButton("link", "Use the link instead", Modifier.weight(1f), type)
                WayButton("photo", "Choose a picture", Modifier.weight(1f), choose)
            }
        }
    }
}
@Composable
private fun WayButton(sign: String, title: String, modifier: Modifier, action: () -> Unit) = FilledTonalButton(action, modifier.fillMaxHeight().heightIn(min = 52.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
    Icon(symbol(sign), null, Modifier.size(20.dp))
    Text(title, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
}

/** What the camera saw instead of a pairing code, and what to do. */
@Composable
private fun AdviceCard(text: String) = Floating(Modifier.widthIn(max = 560.dp).semantics { liveRegion = LiveRegionMode.Assertive }) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(symbol("exclamationmark.triangle.fill"), null, tint = Theme.amberText)
        Text(text, style = MaterialTheme.typography.titleSmall, color = Theme.amberText)
    }
}

@Composable
fun StepLine(number: Int, text: String) = Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
    Box(Modifier.size(24.dp * LocalDensity.current.fontScale.coerceIn(1f, 2f)).background(Theme.green, CircleShape), Alignment.Center) { Text("$number", style = MaterialTheme.typography.labelMedium, color = Theme.onGreen) }
    Text(marked(text), Modifier.weight(1f).align(Alignment.CenterVertically), style = MaterialTheme.typography.bodyMedium)
}

/** Four corners that close in when a code was read. */
@Composable
private fun FinderFrame(done: Boolean, modifier: Modifier = Modifier) {
    val still = reduceMotion()
    val breath by rememberInfiniteTransition(label = "finder").animateFloat(1f, if (still) 1f else 1.03f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "breath")
    val closed by animateFloatAsState(if (done) 0.82f else 1f, label = "closed")
    val color = if (done) Theme.green else Color.White
    Box(modifier.sizeIn(maxWidth = 260.dp, maxHeight = 260.dp).aspectRatio(1f).scale(if (done) closed else breath).semantics { contentDescription = if (done) "Code found" else "Camera, looking for the pairing code" }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val arm = size.width * 0.2f
            val bend = size.width * 0.12f
            val path = Path()
            for ((x, y) in listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f)) {
                val corner = Offset(size.width * x, size.height * y)
                val dx = if (x == 0f) 1 else -1
                val dy = if (y == 0f) 1 else -1
                path.moveTo(corner.x, corner.y + dy * (arm + bend))
                path.lineTo(corner.x, corner.y + dy * bend)
                path.quadraticTo(corner.x, corner.y, corner.x + dx * bend, corner.y)
                path.lineTo(corner.x + dx * (arm + bend), corner.y)
            }
            // A dark edge under the light one, for a white wall.
            drawPath(path, Color.Black.copy(alpha = 0.3f), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, color, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        AnimatedVisibility(done, enter = scaleIn() + fadeIn()) { Box(Modifier.size(76.dp).background(Theme.green, CircleShape), Alignment.Center) { Icon(symbol("checkmark"), null, Modifier.size(44.dp), tint = Theme.onGreen) } }
    }
}

/** Android's own question only says "take pictures and record video", so this says first what for. */
@Composable
private fun NoCamera(access: CodeScanner.Access, modifier: Modifier = Modifier, ask: () -> Unit) {
    val settings = appSettings()
    val (title, text) = when (access) {
        CodeScanner.Access.asking -> "The camera reads the code" to "Quack uses it here only to find the code. No picture is kept or sent. Android asks you next."
        CodeScanner.Access.denied -> "Quack may not use the camera" to "Allow the camera to scan the code, or use the link instead."
        CodeScanner.Access.blocked -> "Quack may not use the camera" to "Allow the camera for Quack in Settings, or use the link instead."
        else -> "No camera here" to "Copy the link on the dashboard and use it here instead."
    }
    Column(modifier.widthIn(max = 440.dp).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        if (!bigText) PixelDuck(Modifier.width(110.dp), if (access == CodeScanner.Access.asking) Shell.cream else Shell.graphite, animated = true)
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, color = Theme.ink)
        Text(text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = Theme.sub)
        when (access) {
            CodeScanner.Access.asking -> Button(ask, Modifier.heightIn(min = 52.dp)) { Text("Continue", style = MaterialTheme.typography.titleMedium) }
            CodeScanner.Access.denied -> Button(ask, Modifier.heightIn(min = 52.dp)) { Text("Allow the camera", style = MaterialTheme.typography.titleMedium) }
            CodeScanner.Access.blocked -> Button(settings, Modifier.heightIn(min = 52.dp)) { Text("Open Settings", style = MaterialTheme.typography.titleMedium) }
            else -> {}
        }
    }
}
