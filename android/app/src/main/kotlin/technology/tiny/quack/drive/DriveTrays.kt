package technology.tiny.quack.drive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Screen
import technology.tiny.quack.kit.DriveGame
import technology.tiny.quack.kit.DrivePin
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.facts
import technology.tiny.quack.kit.near
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

// What the duck can do at a tap: moves, faces, sounds and games.

/** Two tiles in a row, or one when the words are big. */
@Composable
private fun TrayGrid(least: Dp = 140.dp, content: LazyGridScope.() -> Unit) = LazyVerticalGrid(
    if (LocalDensity.current.fontScale > 1.5f) GridCells.Fixed(1) else GridCells.Adaptive(least),
    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content,
)
private fun LazyGridScope.whole(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
internal fun MovesTray(deck: DriveDeck) {
    val targets = LocalFlock.current.calm.targets
    val moves = deck.moves
    TrayGrid {
        if (moves.isEmpty()) whole { DriveEmpty(DriveTray.moves.symbol, "Nothing learned yet. Find moves that people published for this duck.") { Button({ deck.model.go(Screen.moves) }) { Text("Find moves") } } }
        items(moves, { it.name }) { move ->
            DriveTile(
                move.label, move.facts, if (move.trusted) "" else "Falls over", targets.any { it.control.effect == move.name }, targets.any(canDo(move.name)),
                hint = move.about.ifEmpty { null }, menu = { DrivePinItem(deck, DrivePin(DrivePin.Kind.move, move.name), it) },
            ) { deck.perform(move) }
        }
    }
}

@Composable
internal fun FacesTray(deck: DriveDeck) {
    val targets = LocalFlock.current.calm.targets
    val faces = deck.faces
    TrayGrid(78.dp) {
        if (faces.isEmpty()) whole { DriveEmpty("face.dashed", "The duck offers no expressions now.") }
        items(faces, { it }) { face ->
            DrivePress(
                { deck.express(face) }, Modifier.fillMaxWidth(), targets.any(canShow(face)), targets.any { it.control.effect == face },
                menu = { DrivePinItem(deck, DrivePin(DrivePin.Kind.face, face), it) },
            ) {
                Column(Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                    FaceArt(face, Modifier.size(46.dp, 38.dp))
                    Text(face.titled, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun SoundsTray(deck: DriveDeck) {
    val ready = LocalFlock.current.calm.targets.any { it.ready }
    val volume = deck.lead?.live?.volume
    val sounds = deck.sounds
    TrayGrid(96.dp) {
        items(sounds, { it }) { sound ->
            if (sound == HELD) HeldSound(deck, ready) else DrivePress(
                { deck.sound(sound) }, Modifier.fillMaxWidth(), ready, menu = { DrivePinItem(deck, DrivePin(DrivePin.Kind.sound, sound), it) },
            ) { SoundFace(sound) }
        }
        whole {
            if (volume != null) DriveSlider("Volume", (deck.volume.held ?: (volume / 100)) * 100, 0.0..100.0, 0.0, "speaker.fill", "speaker.wave.3.fill", { "${near(it)}%" }, ready) { deck.volume.change(it / 100) }
            else Text("This duck does not say how loud it is.", Modifier.fillMaxWidth().padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = Theme.faint, textAlign = TextAlign.Center)
        }
    }
}
@Composable
internal fun SoundFace(name: String, ink: Color = Theme.ink, hint: String? = null) {
    Column(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(symbol("waveform"), null, Modifier.size(18.dp), tint = ink)
            Text(name.titled, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.75f))
    }
}

@Composable
internal fun GamesTray(deck: DriveDeck) {
    val flock = LocalFlock.current
    val targets = flock.calm.targets
    val real = targets.any { it.isReal }
    val photo = { duck: Duck -> duck.free && duck.isReal && duck.live.seat != true }
    TrayGrid {
        // How far the ball is changes all the time, so these lines read the ducks themselves.
        for (duck in targets) if (duck.live.online && duck.live.games.isNotEmpty()) whole { GameNews(duck.id, named = targets.size > 1) }
        items(DriveGame.all.filter { !it.real || real }, { it.id }) { game ->
            DriveTile(game.label, game.about, playing = targets.any(game::runs), enabled = targets.any(game::canStart), sign = sign(game)) { deck.start(game) }
        }
        if (real) item {
            DriveTile("Take a photo", "Poses, counts down and keeps it", playing = targets.any { it.control.effect == "photo" }, enabled = targets.any(photo), sign = "camera.fill") { deck.model.send("photo", to = photo) }
        }
    }
}
private fun sign(game: DriveGame): String = when (game.symbol) {
    "sports_soccer" -> "soccerball"; "point_scan" -> "scope"; "conversion_path" -> "point.topleft.down.to.point.bottomright.curvepath"
    "back_hand" -> "hand.raised"; "directions_walk" -> "figure.walk"; else -> "gamecontroller.fill"
}
@Composable
private fun GameNews(id: String, named: Boolean) {
    val duck = LocalFlock.current.duck(id) ?: return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (news in DriveGame.news(duck)) Row(
            Modifier.fillMaxWidth().background(Theme.green.copy(alpha = 0.16f), RoundedCornerShape(16.dp)).padding(12.dp).semantics(mergeDescendants = true) {},
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Icon(symbol("gamecontroller.fill"), null, tint = Theme.green)
            Column {
                Text(if (named) "${duck.name} · ${news.title}" else news.title, style = MaterialTheme.typography.labelLarge)
                if (news.detail.isNotEmpty()) Text(news.detail, style = MaterialTheme.typography.bodySmall.monospacedDigit(), color = Theme.faint)
            }
        }
    }
}

/** Something with a name and a few words about it. */
@Composable
internal fun DriveTile(
    title: String, detail: String = "", warning: String = "", playing: Boolean = false, enabled: Boolean = true, sign: String? = null, hint: String? = null,
    menu: (@Composable (() -> Unit) -> Unit)? = null, onClick: () -> Unit,
) = DrivePress(onClick, Modifier.fillMaxWidth(), enabled, playing, hint = hint, menu = menu) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        if (sign != null) Icon(symbol(sign), null, tint = Theme.green)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (warning.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(symbol("exclamationmark.triangle.fill"), null, Modifier.size(14.dp), tint = Theme.amberText)
                Text(warning, style = MaterialTheme.typography.labelSmall, color = Theme.amberText)
            }
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = Theme.faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (playing) Box(Modifier.size(20.dp)) { CircularProgressIndicator(strokeWidth = 2.dp) }
    }
}
