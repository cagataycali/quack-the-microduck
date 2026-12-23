package technology.tiny.quack.call

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.low
import technology.tiny.quack.app.wide
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.twin.TwinView

// What the voice call and the live session have in common.

/** The duck with this id in a round window. Only this part follows its live state, which changes many times a second. */
@Composable
internal fun TwinPorthole(id: String?, size: Dp, modifier: Modifier = Modifier) {
    val duck = id?.let(LocalFlock.current::duck)
    Box(modifier.size(size).clip(CircleShape).background(Theme.paper).clearAndSetSemantics {}, Alignment.Center) {
        if (duck != null) TwinView(duck, Modifier.fillMaxSize(), interactive = false) else PixelDuck(Modifier.padding(size * 0.22f))
    }
}

/** Held sideways there is no height for one thing below the other, but width for two beside each other. */
internal val sideways: Boolean @Composable get() = windowSize().let { it.low && it.wide }

/**
 * What stands before a call or a session: the duck, then `words`, which scroll. Sideways the duck stands beside them with
 * `action`, the one button. Upright that button belongs into the page's `bottom`, see [BottomAction].
 */
@Composable
internal fun StartPage(id: String?, size: Dp, room: PaddingValues, action: (@Composable ColumnScope.() -> Unit)?, words: @Composable ColumnScope.() -> Unit) {
    if (!sideways) return Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp), Arrangement.spacedBy(24.dp), Alignment.CenterHorizontally) {
            // Half a screen, shared with another app, has no height for a big duck.
            TwinPorthole(id, if (windowSize().low) min(size, 88.dp) else size)
            words()
        }
    }
    val side = LocalLayoutDirection.current
    Row(Modifier.fillMaxSize().padding(start = room.calculateStartPadding(side) + 20.dp, end = room.calculateEndPadding(side) + 20.dp), Arrangement.spacedBy(28.dp)) {
        val high = Modifier.padding(top = room.calculateTopPadding(), bottom = room.calculateBottomPadding())
        Column(Modifier.weight(0.4f).fillMaxHeight().then(high), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            // It takes what the button and its words leave, and goes when that is too little to know it by.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                val fits = min(size, min(maxWidth, maxHeight))
                if (fits >= 56.dp) TwinPorthole(id, fits)
            }
            action?.invoke(this)
        }
        Column(Modifier.weight(0.6f).verticalScroll(rememberScrollState()).then(high), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally, words)
    }
}

/** What a start screen says first. */
@Composable
internal fun StartWords(title: String, text: String) {
    val beside = sideways
    val align = if (beside) TextAlign.Start else TextAlign.Center
    val type = MaterialTheme.typography
    Column(if (beside) Modifier.fillMaxWidth() else Modifier, Arrangement.spacedBy(if (beside) 4.dp else 8.dp), if (beside) Alignment.Start else Alignment.CenterHorizontally) {
        Text(title, Modifier.semantics { heading() }, style = if (beside) type.headlineMedium else type.headlineLarge, textAlign = align)
        Text(text, style = if (beside) type.bodyMedium else type.bodyLarge, color = Theme.sub, textAlign = align)
    }
}

/** Why the last one ended. `denied` adds the way to the switch that helps. */
@Composable
internal fun Ending(reason: String, sign: String, denied: Boolean) {
    val context = LocalContext.current
    Surface(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, RoundedCornerShape(Theme.radius), Theme.cream, Theme.amberText) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(symbol(sign), null, Modifier.size(20.dp))
                Text(reason, style = MaterialTheme.typography.titleSmall)
            }
            if (denied) FilledTonalButton({ PhoneReason.openSettings(context) }) { Text("Open Settings") }
        }
    }
}

/** The one button at the bottom of a start screen. What scrolls below it fades out instead of showing through. */
@Composable
internal fun BottomAction(content: @Composable ColumnScope.() -> Unit) {
    val stage = Theme.stage
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to stage.copy(alpha = 0f), 0.2f to stage)), Alignment.Center) {
        Column(Modifier.widthIn(max = 400.dp).fillMaxWidth().padding(horizontal = 20.dp).padding(top = 24.dp, bottom = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally, content)
    }
}

/** A round button with its word below. */
@Composable
internal fun CallButton(title: String, sign: String, label: String = title, on: Boolean = false, strong: Boolean = false, isSwitch: Boolean = false, action: () -> Unit) {
    // Red belongs to Stop, which halts ducks. Hanging up is ink, so nobody mistakes one for the other.
    val fill by animateColorAsState(if (strong) Theme.ink else if (on) Theme.green else Theme.paper, label = "fill")
    val ink = if (strong) Theme.paper else if (on) Theme.onGreen else Theme.ink
    Column(
        Modifier.widthIn(min = 72.dp, max = 116.dp).clearAndSetSemantics {
            contentDescription = label; role = if (isSwitch) Role.Switch else Role.Button
            if (isSwitch) selected = on
            onClick { action(); true }
        },
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        Surface(action, Modifier.size(64.dp), shape = CircleShape, color = fill, contentColor = ink, shadowElevation = 1.dp) {
            Box(contentAlignment = Alignment.Center) { Icon(symbol(sign), null, Modifier.size(28.dp)) }
        }
        Text(title, style = MaterialTheme.typography.labelMedium, color = Theme.sub, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** "phone" or "tablet", for sentences about this one. */
internal val device: String @Composable get() = if (LocalConfiguration.current.smallestScreenWidthDp >= 600) "tablet" else "phone"

/** Runs again and again while the screen is seen, because the dashboard can change what a start needs at any time. */
@Composable
internal fun Again(key: Any?, seconds: Int = 4, job: suspend () -> Unit) {
    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(key) { life.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { job(); delay(seconds * 1000L) } } }
}
