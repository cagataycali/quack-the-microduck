package technology.tiny.quack.app

import androidx.compose.runtime.Composable
import technology.tiny.quack.agents.AgentsScreen
import technology.tiny.quack.call.CallScreen
import technology.tiny.quack.call.LiveScreen
import technology.tiny.quack.care.CareScreen
import technology.tiny.quack.map.TelemetryScreen
import technology.tiny.quack.moves.MovesScreen
import technology.tiny.quack.onboarding.OnboardingScreen
import technology.tiny.quack.runs.RunsScreen
import technology.tiny.quack.settings.FriendsScreen
import technology.tiny.quack.settings.SettingsScreen
import technology.tiny.quack.shortcuts.ShortcutsScreen

/** Every place the app can open, also from a link, a widget, a shortcut or a test. */
enum class Screen {
    duck, drive, map, talk, flock,
    call, live, agents, care, moves, runs, friends, settings, telemetry, pair, shortcuts;

    /** The tab a screen lives in. */
    val tab: Screen
        get() = when (this) {
            duck, telemetry, pair -> duck
            drive -> drive
            map -> map
            talk, call, live, agents -> talk
            flock, care, moves, runs, friends, settings, shortcuts -> flock
        }

    companion object {
        val tabs = listOf(duck, drive, map, talk, flock)
        fun named(name: String?): Screen? = entries.firstOrNull { it.name == name }
    }
}

/** A screen that is pushed inside a tab. */
@Composable
fun Screen.View() {
    when (this) {
        Screen.duck, Screen.drive, Screen.map, Screen.talk, Screen.flock -> {}
        Screen.pair -> OnboardingScreen(inside = true)
        Screen.call -> CallScreen()
        Screen.live -> LiveScreen()
        Screen.agents -> AgentsScreen()
        Screen.care -> CareScreen()
        Screen.moves -> MovesScreen()
        Screen.runs -> RunsScreen()
        Screen.friends -> FriendsScreen()
        Screen.settings -> SettingsScreen()
        Screen.telemetry -> TelemetryScreen()
        Screen.shortcuts -> ShortcutsScreen()
    }
}
