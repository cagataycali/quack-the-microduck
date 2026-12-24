package technology.tiny.quack.wear

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.ThinkerInfo
import technology.tiny.quack.kit.WristDuck
import technology.tiny.quack.kit.WristModel.Route
import technology.tiny.quack.look.StatusDot
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

@Composable
fun WatchHome(go: (WatchScreen) -> Unit) {
    val model = LocalWatch.current
    WatchPage {
        val duck = model.duck
        if (duck != null) item("hero") { WatchHero(duck, all = if (model.ducks.size > 1) ({ go(WatchScreen.ducks) }) else null) }
        else item("title") { WatchTitle("Quack") }
        if (duck == null && model.route == Route.connecting) item("connecting") {
            Row(Modifier.padding(vertical = 18.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                WatchBusy(Modifier.size(20.dp))
                Text("Connecting…", style = WatchFont.label, color = Theme.ink)
            }
        } else if (model.obstacle != null) item("obstacle") { WatchObstacle() }
        item("first") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WatchTile("Drive", "gamecontroller.fill", { go(WatchScreen.drive) }, strong = model.canWalk)
                WatchTile("Actions", "sparkles", { go(WatchScreen.actions) })
            }
        }
        item("second") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WatchTile("Camera", "camera.fill", { go(WatchScreen.camera) })
                WatchTile("Talk", "text.bubble.fill", { go(WatchScreen.talk) })
            }
        }
        // A dashboard without agents has nothing to switch.
        val thinker = model.thinker
        if (thinker != null && model.agents?.locked == false) item("thinker") { WatchThinker(thinker) }
        if (model.ducks.size > 1) item("ducks") {
            WatchRow("All ducks", { go(WatchScreen.ducks) }, detail = "${model.ducks.size} on ${model.dashboardName}", symbol = "square.grid.2x2.fill")
        }
        // That a real duck may move, and the way to end it.
        if (duck != null && duck.bird.isReal && (duck.holding || duck.keep)) item("motion") { WatchMotion(duck) }
    }
}

/** The duck and how it is. A tap shows all of them. */
@Composable
private fun WatchHero(duck: WristDuck, all: (() -> Unit)?) {
    val bird = duck.bird
    Column(
        Modifier.clip(RoundedCornerShape(26.dp)).then(if (all != null) Modifier.clickable(onClick = all) else Modifier).padding(horizontal = 8.dp).clearAndSetSemantics {
            contentDescription = if (all == null) bird.spoken else "${bird.spoken}. All ducks"
            if (all != null) { role = Role.Button; onClick { all(); true } }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Small enough that the first tiles are in sight without scrolling.
        if (tight) Row(Modifier.widthIn(max = 124.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            WatchBattery(bird, 30.dp)
            Text(bird.name, Modifier.weight(1f, fill = false), Theme.ink, style = WatchFont.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            WatchBattery(bird, 40.dp)
            Text(bird.name, style = WatchFont.name, color = Theme.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusDot(bird.online, warn = bird.warn)
            Text(bird.now, Modifier.weight(1f, fill = false), Theme.sub, style = WatchFont.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val percent = bird.battery
            if (percent != null && bird.online) Text("$percent%", color = batteryColor(percent), style = WatchFont.label.monospacedDigit(), maxLines = 1)
        }
        if (!bird.isReal) Text("Simulated", style = WatchFont.small, color = Theme.sub, maxLines = 1)
    }
}

/** Lets the duck think for itself. Works without the phone. */
@Composable
private fun TransformingLazyColumnItemScope.WatchThinker(thinker: ThinkerInfo) {
    val model = LocalWatch.current
    val blocked = model.thinkerObstacle
    val bend = rememberTransformationSpec()
    SwitchButton(
        thinker.on, { on -> model.scope.launch { model.setThinker(on) } }, Modifier.fillMaxWidth().transformedHeight(this, bend), transformation = SurfaceTransformation(bend),
        enabled = blocked == null && "thinker" !in model.busy, shape = RoundedCornerShape(22.dp),
        colors = SwitchButtonDefaults.switchButtonColors(
            checkedContainerColor = Theme.base, uncheckedContainerColor = Theme.base, checkedTrackColor = Theme.green, checkedThumbColor = Theme.onGreen,
            checkedContentColor = Theme.ink, uncheckedContentColor = Theme.ink, disabledCheckedContainerColor = Theme.paper, disabledUncheckedContainerColor = Theme.paper,
        ),
        secondaryLabel = {
            Text(blocked ?: detail(thinker), style = WatchFont.small, color = if (thinker.error.isEmpty()) Theme.sub else Theme.amberText, maxLines = 4, overflow = TextOverflow.Ellipsis)
        },
    ) { Text("Thinker", style = WatchFont.title) }
}
private fun detail(t: ThinkerInfo): String {
    if (t.error.isNotEmpty()) return "Check setup on your phone"
    val pace = if (t.minutes == 0) "All the time" else if (t.minutes < 60) "Every ${t.minutes} min" else "Every ${t.minutes / 60} h"
    return if (!t.on) "Off. $pace when on, billed by your provider" else if (t.thinking) "Thinking" else if (t.listening) "Listening" else pace
}

/** Says that a real duck's motion is on, and switches it off. */
@Composable
private fun TransformingLazyColumnItemScope.WatchMotion(duck: WristDuck) {
    val model = LocalWatch.current
    var asking by remember { mutableStateOf(false) }
    WatchRow(
        "Motion on", { asking = true }, detail = if (duck.keep) "Until somebody switches it off" else "While your phone is connected", symbol = "power", busy = "release" in model.busy,
    )
    WatchQuestion(asking, "Switch motion off for ${duck.name}? It also stops.", "Switch motion off", { asking = false }) { model.scope.launch { model.release() } }
}

@Composable
fun WatchDucks(done: () -> Unit) {
    val model = LocalWatch.current
    WatchPage {
        item("title") { WatchTitle("Ducks") }
        items(model.ducks, key = { it.id }) { duck ->
            val chosen = duck.id == model.duck?.id
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(if (chosen) Theme.mint else Theme.base)
                    .selectable(chosen, role = Role.RadioButton) { model.scope.launch { model.choose(duck.id) }; done() }
                    .padding(horizontal = 10.dp, vertical = 7.dp).clearAndSetSemantics {
                        contentDescription = duck.bird.spoken; role = Role.Button; onClick { model.scope.launch { model.choose(duck.id) }; done(); true }
                    },
                Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
            ) {
                WatchBattery(duck.bird, 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(duck.name, style = WatchFont.title, color = Theme.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(duck.bird.now, style = WatchFont.small, color = if (duck.bird.warn) Theme.amberText else Theme.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (chosen) Icon(symbol("checkmark.circle.fill"), null, Modifier.size(20.dp), tint = Theme.green)
            }
        }
    }
}
