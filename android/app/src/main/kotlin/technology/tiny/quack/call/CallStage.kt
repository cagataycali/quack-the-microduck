package technology.tiny.quack.call

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.delay
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.RoundButton
import technology.tiny.quack.app.RowLine
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.call.VoiceSession.Speaker
import technology.tiny.quack.call.VoiceSession.Through
import technology.tiny.quack.camera.CameraView
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic

/** The running call: who speaks, what was said, and the buttons. */
@Composable
internal fun CallStage(room: PaddingValues) {
    val flock = LocalFlock.current
    val through = AppModel.shared.voice.through
    val calm = flock.calm
    val title = if (through is Through.Duck) calm.duck(through.id)?.name ?: "Duck" else calm.focus?.name ?: calm.targets.singleOrNull()?.name ?: "Your ducks"
    BoxWithConstraints(Modifier.fillMaxSize().padding(room)) {
        val wide = maxHeight < 420.dp || maxWidth > 760.dp
        if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(0.46f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                // Above the buttons of a phone held sideways only one thing has room, so the name stands beside the duck.
                if (this@BoxWithConstraints.maxHeight < 420.dp) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val duck = min(maxHeight - 28.dp, 160.dp)
                    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                        if (duck >= 56.dp) Picture(duck)
                        CallHeader(title, Modifier.weight(1f).verticalScroll(rememberScrollState()), Alignment.Start)
                    }
                } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    CallHeader(title)
                    Picture(min(this@BoxWithConstraints.maxWidth * 0.34f, this@BoxWithConstraints.maxHeight * 0.46f))
                }
                CallControls()
            }
            CallCaptions(title, Modifier.weight(0.54f).fillMaxHeight())
        } else Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            CallHeader(title)
            Picture(min(this@BoxWithConstraints.maxWidth * 0.6f, this@BoxWithConstraints.maxHeight * if (LocalDensity.current.fontScale > 1.5f) 0.22f else 0.36f))
            CallCaptions(title, Modifier.weight(1f).fillMaxWidth())
            CallControls()
        }
    }
}

@Composable
private fun CallHeader(title: String, modifier: Modifier = Modifier, side: Alignment.Horizontal = Alignment.CenterHorizontally) {
    val voice = AppModel.shared.voice
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(2.dp), side) {
        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val style = MaterialTheme.typography.bodyMedium
        val started = voice.started
        if (voice.waiting.isNotEmpty()) Text(voice.waiting, style = style, color = if (voice.waiting == "Calling") Theme.sub else Theme.amberText, textAlign = if (side == Alignment.Start) TextAlign.Start else TextAlign.Center)
        else if (started != null) {
            val seconds by produceState((Clock.now() - started).toInt(), started) { while (true) { val now = Clock.now() - started; value = now.toInt(); delay(((1 - now % 1) * 1000).toLong() + 5) } }
            Text(clock(seconds), style = style.monospacedDigit(), color = Theme.sub)
        }
    }
}
/** 4:07, and 1:04:07 after an hour. */
internal fun clock(seconds: Int): String {
    val rest = "%02d".format(seconds % 60)
    return if (seconds < 3600) "${seconds / 60}:$rest" else "${seconds / 3600}:${"%02d".format(seconds / 60 % 60)}:$rest"
}

/** The duck, or what it sees. */
@Composable
private fun Picture(size: Dp) {
    val calm = LocalFlock.current.calm
    val through = AppModel.shared.voice.through
    val duck: Duck? = if (through is Through.Duck) calm.duck(through.id) else calm.focus ?: calm.targets.firstOrNull()
    var camera by retain { mutableStateOf(false) }
    Box(Modifier.padding(vertical = 14.dp)) {
        SpeakerRing(size) {
            AnimatedContent(camera && duck?.live?.camera == true, label = "eyes") { sees ->
                if (sees && duck != null) CameraView(duck, Modifier.fillMaxSize(), boxes = false) else TwinPorthole(duck?.id, size)
            }
        }
        if (duck?.live?.camera == true) RoundButton(if (camera) "bird.fill" else "video.fill", if (camera) "Show the duck" else "Show what the duck sees", Modifier.align(Alignment.BottomEnd)) { camera = !camera }
    }
}

/** Grows with the voice of whoever speaks: amber for the duck, green for the person. A tap interrupts the duck. */
@Composable
private fun SpeakerRing(size: Dp, content: @Composable () -> Unit) {
    val voice = AppModel.shared.voice
    val speaker = voice.speaker
    val still = reduceMotion()
    val color by animateColorAsState(if (speaker == Speaker.duck) Theme.amber else Theme.green, label = "speaker")
    val edge by animateColorAsState(if (speaker == Speaker.nobody) Theme.line else color, label = "edge")
    // Read only while drawing, so that a loud voice does not build the screen again fifteen times a second.
    val level = animateFloatAsState(voice.level.toFloat(), tween(120), label = "level")
    Box(
        Modifier.size(size)
            .clearAndSetSemantics {
                contentDescription = when (speaker) { Speaker.duck -> "The duck is speaking"; Speaker.person -> "You are speaking"; Speaker.nobody -> "Nobody is speaking" }
                onClick("Interrupt") { voice.interrupt(); true }
            }
            .pointerInput(voice) { detectTapGestures { voice.interrupt() } }
            .drawBehind {
                val loud = level.value
                if (loud > 0.001f) repeat(3) { i ->
                    val grown = if (still) 1 + 0.03f * i else 1 + loud * (0.07f + 0.075f * i)
                    drawCircle(color.copy(alpha = (0.5f - i * 0.15f) * minOf(1f, loud * 8)), this.size.minDimension / 2 * grown, style = Stroke(3.dp.toPx()))
                }
            },
        Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize().drawWithContent {
                drawContent()
                val line = 3.dp.toPx()
                drawCircle(edge, (this.size.minDimension - line) / 2, style = Stroke(line))
            }.clip(CircleShape),
            Alignment.Center,
        ) { content() }
    }
}

@Composable
private fun CallControls() {
    val voice = AppModel.shared.voice
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)) {
        if (voice.through == Through.Phone) {
            CallButton(if (voice.muted) "Unmute" else "Mute", if (voice.muted) "mic.slash.fill" else "mic.fill", on = voice.muted) { voice.muted = !voice.muted }
            RouteButton()
        }
        CallButton("End", "phone.down.fill", label = "End the call", strong = true) { voice.stop() }
    }
    Haptic(HapticFeedbackType.SegmentTick, voice.muted) { voice.isOn }
}

/** Loudspeaker or earpiece; with headphones around, a choice of all of them. Nothing where there is nothing to choose. */
@Composable
private fun RouteButton() {
    val audio = PhoneAudio.shared
    val route = audio.route
    val routes = audio.routes
    var choosing by remember { mutableStateOf(false) }
    if (routes.size < 2) return Spacer(Modifier)
    if (routes.any { !it.builtIn }) CallButton(route.name, route.symbol, label = "Sound output, ${route.name}") { choosing = true }
    else {
        val loud = route.kind == AudioRoute.Kind.speaker
        CallButton("Speaker", if (loud) "speaker.wave.2.fill" else "speaker.fill", on = loud, isSwitch = true) { audio.toggleSpeaker() }
    }
    if (choosing) Sheet({ choosing = false }, "Sound output") { close ->
        Section(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            for (one in routes) item({ audio.choose(one); close { choosing = false } }) {
                RowLine(one.name, sign = one.symbol, color = Theme.ink, modifier = Modifier.semantics { selected = one == route }) {
                    if (one == route) Icon(symbol("checkmark"), null, tint = Theme.green)
                }
            }
        }
    }
}
