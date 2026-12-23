package technology.tiny.quack.call

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Floating
import technology.tiny.quack.camera.CameraView
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.LiveSessionLink.Doing
import technology.tiny.quack.kit.LiveSessionReaction
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Rounded
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** The running session: what the duck sees, what it answers, and the buttons. */
@Composable
internal fun LiveStage(duck: Duck, room: PaddingValues) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(room)) {
        if (maxHeight < 420.dp || maxWidth > 760.dp) Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), Arrangement.spacedBy(20.dp)) {
            Eyes(duck, Modifier.weight(0.58f).fillMaxHeight())
            Column(Modifier.weight(0.42f).fillMaxHeight(), Arrangement.spacedBy(12.dp)) { LiveWords(duck, Modifier.weight(1f)); LiveControls() }
        } else Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
            Eyes(duck, Modifier.fillMaxWidth().height(this@BoxWithConstraints.maxHeight * if (LocalDensity.current.fontScale > 1.5f) 0.36f else 0.52f))
            LiveWords(duck, Modifier.weight(1f))
            LiveControls()
        }
    }
}

/** What the duck sees, with the duck itself in the corner. */
@Composable
private fun Eyes(duck: Duck, modifier: Modifier) {
    val camera = AppModel.shared.session.camera
    Box(modifier) {
        val picture = Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp))
        Box(Modifier.fillMaxSize().clearAndSetSemantics { contentDescription = if (duck.isReal) "What ${duck.name} sees" else "What your camera shows ${duck.name}" }) {
            if (camera != null) PhoneCameraView(camera, picture) else CameraView(duck, picture, boxes = false)
        }
        LiveStatus(Modifier.align(Alignment.TopStart).padding(12.dp))
        TwinPorthole(duck.id, 104.dp, Modifier.align(Alignment.BottomEnd).padding(12.dp).border(3.dp, Theme.amber, CircleShape))
    }
}

@Composable
private fun LiveControls() {
    val live = AppModel.shared.session
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)) {
        if (live.camera != null) CallButton("Flip", "arrow.triangle.2.circlepath.camera.fill", label = "Use the ${if (live.front) "back" else "front"} camera") { live.front = !live.front }
        CallButton("End", "eye.slash.fill", label = "End the live session", strong = true) { live.stop() }
    }
}

/** What it does now, and how loud the microphone is. */
@Composable
private fun LiveStatus(modifier: Modifier) {
    val live = AppModel.shared.session
    val connecting = live.state == LiveSession.State.Connecting
    val doing = live.doing
    val text = when {
        connecting -> "Connecting"
        doing == Doing.Thinking -> "Thinking"
        doing is Doing.Waiting -> "Trying again in ${until(doing.until)}"
        doing == Doing.Late -> "Skipped a late answer"
        else -> "Watching and listening"
    }
    Floating(modifier.semantics(mergeDescendants = true) {}, CircleShape) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (connecting || doing == Doing.Thinking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            else {
                val ear = live.duckListens
                Icon(symbol(if (ear) "ear.fill" else "mic.fill"), null, Modifier.size(18.dp).graphicsLayer { alpha = if (ear) 1f else 0.45f + 0.55f * live.level.toFloat() }, tint = Theme.green)
            }
            Text(text, style = MaterialTheme.typography.labelLarge.monospacedDigit(), fontWeight = FontWeight.SemiBold)
        }
    }
}
@Composable
private fun until(then: Instant): String {
    fun left() = Duration.between(Instant.now(), then).toMillis().coerceAtLeast(0)
    val seconds by produceState(((left() + 999) / 1000).toInt(), then) { while (left() > 0) { value = ((left() + 999) / 1000).toInt(); delay(left() % 1000 + 5) }; value = 0 }
    return clock(seconds)
}

@Composable
private fun LiveWords(duck: Duck, modifier: Modifier) {
    val reactions = AppModel.shared.session.reactions
    Box(modifier.fillMaxWidth()) {
        EndList(reactions, reactions.lastOrNull()?.id, LiveSessionReaction::id, gap = 14) { Reaction(it, it.id == reactions.last().id, Modifier.animateItem()) }
        if (reactions.isEmpty()) Empty(if (duck.isReal) "${duck.name} answers here when it noticed something." else "Show ${duck.name} something, or say hello.")
    }
}
@Composable
private fun Reaction(reaction: LiveSessionReaction, isLast: Boolean, modifier: Modifier) {
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(3.dp)) {
        Text(reaction.expression.titled, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Theme.amberText)
        if (reaction.message.isNotEmpty()) Text(
            reaction.message, style = if (isLast) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge,
            fontFamily = Rounded, color = if (isLast) Theme.ink else Theme.sub,
        )
    }
}
