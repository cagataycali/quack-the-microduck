package technology.tiny.quack.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Screen
import technology.tiny.quack.kit.Doing
import technology.tiny.quack.kit.doings
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol
import technology.tiny.quack.twin.StageMeter

/** What the duck does and notices, as small pills. Each leads to where one can do something about it. `sees` leaves in what it recognises. */
@Composable
internal fun HomeNow(id: String, side: Alignment.Horizontal, modifier: Modifier = Modifier, sees: Boolean = true) {
    val flock = LocalFlock.current
    val model = AppModel.shared
    // Worked out with every reading, but composed again only when the words change.
    val now by remember(flock, id, sees) {
        derivedStateOf {
            var all = flock.duck(id)?.doings(flock.calls, flock.working).orEmpty()
            if (model.voice.isOn) all = listOf(Doing(Doing.Kind.call, "On a call with you")) + all.filter { it.kind != Doing.Kind.call }
            all.filter { sees || it.kind != Doing.Kind.sees }.take(2)
        }
    }
    val canEnd by remember(flock, id) { derivedStateOf { flock.calm.duck(id)?.live?.run { online && games.isNotEmpty() } ?: false } }
    StageMeter.count("now")
    // One that has ended stays until it has faded away.
    val shown = remember { mutableStateListOf<Pill>() }
    LaunchedEffect(now) {
        for (pill in shown) pill.state.targetState = now.any { it.id == pill.id }
        for (doing in now) if (shown.none { it.id == doing.id }) shown += Pill(doing)
    }
    LimitedText(1.6f) {
        Column(modifier, Arrangement.Bottom, side) {
            for (pill in shown) key(pill.id) {
                now.firstOrNull { it.id == pill.id }?.let { pill.last = it }
                AnimatedVisibility(pill.state, enter = fadeIn() + scaleIn(initialScale = 0.8f) + expandVertically(), exit = fadeOut() + scaleOut(targetScale = 0.8f) + shrinkVertically()) {
                    Box(Modifier.padding(top = 8.dp)) { Shown(pill.last, canEnd) }
                }
                if (pill.state.isIdle && !pill.state.currentState && !pill.state.targetState) LaunchedEffect(Unit) { shown -= pill }
            }
        }
    }
}
private class Pill(var last: Doing) {
    val id = last.id
    val state = MutableTransitionState(false).apply { targetState = true }
}

@Composable
private fun Shown(doing: Doing, canEnd: Boolean) {
    val model = AppModel.shared
    Floating(shape = CircleShape) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.clip(CircleShape).clickable(role = Role.Button) { model.go(doing.kind.goal) }.heightIn(min = 44.dp).padding(start = 14.dp, end = 16.dp, top = 6.dp, bottom = 6.dp).weight(1f, fill = false),
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                val progress = doing.progress
                if (progress != null) CircularProgressIndicator({ progress.toFloat() }, Modifier.size(20.dp), strokeWidth = 3.dp, trackColor = Theme.line)
                else Icon(symbol(doing.kind.sign), null, Modifier.size(20.dp), tint = Theme.green)
                Column {
                    Text(doing.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (doing.detail.isNotEmpty()) Text(doing.detail, style = MaterialTheme.typography.labelSmall.monospacedDigit(), color = Theme.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (doing.kind == Doing.Kind.game && canEnd) TextButton({ model.send("play", mapOf("on" to false)) { it.live.online && it.live.games.isNotEmpty() } }, Modifier.semantics { contentDescription = "End the game" }) {
                Text("End", color = Theme.amberText)
            }
        }
    }
}

private val Doing.Kind.goal: Screen
    get() = when (this) {
        Doing.Kind.call -> Screen.call
        Doing.Kind.work -> Screen.talk
        Doing.Kind.combo, Doing.Kind.effect, Doing.Kind.game, Doing.Kind.walk -> Screen.drive
        Doing.Kind.recording -> Screen.telemetry
        Doing.Kind.sees -> Screen.map
        Doing.Kind.hears -> Screen.flock
    }
private val Doing.Kind.sign: String
    get() = when (this) {
        Doing.Kind.combo -> "list.number"
        Doing.Kind.effect -> "theatermasks.fill"
        Doing.Kind.game -> "gamecontroller.fill"
        Doing.Kind.walk -> "shoeprints.fill"
        Doing.Kind.call -> "phone.fill"
        Doing.Kind.work -> "sparkles"
        Doing.Kind.recording -> "record.circle"
        Doing.Kind.sees -> "eye.fill"
        Doing.Kind.hears -> "dot.radiowaves.left.and.right"
    }
