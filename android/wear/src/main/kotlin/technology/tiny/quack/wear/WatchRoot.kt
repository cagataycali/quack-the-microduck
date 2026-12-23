package technology.tiny.quack.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.AmbientModeManager
import androidx.wear.compose.foundation.AmbientTickEffect
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.rememberAmbientModeManager
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.WristAction
import technology.tiny.quack.kit.WristModel
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.Theme

enum class WatchScreen { home, drive, actions, camera, talk, ducks }

@Composable
fun WatchRoot(model: WristModel, start: WatchScreen? = null) = WatchTheme {
    val controller = rememberSwipeDismissableNavController()
    val ambient = rememberAmbientModeManager()
    CompositionLocalProvider(LocalWatch provides model, LocalAmbientModeManager provides ambient) {
        val dim = ambient.currentAmbientMode as? AmbientMode.Ambient
        LaunchedEffect(dim != null) {
            // The wrist went down: nobody looks, so nothing walks, and the link to the ducks may rest.
            if (dim != null) model.close() else model.open()
        }
        Box(Modifier.fillMaxSize()) {
            AppScaffold(timeText = { WatchClock() }) {
                if (model.route == WristModel.Route.unpaired) WatchUnpaired()
                else {
                    val go: (WatchScreen) -> Unit = { controller.navigate(it.name) { launchSingleTop = true } }
                    SwipeDismissableNavHost(controller, WatchScreen.home.name) {
                        composable(WatchScreen.home.name) { WatchHome(go) }
                        composable(WatchScreen.drive.name) { WatchDrive() }
                        composable(WatchScreen.actions.name) { WatchActions { controller.navigate("actions/${it.name}") { launchSingleTop = true } } }
                        composable("actions/{group}") { entry ->
                            WristAction.Group.entries.firstOrNull { it.name == entry.arguments?.getString("group") }?.let { WatchActionList(it) }
                        }
                        composable(WatchScreen.camera.name) { WatchCamera() }
                        composable(WatchScreen.talk.name) { WatchTalk() }
                        composable(WatchScreen.ducks.name) { WatchDucks { controller.popBackStack() } }
                    }
                    LaunchedEffect(Unit) { if (start != null && start != WatchScreen.home) go(start) }
                }
            }
            HomeNetwork()
            if (dim != null) WatchDim(ambient, dim)
        }
    }
}

/** Before the phone has sent its dashboard. */
@Composable
fun WatchUnpaired() = WatchStill {
    Column(
        Modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp, top = clockHeight, bottom = stopHeight()).semantics(mergeDescendants = true) {},
        Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        PixelDuck(Modifier.width(58.dp), animated = true)
        Text("Open Quack on your phone", style = WatchFont.title, color = Theme.ink, textAlign = TextAlign.Center, maxLines = 2)
        Text(
            "Pair it with your dashboard there. This watch follows by itself.", Modifier.weight(1f, fill = false), style = WatchFont.small, color = Theme.sub,
            textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** With the wrist down: how the duck is, in thin light on black, once a minute. */
@Composable
private fun WatchDim(ambient: AmbientModeManager, mode: AmbientMode.Ambient) {
    val model = LocalWatch.current
    val scope = rememberCoroutineScope()
    var minutes by remember { mutableIntStateOf(0) }
    ambient.AmbientTickEffect { minutes++; scope.launch { model.refresh() } }
    // Some displays keep a shadow of what stands still.
    val shift = if (mode.isBurnInProtectionRequired) listOf(0, 3, 0, -3)[minutes % 4] else 0
    val bird = model.duck?.bird
    Box(Modifier.fillMaxSize().background(Color.Black).offset(shift.dp, shift.dp)) {
        WatchClock()
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            PixelDuck(Modifier.width(64.dp), flat = Color.White.copy(alpha = 0.5f))
            Text(bird?.name ?: "Quack", style = WatchFont.title, color = Color.White.copy(alpha = 0.75f), maxLines = 1)
            if (bird != null) {
                val percent = bird.battery?.takeIf { bird.online }?.let { "$it%" }
                Text(listOfNotNull(bird.now, percent).joinToString(" · "), Modifier.fillMaxWidth().padding(horizontal = 24.dp), Color.White.copy(alpha = 0.6f), textAlign = TextAlign.Center, style = WatchFont.label, maxLines = 2)
            }
        }
    }
}
