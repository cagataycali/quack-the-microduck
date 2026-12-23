package technology.tiny.quack.camera

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.DarkInside
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.look.hex
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.settings.Haptic

/** A simulated duck has no camera of its own. */
val Duck.hasCamera: Boolean get() = isReal || live.camera
internal val cameraRoom = hex(0x101312)

/**
 * What the duck sees, live. Says so when the picture is missing or old. Any number of views share one connection.
 *
 * @param boxes frames around what the duck recognised
 * @param aims tap a point to look there
 * @param fresh hears whether a picture younger than a second is shown. Driving by camera depends on it.
 * @param insets room to keep free of the picture, for controls that float over it
 * @param words the room for what is said when there is no picture, where the controls leave less than for the picture
 * @param floats offers Picture in Picture with a button on the picture. Only for the one big picture of a screen.
 */
@Composable
fun CameraView(duck: Duck, modifier: Modifier = Modifier, boxes: Boolean = true, aims: Boolean = false, fresh: (Boolean) -> Unit = {}, insets: PaddingValues = PaddingValues(), words: PaddingValues = insets, floats: Boolean = false) {
    val feed = VideoFeed.shared(duck.id, LocalFlock.current)
    val exists = duck.hasCamera
    val hear by rememberUpdatedState(fresh)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Another feed is another view: nothing of the duck before may stay for a moment.
    key(feed) {
        if (exists) LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { feed.hold() } }
        LaunchedEffect(exists) { snapshotFlow { exists && feed.state == VideoFeed.State.fresh }.collect { hear(it) } }
        DisposableEffect(Unit) { onDispose { hear(false) } }
        DarkInside {
            BoxWithConstraints(modifier.background(cameraRoom).clipToBounds()) {
                val size = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                if (!exists) CameraMessage(CameraMessage.none, duck, feed, words, maxWidth, maxHeight)
                else CameraFrames(feed, duck, boxes, aims, floats, insets, size)
                if (exists) {
                    val message by remember(feed) { derivedStateOf { CameraMessage.of(feed) } }
                    message?.let { CameraMessage(it, duck, feed, words, maxWidth, maxHeight) }
                }
            }
        }
    }
}

@Composable
private fun CameraFrames(feed: VideoFeed, duck: Duck, boxes: Boolean, aims: Boolean, floats: Boolean, insets: PaddingValues, size: Size) {
    // The camera keeps its shape, so the frames of the picture themselves are read only while drawing.
    val aspect by remember(feed) { derivedStateOf { feed.frame?.aspect } }
    val shape = aspect ?: return
    val flock = LocalFlock.current
    val model = AppModel.shared
    val density = LocalDensity.current
    val side = LocalLayoutDirection.current
    val room = with(density) { CameraRoom(insets.calculateStartPadding(side).toPx(), insets.calculateTopPadding().toPx(), insets.calculateEndPadding(side).toPx(), insets.calculateBottomPadding().toPx()) }
    val place = CameraPlace.rect(shape.toFloat(), size, room)
    val isOld by remember(feed) { derivedStateOf { feed.state != VideoFeed.State.fresh } }
    val old = animateFloatAsState(if (isOld) 1f else 0f, tween(250), label = "old")
    var ring by remember { mutableStateOf<Ring?>(null) }
    var aimed by remember { mutableStateOf(0.0) }
    val now by rememberUpdatedState(duck)

    fun aim(x: Float, y: Float): Boolean {
        val duck = now
        if (!duck.free) { model.say(flock.whyNot ?: "End the game first.", bad = true); return false }
        // The dashboard takes one look in 0.15 s.
        if (Clock.now() - aimed <= 0.17) return false
        aimed = Clock.now()
        model.attempt(quiet = true) { flock.send("aim", mapOf("x" to x.toDouble(), "y" to y.toDouble(), "aspect" to shape), listOf(duck.id), Duck::free) }
        return true
    }
    CameraPicture(Modifier.fillMaxSize(), soft = true) { feed.frame?.glow }
    Box(
        // Free of the room around it: a picture that fills is larger than its place, and would be squeezed into it.
        Modifier.at(place).wrapContentSize(Alignment.TopStart, unbounded = true).size(with(density) { place.width.toDp() }, with(density) { place.height.toDp() })
            .then(if (floats) Modifier.floats(duck, feed) else Modifier)
            .then(
                if (!aims) Modifier else Modifier.pointerInput(feed) {
                    detectTapGestures { at ->
                        val x = at.x / this.size.width * 2 - 1
                        val y = at.y / this.size.height * 2 - 1
                        if (abs(x) <= 1 && abs(y) <= 1 && aim(x, y)) ring = Ring(at)
                    }
                },
            )
            .clearAndSetSemantics {
                testTag = "Camera"
                role = Role.Image
                contentDescription = "Live view from ${duck.name}. " + if (duck.live.sees.isEmpty()) "Nothing recognised." else "It sees ${duck.live.sees.joinToString(", ") { it.label }}."
                if (aims) customActions = looks.map { (name, x, y) -> CustomAccessibilityAction(name) { aim(x, y) } }
            },
    ) {
        CameraPicture(Modifier.fillMaxSize(), old = { old.value }) { feed.frame?.image }
        if (boxes && !isOld) CameraSights({ now }, Modifier.fillMaxSize())
        ring?.let { key(it) { AimRing(it.at) } }
    }
    if (floats) with(density) {
        CameraFloatButton(Modifier.offset { IntOffset((maxOf(place.left, room.left) + 10.dp.toPx()).roundToInt(), (maxOf(place.top, room.top) + 10.dp.toPx()).roundToInt()) })
    }
}
private fun Modifier.at(place: Rect) = offset { IntOffset(place.left.roundToInt(), place.top.roundToInt()) }
private val looks = listOf(Triple("Look left", -0.6f, 0f), Triple("Look right", 0.6f, 0f), Triple("Look up", 0f, -0.6f), Triple("Look down", 0f, 0.6f))

/** Where the person tapped. */
private class Ring(val at: Offset)
@Composable
private fun AimRing(at: Offset) {
    val still = reduceMotion()
    val gone = remember { Animatable(0f) }
    LaunchedEffect(Unit) { gone.animateTo(1f, tween(700, easing = LinearOutSlowInEasing)) }
    Haptic(HapticFeedbackType.SegmentTick, gone.value > 0)
    Box(
        Modifier.offset { IntOffset((at.x - 23.dp.toPx()).roundToInt(), (at.y - 23.dp.toPx()).roundToInt()) }.size(46.dp)
            .graphicsLayer { val scale = if (still) 1f else 1.7f - 0.7f * gone.value; scaleX = scale; scaleY = scale; alpha = 1 - gone.value }
            .border(4.dp, Color.Black.copy(alpha = 0.25f), CircleShape).border(2.dp, Color.White, CircleShape),
        Alignment.Center,
    ) { Box(Modifier.size(5.dp).background(Color.White, CircleShape)) }
}
