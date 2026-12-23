package technology.tiny.quack.wear

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.timeTextCurvedText
import androidx.wear.compose.material3.timeTextSeparator
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureAction
import androidx.wear.compose.material3.onehandedgesture.oneHandedGesture
import androidx.wear.compose.material3.onehandedgesture.rememberOneHandedGestureConfiguration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.WristModel
import technology.tiny.quack.look.Theme

/**
 * A screen that scrolls: its content, what was just answered, and Stop, which never scrolls away. Without a short title at
 * its top it begins lower, where the round has room for whole lines.
 */
@Composable
fun WatchPage(state: TransformingLazyColumnState = rememberTransformingLazyColumnState(), titled: Boolean = true, content: TransformingLazyColumnScope.() -> Unit) {
    val side = (LocalConfiguration.current.screenWidthDp * 0.055f).dp
    var moved by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        // The list holds on to the row in its middle, so one that arrives late would push the title out of sight. Until
        // somebody scrolls, a screen begins at its top.
        launch { snapshotFlow { state.isScrollInProgress }.first { it }; moved = true }
        snapshotFlow { state.layoutInfo.run { totalItemsCount to visibleItems.map { it.key } } }.takeWhile { !moved }.collect { state.requestScrollToItem(0) }
    }
    ScreenScaffold(state, contentPadding = PaddingValues(start = side, end = side, top = if (titled) clockHeight + 4.dp else 40.dp, bottom = stopHeight() + 10.dp)) { room ->
        WatchFrame(scrolls = true) {
            TransformingLazyColumn(
                Modifier.fillMaxSize(), state, room, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally, content = content,
            )
        }
    }
}
/** The clock above every screen. It grows less than other text: it cannot scroll away, and the rest of the round is needed. */
@Composable
fun WatchClock(title: String? = null) {
    val now = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides if (now.fontScale > CLOCK) Density(now.density, CLOCK) else now) {
        if (title == null) TimeText() else TimeText { time -> timeTextCurvedText(title); timeTextSeparator(); timeTextCurvedText(time) }
    }
}
private const val CLOCK = 1.3f

/** Little room for text: a small watch or big letters. */
val tight: Boolean @Composable get() = stopHeight() < 50.dp || LocalDensity.current.fontScale > 1.15f

/** A screen that stands still. Its content gets the whole round and leaves room for the clock and Stop itself. */
@Composable
fun WatchStill(title: String? = null, content: @Composable BoxScope.() -> Unit) = ScreenScaffold(
    // The title stands beside the clock, because nothing scrolls it away.
    timeText = if (title == null) null else ({ WatchClock(title) }),
) { WatchFrame(scrolls = false, content) }

/** What the clock takes at the top of a screen that stands still. */
val clockHeight: Dp @Composable get() = (20 * LocalDensity.current.fontScale.coerceAtMost(CLOCK)).coerceAtLeast(22f).dp

@Composable
private fun WatchFrame(scrolls: Boolean, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        content()
        if (scrolls) {
            val fade = remember { Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.9f), 1f to Color.Black) }
            Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(stopHeight() + 14.dp).background(fade))
        }
        // Over the content and not beside it: the pad must not change under a finger.
        WatchToast(Modifier.align(Alignment.BottomCenter).padding(bottom = stopHeight() + 4.dp))
        WatchStop(Modifier.align(Alignment.BottomCenter))
    }
}

/** On every screen the same place and size, so that a thumb finds it without a look. */
@Composable
fun stopHeight() = if (LocalConfiguration.current.screenHeightDp < 210) 46.dp else 56.dp

/** Stop, along the bottom edge of every screen. Two fingers tapped together press it too, on watches that notice that. */
@Composable
fun WatchStop(modifier: Modifier = Modifier) {
    val model = LocalWatch.current
    val haptics = LocalHapticFeedback.current
    fun press() {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        model.scope.launch { model.stop() }
    }
    EdgeButton(
        onClick = ::press,
        modifier = modifier.oneHandedGesture(rememberOneHandedGestureConfiguration(OneHandedGestureAction.Primary, "stop"), onGestureLabel = "Stop all ducks", onGesture = { press() })
            .semantics(mergeDescendants = true) { contentDescription = "Stop all ducks" },
        buttonSize = if (stopHeight() < 50.dp) EdgeButtonSize.ExtraSmall else EdgeButtonSize.Small,
        colors = ButtonDefaults.buttonColors(containerColor = Theme.stop, contentColor = Color.White),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            if ("stop" in model.busy) CircularProgressIndicator(Modifier.size(14.dp), colors = ProgressIndicatorDefaults.colors(indicatorColor = Color.White, trackColor = Color.White.copy(alpha = 0.3f)), strokeWidth = 2.dp)
            else Spacer(Modifier.size(12.dp).background(Color.White, RoundedCornerShape(3.dp)))
            WatchFit("STOP", WatchFont.stop, Modifier.clearAndSetSemantics {}, Color.White)
        }
    }
}

@Composable
private fun WatchToast(modifier: Modifier) {
    val model = LocalWatch.current
    val haptics = LocalHapticFeedback.current
    val now = model.notice
    // Keeps its words while it leaves.
    var last by remember { mutableStateOf(WristModel.Notice("")) }
    if (now != null) last = now
    LaunchedEffect(now) { if (now != null) haptics.performHapticFeedback(if (now.bad) HapticFeedbackType.Reject else HapticFeedbackType.Confirm) }
    AnimatedVisibility(now != null, modifier, fadeIn() + slideInVertically { it / 2 }, fadeOut() + slideOutVertically { it / 2 }) {
        Text(
            last.text,
            Modifier.padding(horizontal = 24.dp).background(Theme.paper, RoundedCornerShape(16.dp)).border(1.dp, Theme.line, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp).semantics { liveRegion = if (last.bad) LiveRegionMode.Assertive else LiveRegionMode.Polite },
            color = if (last.bad) Theme.amberText else Theme.ink, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, style = WatchFont.label,
        )
    }
}
