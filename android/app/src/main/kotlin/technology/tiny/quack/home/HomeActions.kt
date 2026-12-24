package technology.tiny.quack.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Question
import technology.tiny.quack.drive.fadesAtEnds
import technology.tiny.quack.kit.DrivePin
import technology.tiny.quack.kit.action
import technology.tiny.quack.kit.isAble
import technology.tiny.quack.kit.label
import technology.tiny.quack.kit.parameters
import technology.tiny.quack.kit.shown
import technology.tiny.quack.kit.warning
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.twin.StageMeter

/** The person's favourite expressions, sounds, moves and combinations in one row, from edge to edge. The same ones as on the Drive screen. */
@Composable
internal fun HomeActions(id: String, modifier: Modifier = Modifier) {
    val flock = LocalFlock.current
    val model = AppModel.shared
    val about by remember(flock, id) { derivedStateOf { flock.about.firstOrNull { it.id == id } } }
    val duck = about ?: return
    val pins by remember(duck) { derivedStateOf { model.shelf.shown(duck, model.settings?.sounds.orEmpty()) } }
    val able by remember(flock, id) { derivedStateOf { flock.calm.duck(id)?.let { now -> pins.filter { it.isAble(now) }.map { it.id }.toSet() }.orEmpty() } }
    val playing by remember(flock, id) { derivedStateOf { flock.calm.duck(id)?.live?.control?.effect } }
    var editing by remember { mutableStateOf(Args.bool("editing")) }
    var asked by remember { mutableStateOf<DrivePin?>(null) }
    StageMeter.count("actions")

    fun warning(pin: DrivePin) = pin.warning(duck, model.settings?.withPosture.orEmpty())
    fun play(pin: DrivePin) = model.send(pin.action, pin.parameters.fields.orEmpty(), quiet = pin.kind == DrivePin.Kind.face) { it.id == id && pin.isAble(it) }

    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val scroll = rememberScrollState()
        if (pins.isEmpty()) Text("Choose a few expressions, sounds and moves to have them here.", Modifier.weight(1f).padding(start = 20.dp), style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
        else Row(Modifier.weight(1f).fadesAtEnds(scroll, 20.dp).horizontalScroll(scroll).padding(start = 20.dp, end = 12.dp).semantics { contentDescription = "Favourites" }, Arrangement.spacedBy(8.dp)) {
            for (pin in pins) Favourite(pin, pin.label(duck), on = playing == pin.name, able = pin.id in able) { if (warning(pin) == null) play(pin) else asked = pin }
        }
        FilledTonalIconButton({ editing = true }, Modifier.padding(end = 20.dp).size(48.dp)) { Icon(symbol("pencil"), "Edit favourites", Modifier.size(20.dp)) }
    }
    if (editing) HomeActionEditor(duck, pins) { editing = false }
    asked?.let { pin -> Question("${pin.label(duck)}?", warning(pin).orEmpty(), pin.label(duck), { asked = null }) { play(pin) } }
}

@Composable
private fun Favourite(pin: DrivePin, label: String, on: Boolean, able: Boolean, play: () -> Unit) {
    val ground by animateColorAsState(if (on) Theme.green else Theme.paper, label = "ground")
    Surface(
        play, Modifier.semantics { stateDescription = pin.kindName }, able, CircleShape, ground, if (on) Theme.onGreen else Theme.ink,
        border = if (on) null else BorderStroke(1.dp, Theme.line),
    ) {
        Row(Modifier.alpha(if (able || on) 1f else 0.45f).heightIn(min = 44.dp).padding(start = 14.dp, end = 18.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            Icon(symbol(pin.sign), null, Modifier.size(20.dp), tint = if (on) Theme.onGreen else pin.tint)
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

internal val DrivePin.sign: String
    get() = when (kind) { DrivePin.Kind.face -> "face.smiling"; DrivePin.Kind.sound -> "speaker.wave.2.fill"; DrivePin.Kind.move -> "figure.dance"; DrivePin.Kind.combo -> "list.number" }
internal val DrivePin.tint: Color @Composable get() = if (kind == DrivePin.Kind.face) Theme.amber else Theme.green
internal val DrivePin.kindName: String
    get() = when (kind) { DrivePin.Kind.face -> "Expression"; DrivePin.Kind.sound -> "Sound"; DrivePin.Kind.move -> "Move"; DrivePin.Kind.combo -> "Combination" }
