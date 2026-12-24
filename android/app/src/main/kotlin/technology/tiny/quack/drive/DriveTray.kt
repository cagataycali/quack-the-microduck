package technology.tiny.quack.drive

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Screen
import technology.tiny.quack.camera.CameraClipChip
import technology.tiny.quack.kit.DrivePin
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic

/** The drawers under the thumb. One is open at a time, and the picture stays in sight. */
enum class DriveTray(val title: String, val symbol: String) {
    moves("Moves", "sparkles"), faces("Faces", "face.smiling"), sounds("Sounds", "speaker.wave.2.fill"), light("Light", "lightbulb.fill"),
    body("Body", "slider.horizontal.3"), combo("Combo", "list.number"), games("Games", "soccerball");
    companion object { fun named(name: String?): DriveTray? = entries.firstOrNull { it.name == name } }
}

/** @param small only the pictures, for a low screen */
@Composable
internal fun DriveTrayBar(deck: DriveDeck, modifier: Modifier = Modifier, small: Boolean = false) {
    // Back closes the open drawer before it leaves the screen. Added only while one is open, so it comes before the others.
    if (deck.tray != null) BackHandler { deck.open(null) }
    val named = !small && LocalDensity.current.fontScale <= 1.3f
    LimitedText {
        Floating(modifier.then(if (small) Modifier else Modifier.widthIn(max = 460.dp)), RoundedCornerShape(28.dp)) {
            Row(Modifier.padding(horizontal = 4.dp).selectableGroup()) {
                for (tray in DriveTray.entries) {
                    val on = deck.tray == tray
                    val fill by animateColorAsState(if (on) Theme.green.copy(alpha = 0.2f) else Color.Transparent, label = "tray")
                    val ink = if (on) Theme.green else Theme.ink
                    Column(
                        (if (small) Modifier.width(48.dp) else Modifier.weight(1f)).heightIn(min = if (small) 48.dp else 60.dp).clip(RoundedCornerShape(24.dp))
                            .selectable(on, role = Role.Tab) { deck.open(if (on) null else tray) }.semantics(mergeDescendants = true) { if (!named) contentDescription = tray.title },
                        Arrangement.spacedBy(1.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.background(fill, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp)) { Icon(symbol(tray.symbol), null, Modifier.size(22.dp), tint = ink) }
                        if (named) Text(tray.title, style = MaterialTheme.typography.labelSmall, fontSize = 10.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = ink, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
    Haptic(HapticFeedbackType.SegmentTick, deck.tray)
}

@Composable
internal fun DriveTrayPanel(deck: DriveDeck, tray: DriveTray, modifier: Modifier = Modifier) {
    // Full of small words, so it covers more of the picture than the rest does.
    Floating(modifier, RoundedCornerShape(28.dp), Theme.pane.copy(alpha = 0.92f)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(start = 20.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tray.title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                TrayAction(deck, tray)
                IconButton({ deck.open(null) }) { Icon(symbol("xmark"), "Close", Modifier.size(20.dp), tint = Theme.faint) }
            }
            Box(Modifier.weight(1f)) {
                when (tray) {
                    DriveTray.moves -> MovesTray(deck)
                    DriveTray.faces -> FacesTray(deck)
                    DriveTray.sounds -> SoundsTray(deck)
                    DriveTray.light -> LightTray(deck)
                    DriveTray.body -> BodyTray(deck)
                    DriveTray.combo -> ComboTray(deck)
                    DriveTray.games -> GamesTray(deck)
                }
            }
        }
    }
}
/** The one thing beside a tray's title. */
@Composable
private fun TrayAction(deck: DriveDeck, tray: DriveTray) {
    val targets = LocalFlock.current.calm.targets
    @Composable fun Act(text: String, sign: String, enabled: Boolean = true, onClick: () -> Unit) = TextButton(onClick, enabled = enabled) {
        Icon(symbol(sign), null, Modifier.padding(end = 6.dp).size(18.dp)); Text(text)
    }
    when (tray) {
        DriveTray.moves -> Act("Find moves", "magnifyingglass") { deck.model.go(Screen.moves) }
        DriveTray.sounds -> if (targets.any { !it.isReal }) Act(if (DriveSpeaker.muted) "Unmute" else "Mute", if (DriveSpeaker.muted) "speaker.slash.fill" else "speaker.wave.2") { DriveSpeaker.muted = !DriveSpeaker.muted }
        DriveTray.body -> Act("Straighten", "arrow.counterclockwise", targets.any { it.free }, deck::straighten)
        DriveTray.games -> if (targets.any { it.online && it.games.isNotEmpty() }) Act("End game", "xmark.circle", onClick = deck::endGames)
        else -> {}
    }
}

/** A row that scrolls sideways fades at its ends, so it shows that there is more. */
internal fun Modifier.fadesAtEnds(scroll: ScrollState, edge: Dp) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val side = edge.toPx()
    if (scroll.value > 0) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, side), size = Size(side, size.height), blendMode = BlendMode.DstIn)
    if (scroll.value < scroll.maxValue) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - side, size.width), Offset(size.width - side, 0f), Size(side, size.height), blendMode = BlendMode.DstIn)
}

/** The person's favourites, one tap away while driving. */
@Composable
internal fun DriveFavourites(deck: DriveDeck, edge: Dp) {
    val flock = LocalFlock.current
    val calm = flock.calm
    val held = calm.targets.filter { it.isReal && it.live.control.holding }
    val scroll = rememberScrollState()
    Row(
        Modifier.fadesAtEnds(scroll, edge).horizontalScroll(scroll).padding(horizontal = edge).semantics { contentDescription = "Favourites"; testTag = "Favourites" },
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        calm.focus?.let { CameraClipChip(VideoFeed.shared(it.id, flock)) }
        if (held.isNotEmpty()) DriveChip("Release", { Icon(symbol("hand.raised.fill"), null, Modifier.size(18.dp), tint = Theme.amberText) }, ink = Theme.amberText, hint = "This phone lets go of the controls", onClick = {
            deck.model.attempt { flock.halt(held.map { it.id }, release = true) }
        })
        for (pin in deck.shown) {
            DriveChip(
                deck.label(pin), { PinArt(pin) }, enabled = deck.canPlay(pin), playing = calm.targets.any { it.control.effect == pin.name },
                menu = { close -> DrivePinItem(deck, pin, close) }, onClick = { deck.play(pin) },
            )
        }
    }
}
@Composable
private fun PinArt(pin: DrivePin) = when (pin.kind) {
    DrivePin.Kind.face -> FaceArt(pin.name, Modifier.size(30.dp, 25.dp))
    DrivePin.Kind.move -> Icon(symbol(DriveTray.moves.symbol), null, Modifier.size(18.dp), tint = Theme.green)
    DrivePin.Kind.sound -> Icon(symbol(DriveTray.sounds.symbol), null, Modifier.size(18.dp), tint = Theme.green)
    DrivePin.Kind.combo -> Icon(symbol(DriveTray.combo.symbol), null, Modifier.size(18.dp), tint = Theme.green)
}
@Composable
internal fun DriveChip(
    text: String, picture: @Composable () -> Unit, ink: Color = Theme.ink, enabled: Boolean = true, playing: Boolean = false, hint: String? = null, menu: (@Composable (() -> Unit) -> Unit)? = null, onClick: () -> Unit,
) = DrivePress(onClick, enabled = enabled, playing = playing, shape = CircleShape, color = Theme.pane, hint = hint, menu = menu) {
    Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        picture()
        Text(text, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1)
    }
}
