package technology.tiny.quack.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.Section
import technology.tiny.quack.drive.DriveDeck
import technology.tiny.quack.drive.DriveSpeaker
import technology.tiny.quack.flock.AddDuckSheet
import technology.tiny.quack.flock.DuckEditor
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Reach
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.kit.titled
import technology.tiny.quack.kit.versionsDiffer
import technology.tiny.quack.look.DuckBadge

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() = Page("Settings", large = true) { room ->
    val model = AppModel.shared
    val flock = LocalFlock.current
    val path = LocalPath.current
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val dashboard = flock.api.dashboard
    LaunchedEffect(Unit) { if (model.settings == null) model.loadSettings() }
    DebugPage()

    PullToRefreshBox(loading, { loading = true; scope.launch { try { model.loadSettings() } finally { loading = false } } }) {
        Groups(room) {
            item {
                Section(footer = "The code is on your dashboard, under Settings → Phones.") {
                    item({ path.push("dashboard") { DashboardPage() } }) { DashboardRow(dashboard, flock.connection) }
                    scanCode()
                }
            }
            item {
                Section("Ducks") {
                    for (duck in flock.calm.ducks) row(duck.name, line(duck), onClick = { editing = duck.id }, leading = { DuckBadge(duck.about.color, 36.dp) })
                    action("Add a duck", "plus") { adding = true }
                }
            }
            agents(model, flock, path)
            item {
                val top = AppPreferences.pace.share * (model.settings?.reach ?: Reach.usual).speed
                Section("This app", footer = "The pace is what Drive starts with when the app opens: up to ${NumberFormat.getInstance().apply { minimumFractionDigits = 1; maximumFractionDigits = 2 }.format(top)} metres a second.") {
                    choice("Driving pace", AppPreferences.pace, DriveDeck.Pace.entries, { it.title }) { AppPreferences.pace = it }
                    switch("Haptics", AppPreferences.haptics) { AppPreferences.haptics = it }
                    switch("Sounds of simulated ducks", !DriveSpeaker.muted) { DriveSpeaker.muted = !it }
                    choice("Appearance", AppPreferences.appearance, AppPreferences.Appearance.entries, { it.title }) { AppPreferences.appearance = it }
                    choice("Opens with", AppPreferences.first, Screen.tabs, { it.name.titled }) { AppPreferences.first = it }
                }
            }
            item {
                Section(footer = "What works without opening the app: widgets, Quick Settings tiles, app shortcuts and other apps.") {
                    row("Shortcuts and widgets", sign = "square.2.layers.3d.fill", onClick = { path.push(Screen.shortcuts) })
                }
            }
            item {
                Section(footer = if (dashboard.isDemo) "You are looking at pretend ducks. Nothing leaves this phone." else "Try things with pretend ducks inside the app. Your dashboard stays paired.") {
                    switch("Demo flock", dashboard.isDemo) { model.demo(it) }
                }
            }
            item {
                Section("About", footer = "Quack is an independent project. Pollen Robotics, the maker of MicroDuck, does not make or endorse it.") {
                    row("Privacy", onClick = { path.push("privacy") { PrivacyPage() } })
                    link("Help and contact", Links.support)
                    row("Activity log", onClick = { path.push("activity") { ActivityPage() } })
                    row("Credits and licences", onClick = { path.push("licences") { LicencesPage() } })
                    link("Guide", Links.guide)
                    link("Source code", Links.source)
                    row("Version", value = Links.version)
                }
            }
        }
    }
    if (adding) AddDuckSheet { adding = false }
    editing?.let { DuckEditor(it) { editing = null } }
}

private fun line(duck: Duck): String = if (!duck.isReal) "Simulated" else listOfNotNull(
    if (duck.live.online) "Online" else "Offline", duck.about.version["daemon_version"].string, "only watching".takeIf { !duck.about.allowMotion },
    "versions differ, check Care before moving it".takeIf { duck.versionsDiffer },
).joinToString(" · ")

/** Shows the pretend flock without touching the paired dashboard, and comes back to it. */
fun AppModel.demo(on: Boolean) {
    voice.stop(); session.stop()
    val kept = Vault.defaults
    val paired = Vault.load()?.takeUnless { it.isDemo }
    if (on) { kept["duckBeforeDemo"] = kept["lastDuck"]; connect(Dashboard.demo, save = false) }
    else if (paired != null) { kept["lastDuck"] = kept["duckBeforeDemo"]; connect(paired, save = false) }
    else disconnect()
}

/** `--es page model` opens a page inside Settings for a picture. */
@Composable
private fun DebugPage() {
    val name = Args.string("page") ?: return
    val path = LocalPath.current
    LaunchedEffect(Unit) {
        if (path.pages.lastOrNull()?.screen != Screen.settings) return@LaunchedEffect
        val settings = snapshotFlow { AppModel.shared.settings }.first { it != null }
        path.push(name) {
            when (name) {
                "model" -> settings?.agent?.let { ModelPage(it) }
                "dashboard" -> DashboardPage()
                "personality" -> PersonalityPage()
                "activity" -> ActivityPage()
                "privacy" -> PrivacyPage()
                "invite" -> InvitePage()
                else -> LicencesPage()
            }
        }
    }
}
