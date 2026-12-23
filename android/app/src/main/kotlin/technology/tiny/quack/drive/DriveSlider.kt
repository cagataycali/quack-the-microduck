package technology.tiny.quack.drive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** A slider that snaps to its middle and shows its value in words. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveSlider(
    title: String, value: Double, range: ClosedFloatingPointRange<Double>, neutral: Double, low: String, high: String, text: (Double) -> String, enabled: Boolean, change: (Double) -> Unit,
) {
    val colors = SliderDefaults.colors(thumbColor = Theme.green, activeTrackColor = Theme.green, inactiveTrackColor = Theme.ink.copy(alpha = 0.16f))
    val centered = abs(neutral - (range.start + range.endInclusive) / 2) < 0.001
    val state = remember(range) { SliderState(value = value.coerceIn(range).toFloat(), trackRange = range.start.toFloat()..range.endInclusive.toFloat()) }
    value.coerceIn(range).toFloat().let { if (state.value != it) state.value = it }
    Column(Modifier.graphicsLayer { alpha = if (enabled) 1f else 0.45f }) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(text(value), style = MaterialTheme.typography.bodyMedium.monospacedDigit(), color = Theme.faint)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(symbol(low), null, Modifier.size(18.dp), tint = Theme.faint)
            Slider(
                state,
                { v: Float ->
                    // Close to the middle is the middle: the way back to straight must be easy.
                    val near = (range.endInclusive - range.start) * 0.025
                    change(if (abs(v - neutral) < near) neutral else v.toDouble())
                },
                Modifier.weight(1f).height(44.dp).semantics { contentDescription = title; stateDescription = text(value) }, enabled, colors = colors,
                track = { if (centered) SliderDefaults.CenteredTrack(it, Modifier.height(10.dp), enabled = enabled, colors = colors) else SliderDefaults.Track(it, Modifier.height(10.dp), enabled = enabled, colors = colors, drawStopIndicator = null) },
            )
            Icon(symbol(high), null, Modifier.size(18.dp), tint = Theme.faint)
        }
    }
}
