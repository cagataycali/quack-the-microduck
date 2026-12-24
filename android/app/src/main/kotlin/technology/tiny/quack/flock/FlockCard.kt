package technology.tiny.quack.flock

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Chip
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.RoundButton
import technology.tiny.quack.camera.CameraView
import technology.tiny.quack.kit.AgentsInfo
import technology.tiny.quack.look.BatteryLabel
import technology.tiny.quack.look.DuckBadge
import technology.tiny.quack.look.StatusDot
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic
import technology.tiny.quack.twin.StageMeter
import technology.tiny.quack.twin.TwinView

/** What a card or the group row asks the screen to do. */
sealed interface FlockRequest {
    data class Open(val id: String) : FlockRequest
    data class Drive(val id: String) : FlockRequest
    data class Stop(val ids: List<String>) : FlockRequest
    data class Enable(val ids: List<String>) : FlockRequest
    data class Release(val ids: List<String>) : FlockRequest
    data class Edit(val id: String) : FlockRequest
    data class Care(val id: String) : FlockRequest
    data class Telemetry(val id: String) : FlockRequest
}

/**
 * One duck in the control room: how it is, whether it may move, what its agents do, and Stop.
 *
 * @param watch shows its live picture, or closes it
 */
@Composable
fun FlockCard(id: String, several: Boolean, agents: AgentsInfo?, watching: Boolean, watch: (Boolean) -> Unit, ask: (FlockRequest) -> Unit) {
    val flock = LocalFlock.current
    val duck by remember(flock, id) { derivedStateOf { flock.facts(id) } }
    val facts = duck ?: return
    val thinker = agents?.thinkers?.get(id)?.takeIf { it.on || it.listening || it.live.isNotEmpty() }
    val call = agents?.voice?.devices?.any { it.slug == id && it.active } == true
    val chosen = several && facts.meant
    var menu by remember { mutableStateOf(false) }
    StageMeter.count("card")
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(Theme.radius), Theme.paper, Theme.ink, border = if (chosen) BorderStroke(1.5.dp, Theme.green.copy(alpha = 0.75f)) else BorderStroke(1.dp, Theme.line)) {
        Column {
            AnimatedVisibility(watching, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { CardPicture(id, facts.name) { watch(false) } }
            Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
                CardHeader(facts, several, { ask(FlockRequest.Open(id)) }) { menu = true }
                if (facts.controls != null || thinker != null || call || facts.versionsDiffer) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (facts.controls != null) FactChip(facts.controls, if (facts.controlsTone == Tone.warn) "person.fill" else "power", facts.controlsTone)
                    if (thinker != null) {
                        if (thinker.error.isNotEmpty()) FactChip("Thinker needs a look", "brain", Tone.warn)
                        else FactChip(if (thinker.thinking) "Thinking" else "Thinker on", "brain", Tone.good)
                    }
                    if (call) FactChip("In a call", "phone.fill", Tone.good)
                    if (facts.versionsDiffer) FactChip("Versions differ", "exclamationmark.triangle.fill", Tone.warn)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Act("Stop", "stop.fill", "Stop ${facts.name}", Theme.stop) { ask(FlockRequest.Stop(listOf(id))) }
                    val takes = facts.controlsTone == Tone.warn
                    if (facts.canTake) Act(if (takes) "Take over" else "Switch motion on", "power", if (takes) "Take over the controls of ${facts.name}" else "Switch motion on for ${facts.name}") { ask(FlockRequest.Enable(listOf(id))) }
                    else if (facts.online) Act("Drive", "gamecontroller.fill", "Drive ${facts.name}") { ask(FlockRequest.Drive(id)) }
                    if (!watching && facts.online) Act("Look", "video.fill", "Show what ${facts.name} sees") { watch(true) }
                    Box {
                        Act("", "ellipsis", "More for ${facts.name}") { menu = true }
                        CardMenu(facts, menu, { menu = false }, ask)
                    }
                }
            }
        }
    }
    Haptic(HapticFeedbackType.SegmentTick, facts.meant)
}

@Composable
private fun CardHeader(facts: DuckFacts, several: Boolean, open: () -> Unit, more: () -> Unit) {
    val big = bigText
    Row(verticalAlignment = if (big) Alignment.Top else Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).combinedClickable(onClickLabel = "Opens ${facts.name} in the Duck tab", onLongClickLabel = "More for ${facts.name}", role = Role.Button, onLongClick = more, onClick = open)
                .semantics { contentDescription = "${facts.name}, ${if (facts.isReal) "real" else "simulated"} duck, ${facts.status}" },
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Box {
                DuckBadge(facts.color, 48.dp)
                Box(Modifier.align(Alignment.BottomEnd).background(Theme.paper, CircleShape).padding(3.dp)) { StatusDot(facts.online, warn = facts.warn) }
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(facts.name, style = MaterialTheme.typography.titleLarge)
                    Chip(if (facts.isReal) "Real" else "Simulated", color = if (facts.isReal) Theme.cream else Theme.base, ink = if (facts.isReal) Theme.amberText else Theme.sub)
                }
                Text(facts.status, style = MaterialTheme.typography.bodyMedium, color = if (facts.warn) Theme.amberText else Theme.sub, maxLines = if (big) 4 else 2, overflow = TextOverflow.Ellipsis)
                if (big) BatteryLabel(facts.battery, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (!big) BatteryLabel(facts.battery, Modifier.padding(start = 8.dp, end = if (several) 0.dp else 8.dp), MaterialTheme.typography.labelMedium)
        if (several) IconToggleButton(facts.meant, { AppModel.shared.toggle(facts.id) }, Modifier.semantics { contentDescription = "Commands go to ${facts.name}" }) {
            Icon(symbol(if (facts.meant) "checkmark.circle.fill" else "circle"), null, Modifier.size(26.dp), tint = if (facts.meant) Theme.green else Theme.sub.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun CardMenu(facts: DuckFacts, open: Boolean, close: () -> Unit, ask: (FlockRequest) -> Unit) = DropdownMenu(open, close, shape = RoundedCornerShape(Theme.radius), containerColor = Theme.paper) {
    @Composable
    fun line(title: String, sign: String, request: FlockRequest) = DropdownMenuItem({ Text(title, style = MaterialTheme.typography.bodyLarge) }, { close(); ask(request) }, leadingIcon = { Icon(symbol(sign), null, tint = Theme.sub) })
    line("Open ${facts.name}", "bird", FlockRequest.Open(facts.id))
    line("Care", "heart", FlockRequest.Care(facts.id))
    line("Telemetry", "waveform.path.ecg", FlockRequest.Telemetry(facts.id))
    HorizontalDivider(color = Theme.line)
    // For everybody and for agents, so it is no button that a thumb may hit.
    if (facts.canRelease) line("Switch motion off", "power", FlockRequest.Release(listOf(facts.id)))
    line("Duck settings", "slider.horizontal.3", FlockRequest.Edit(facts.id))
}

/** The live picture of the one watched duck: its camera, or its 3D twin when it has no picture. */
@Composable
private fun CardPicture(id: String, name: String, close: () -> Unit) = Box(Modifier.fillMaxWidth().aspectRatio(16f / 10).clipToBounds()) {
    val flock = LocalFlock.current
    val how by remember(flock, id) { derivedStateOf { flock.calm.duck(id)?.let { Triple(it.live.online, it.live.camera, it.isReal) } } }
    val (online, camera, real) = how ?: return@Box
    // It only shows. A finger scrolls the page, and what it opens is on the card below.
    if (camera) Seeing(id) { CameraView(it, Modifier.fillMaxSize(), boxes = false) } else Moving(id) { TwinView(it, Modifier.fillMaxSize(), interactive = false) }
    Floating(Modifier.align(Alignment.TopStart).padding(10.dp), CircleShape) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Icon(symbol(if (camera) "video.fill" else "cube.fill"), null, Modifier.size(16.dp))
            Text(if (!online) "Offline" else if (!camera) "Twin" else if (real) "Live" else "Simulation", style = MaterialTheme.typography.labelMedium)
        }
    }
    RoundButton("xmark", "Close the picture of $name", Modifier.align(Alignment.TopEnd).padding(6.dp), size = 44.dp, onClick = close)
}
