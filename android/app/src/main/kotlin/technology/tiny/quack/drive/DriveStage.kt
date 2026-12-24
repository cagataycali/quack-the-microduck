package technology.tiny.quack.drive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalRoom
import technology.tiny.quack.app.RoundButton
import technology.tiny.quack.camera.CameraFloatOption
import technology.tiny.quack.camera.CameraCovers
import technology.tiny.quack.camera.CameraKeeper
import technology.tiny.quack.camera.CameraView
import technology.tiny.quack.camera.coversCamera
import technology.tiny.quack.camera.hasCamera
import technology.tiny.quack.flock.Moving
import technology.tiny.quack.kit.DriveGrid
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.look.StatusDot
import technology.tiny.quack.look.Theme
import technology.tiny.quack.map.MapCanvas
import technology.tiny.quack.twin.TwinView

/** What fills the Drive screen: the camera, the duck in 3D or the map. When several ducks are meant they are on a wall instead. */
@Composable
internal fun DriveStage(deck: DriveDeck, wide: Boolean, low: Boolean, height: Dp) {
    val room = LocalRoom.current
    val top = if (low) 0.dp else room.calculateTopPadding() + 64.dp
    val bottom = if (low) 0.dp else room.calculateBottomPadding() + if (wide) 0.dp else (height - top - room.calculateBottomPadding()) * 0.5f
    val duck = LocalFlock.current.calm.focus
    val density = LocalDensity.current
    // What the camera says itself stays between the bar at the top and the hints, however tall those are.
    val words = remember(deck, top, bottom, low, density) {
        object : PaddingValues {
            override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp
            override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp
            override fun calculateTopPadding() = if (low) 72.dp else top
            override fun calculateBottomPadding() = maxOf(bottom, deck.hints?.let { with(density) { (deck.floor - it).toDp() } } ?: 0.dp)
        }
    }
    AnimatedContent(duck?.let { it.id to deck.main(it) }, Modifier.fillMaxSize().onGloballyPositioned { deck.floor = it.positionInWindow().y + it.size.height }.background(Theme.stage), transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "stage") { shown ->
        if (shown != null) Moving(shown.first) { DriveScene(shown.second, it, Modifier.fillMaxSize(), PaddingValues(top = top, bottom = bottom), words, big = true, corner = deck.small(it) != null) }
    }
}

/** @param corner another picture lies over its right top corner */
@Composable
internal fun DriveScene(scene: DriveDeck.Scene, duck: Duck, modifier: Modifier = Modifier, insets: PaddingValues = PaddingValues(), words: PaddingValues = insets, big: Boolean = false, corner: Boolean = false) {
    when (scene) {
        DriveDeck.Scene.camera -> CameraView(duck, modifier, boxes = big, aims = big, insets = insets, words = words, floats = big)
        // The floor fades out under the controls, and the duck stands beside the small picture.
        DriveDeck.Scene.twin -> Box(modifier.background(Theme.stage)) {
            TwinView(duck, Modifier.fillMaxSize().padding(insets).padding(end = if (big && corner) 44.dp else 0.dp).then(if (big) Modifier.fading(Theme.stage, corner) else Modifier), interactive = big)
        }
        DriveDeck.Scene.map -> Box(modifier.background(Theme.stage)) { MapCanvas(duck, Modifier.fillMaxSize().padding(insets)) }
    }
}
private fun Modifier.fading(into: Color, corner: Boolean) = drawWithContent {
    drawContent()
    val floor = 70.dp.toPx()
    drawRect(Brush.verticalGradient(listOf(into.copy(alpha = 0f), into), size.height - floor, size.height), Offset(0f, size.height - floor), Size(size.width, floor))
    if (!corner) return@drawWithContent
    val side = 60.dp.toPx()
    drawRect(Brush.horizontalGradient(listOf(into.copy(alpha = 0f), into), size.width - side, size.width), Offset(size.width - side, 0f), Size(side, size.height))
}

/** The small picture in the corner. Tap it to make it big; hold it to choose another. */
@Composable
internal fun DriveCorner(deck: DriveDeck, duck: Duck, width: Dp) {
    val small = deck.small(duck) ?: return
    val shape = RoundedCornerShape(18.dp)
    var open by remember { mutableStateOf(false) }
    Box(Modifier.coversCamera(CameraCovers.SMALL + " drive").size(width, width * 0.75f).shadow(8.dp, shape).clip(shape).background(Theme.stage)) {
        DriveScene(small, duck, Modifier.fillMaxSize().clearAndSetSemantics {})
        // Over the picture, which would keep the finger for itself.
        Box(
            Modifier.fillMaxSize().border(1.5.dp, Color.White.copy(alpha = 0.55f), shape)
                .combinedClickable(onLongClick = { open = true }) { deck.swap(duck) }
                .clearAndSetSemantics {
                    contentDescription = "Small picture: ${small.title}"; role = Role.Button
                    onClick("Makes it big") { deck.swap(duck); true }
                    onLongClick("Choose another") { open = true; true }
                },
        )
        DriveMenu(open, { open = false }) { DriveSceneItems(deck, duck, corner = true) { open = false } }
    }
}

/** What fills the screen, what to do with the camera, and letting go of the controls. */
@Composable
internal fun DriveSceneButton(deck: DriveDeck, duck: Duck, modifier: Modifier = Modifier) {
    val flock = LocalFlock.current
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        RoundButton(deck.main(duck).symbol, "What to show") { open = true }
        DriveMenu(open, { open = false }) {
            val close = { open = false }
            MenuTitle("Show")
            DriveSceneItems(deck, duck, close = close)
            if (duck.hasCamera) {
                val feed = VideoFeed.shared(duck.id, flock)
                val context = LocalContext.current
                val clip = CameraKeeper.since != null
                HorizontalDivider(color = Theme.line)
                MenuTitle("Camera")
                DriveMenuItem("Save picture", "square.and.arrow.down") { CameraKeeper.picture(feed, context); close() }
                DriveMenuItem(if (clip) "End the clip" else "Record a clip", if (clip) "stop.circle" else "record.circle") { CameraKeeper.clip(feed, context); close() }
                CameraFloatOption()
            }
            if (duck.live.control.holding) {
                HorizontalDivider(color = Theme.line)
                DriveMenuItem("Release the controls", "hand.raised.slash") { deck.model.attempt { flock.halt(listOf(duck.id), release = true) }; close() }
            }
        }
    }
}
@Composable
private fun MenuTitle(text: String) = Text(text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelMedium, color = Theme.sub)

@Composable
private fun DriveSceneItems(deck: DriveDeck, duck: Duck, corner: Boolean = false, close: () -> Unit) {
    val main = deck.main(duck)
    val small = deck.small(duck)
    for (scene in deck.scenes(duck)) if (!corner || scene != main) {
        DriveMenuItem(scene.title, scene.symbol, chosen = scene == if (corner) small else main) {
            if (corner) deck.corner = scene else if (scene == small) deck.swap(duck) else deck.show(scene)
            close()
        }
    }
    if (corner || small == null) DriveMenuItem(if (small == null) "Show the small picture" else "Hide", if (small == null) "pip.enter" else "pip.exit") {
        deck.corner = if (small == null) DriveDeck.Scene.map else null
        close()
    }
}

/** Several ducks at once, each with its own picture. It takes the room that the controls leave, so none is covered. */
@Composable
internal fun DriveWall(ducks: List<Duck>, modifier: Modifier = Modifier) = BoxWithConstraints(modifier.fillMaxHeight()) {
    val grid = DriveGrid.fit(ducks.size, maxWidth.value.toDouble(), maxHeight.value.toDouble())
    Column(
        Modifier.fillMaxWidth().then(if (grid.scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier).heightIn(min = maxHeight),
        Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) { for (row in ducks.chunked(grid.columns)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (duck in row) Tile(duck, grid.width.dp, grid.height.dp) } }
}
@Composable
private fun Tile(duck: Duck, width: Dp, height: Dp) {
    val shape = RoundedCornerShape(18.dp)
    val show = { AppModel.shared.show(duck.id) }
    Box(Modifier.width(width).height(height).clip(shape).background(Theme.stage)) {
        Moving(duck.id) { DriveScene(if (it.hasCamera) DriveDeck.Scene.camera else DriveDeck.Scene.twin, it, Modifier.fillMaxSize().clearAndSetSemantics {}) }
        Floating(Modifier.align(Alignment.BottomStart).padding(6.dp), CircleShape) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                StatusDot(duck.online, warn = duck.mood.warn)
                Text(duck.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            Modifier.fillMaxSize().border(1.dp, Theme.line, shape).combinedClickable(onClick = show)
                .clearAndSetSemantics { contentDescription = duck.name; role = Role.Button; onClick("Shows this duck alone") { show(); true } },
        )
    }
}
