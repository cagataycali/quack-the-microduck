package technology.tiny.quack.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalContext
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.TabStack
import technology.tiny.quack.drive.ControlsNotice
import technology.tiny.quack.kit.Flock

/** The Duck tab: one duck large and alive, or all of them together. */
@Composable
fun HomeScreen() = TabStack(Screen.duck) {
    val context = LocalContext.current
    val flock = LocalFlock.current
    LaunchedEffect(Unit) {
        GlanceKeeper.shared.start(context)
        // `duck <id>` opens one and `duck all` everybody, `homeSide camera` starts with what it sees. For pictures.
        Args.string("duck")?.let { AppModel.shared.show(it.takeIf { id -> id != "all" }) }
        Args.string("homeSide")?.let { name -> HomePlace.side = HomeSide.entries.first { it.name == name } }
    }
    // Only who is shown is read here; how a duck is belongs to the parts that show it.
    val about = flock.about
    val focus = if (about.size == 1) about[0].id else about.firstOrNull { it.id == flock.open }?.id
    when {
        flock.connection == Flock.Connection.signedOut -> Page { HomeUnpaired(it) }
        focus != null -> key(focus) { HomeDuck(focus) }
        about.size > 1 -> HomeFlock()
        else -> Page { HomeWaiting(it) }
    }
}

/** One duck: its picture, how it is, and the things one does most. */
@Composable
private fun HomeDuck(id: String) = HomePage(id, { top, modifier -> HomeHero(id, top, modifier) }) { inset ->
    HomeHeadline(id, inset)
    ControlsNotice(inset)
    HomeActions(id, inset)
    HomeDemo(inset)
    HomeAgents(id, inset)
}
