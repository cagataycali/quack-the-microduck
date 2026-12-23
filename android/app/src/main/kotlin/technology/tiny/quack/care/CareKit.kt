package technology.tiny.quack.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.API
import technology.tiny.quack.kit.About
import technology.tiny.quack.kit.CareAdvice
import technology.tiny.quack.kit.CareDesk
import technology.tiny.quack.kit.CareHealth
import technology.tiny.quack.kit.CarePolicies
import technology.tiny.quack.kit.CareProgram
import technology.tiny.quack.kit.CareSystem
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareUnit
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Live
import technology.tiny.quack.kit.Mode
import technology.tiny.quack.kit.json
import technology.tiny.quack.kit.words
import technology.tiny.quack.talk.ago

/**
 * What every page of Care works with: the duck it is about, how it is reached, and the desk that does the work.
 * There is one per duck, shared by all its pages, so a page that is open sees when the link to the robot changes.
 */
@Stable
class Care(private val first: About, val desk: CareDesk) {
    val about: About get() = desk.flock.about.firstOrNull { it.id == first.id } ?: first
    val id: String get() = first.id
    val name: String get() = about.name
    val isReal: Boolean get() = about.mode == Mode.robot
    /** How it is now, 15 times a second. Read it only in the small views that show it, or inside `derivedStateOf`. */
    val duck: Duck get() = desk.flock.duck(id) ?: Duck(first, Live())
    /** The same without its streaming readings: enough for whether it is there and what it does. */
    val calm: Duck get() = desk.flock.calm.duck(id) ?: Duck(first, Live())

    /** How the dashboard reaches it. Null until it said so. */
    var links by mutableStateOf<API.Links?>(null); private set
    /** Why the dashboard did not say. */
    var trouble by mutableStateOf<String?>(null); private set
    /** Why nothing is known about how it is now. Null while the dashboard answers. */
    val apart: Apart? get() = desk.flock.connection.apart
    /** The management link answers. Some changes only go that way. */
    val isNear: Boolean get() = links?.radio == true
    val isBluetooth: Boolean get() = links?.link == "bluetooth"

    suspend fun ask(call: String, params: JSON = json()): JSON = desk.ask(id, call, params)
    fun last(call: String, params: JSON = json()): JSON? = desk.last(id, call, params)?.json
    fun keep(json: JSON, call: String, params: JSON = json()) = desk.keep(json, call, params, of = id)
    /** Asks for the new state after a change. When that fails, the change still worked, and the old state stays. */
    suspend fun look(call: String, params: JSON = json()) { try { ask(call, params) } catch (e: CancellationException) { throw e } catch (_: Exception) {} }
    fun refreshSkills() { desk.flock.scope.launch { look("robot.skills") } }
    /** Does something that goes on when the page closes, and shows how it ended on the page and as a message elsewhere. */
    fun run(doing: String, on: CareTopic, work: suspend () -> String) { desk.start(doing, id, on, work) }
    fun isBusy(topic: CareTopic): Boolean = desk.job(id, topic) != null

    /** Looks again how the robot is reached and how it is, also when the page that asked for it closes. */
    fun refresh() { desk.flock.scope.launch { look() } }
    /** Asks for what the first page judges. Each is only a reading; what does not answer is left out. */
    suspend fun look() {
        try { links = desk.flock.api.links(id); trouble = null } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words; return }
        for (i in 0 until 20) { if (calm.live.online || desk.flock.connection == Flock.Connection.open) break; delay(200) }
        if (!calm.live.online) return
        look("robot.health")
        if (isReal) coroutineScope { for (call in listOf("update.status", "os.status", "system.services", "robot.policies", "net.status")) launch { look(call) } }
    }
    /** What is known about it now, for advice. */
    val reading: CareAdvice.Reading
        get() = CareAdvice.Reading(
            links, last("robot.health")?.let(CareHealth::read), last("update.status")?.let(CareProgram::list) ?: emptyList(), last("os.status")?.let(CareSystem::read),
            last("system.services")?.let(CareUnit::list) ?: emptyList(), last("robot.policies")?.let(CarePolicies::read),
        )

    // The page on top. Its results are shown there, not as a message over it. Two pages overlap while one slides in.
    private val pages = mutableListOf<CareTopic>()
    internal fun opened(topic: CareTopic) { pages += topic; desk.open = topic }
    internal fun closed(topic: CareTopic) { pages -= topic; desk.open = pages.lastOrNull() }
}

/** This phone and the dashboard are apart: whether a duck is well or offline, nobody can say then. */
class Apart(val title: String, val text: String)
internal val Flock.Connection.apart: Apart?
    get() = when (this) {
        Flock.Connection.open -> null
        Flock.Connection.signedOut -> Apart("No longer paired", "The dashboard does not know this phone any more. Scan its code to pair again.")
        Flock.Connection.lost -> Apart("Out of reach", "The dashboard does not answer. Quack keeps trying.")
        else -> Apart("Connecting…", "")
    }

/** Lets a pull at the page ask everything on it again. */
@Stable
internal class Again {
    var round by mutableIntStateOf(0); private set
    var pulled by mutableStateOf(false); private set
    private var waiting = 0
    fun pull() { pulled = true; round += 1 }
    suspend fun during(ask: suspend () -> Unit) {
        waiting += 1
        var ended = false
        try { ask(); ended = true } finally { waiting -= 1; if (ended && waiting == 0) pulled = false }
    }
}
internal val LocalAgain = compositionLocalOf { Again() }

/** The look of every Care page: groups of rows on the duck's stage. Where a page shows readings, a pull asks the robot again. */
@Composable
fun CarePage(care: Care, topic: CareTopic, title: String = topic.title, pulls: Boolean = true, actions: @Composable RowScope.() -> Unit = {}, content: @Composable () -> Unit) {
    CareOpen(care, topic)
    val again = remember { Again() }
    val scroll = rememberScrollState()
    Pictured(scroll.maxValue) { scroll.scrollTo((scroll.maxValue * it).roundToInt()) }
    Page(title, actions = actions) { room ->
        Pulling(again.pulled, again::pull, room, pulls) {
            Box(Modifier.fillMaxSize().verticalScroll(scroll).padding(room).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp), Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(22.dp)) { CompositionLocalProvider(LocalAgain provides again, content = content) }
            }
        }
    }
}
/** Says that a page of this topic is open. */
@Composable
internal fun CareOpen(care: Care, topic: CareTopic) = DisposableEffect(care, topic) { care.opened(topic); onDispose { care.closed(topic) } }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Pulling(busy: Boolean, pull: () -> Unit, room: PaddingValues, able: Boolean = true, content: @Composable () -> Unit) {
    if (!able) return content()
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        busy, pull, Modifier.fillMaxSize(), state,
        indicator = { PullToRefreshDefaults.Indicator(state, busy, Modifier.align(Alignment.TopCenter).padding(top = room.calculateTopPadding())) },
    ) { content() }
}
/** `--es scrollTo 0…1` opens a page further down, for pictures of what lies below. */
@Composable
internal fun Pictured(most: Int, go: suspend (Float) -> Unit) {
    val at = Args.string("scrollTo")?.toFloatOrNull() ?: return
    LaunchedEffect(most) { if (most in 1 until Int.MAX_VALUE) go(at) }
}

/**
 * Shows one answer of the robot: the last one at once, then the new one, and what went wrong with a way to try again.
 * `every` asks again this often, in seconds, while the page is open.
 */
@Composable
fun Reading(care: Care, call: String, params: JSON = json(), every: Int? = null, content: @Composable (JSON) -> Unit) {
    val again = LocalAgain.current
    var trouble by remember(care, call, params) { mutableStateOf<String?>(null) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(care, call, params, every, round, again.round) {
        while (true) {
            again.during { trouble = try { care.ask(call, params); null } catch (e: CancellationException) { throw e } catch (e: Exception) { e.words } }
            delay((every ?: break) * 1000L)
        }
    }
    val answer = care.desk.last(care.id, call, params)
    trouble?.let {
        Section(footer = if (answer == null) "" else "Below is what it said ${ago(answer.date)}.") {
            warning(it)
            action("Try again") { round += 1 }
        }
    }
    if (answer != null) content(answer.json) else if (trouble == null) Section { waiting("Asking ${care.name}…") }
}

val CareTopic.title: String
    get() = when (this) {
        CareTopic.health -> "Health"; CareTopic.power -> "Power"; CareTopic.lifetime -> "Lifetime"; CareTopic.diagnostics -> "Diagnostics"
        CareTopic.policies -> "Policies"; CareTopic.gamepad -> "Gamepad"; CareTopic.photos -> "Photos"; CareTopic.tags -> "Tags"; CareTopic.recognition -> "Recognition"
        CareTopic.looks -> "Name and looks"; CareTopic.wifi -> "Wi-Fi"; CareTopic.account -> "Account and privacy"
        CareTopic.updates -> "Software updates"; CareTopic.system -> "Operating system"; CareTopic.services -> "Services and logs"; CareTopic.report -> "Support report"
    }
val CareTopic.sign: String
    get() = when (this) {
        CareTopic.health -> "heart.fill"; CareTopic.power -> "power"; CareTopic.lifetime -> "book.closed.fill"; CareTopic.diagnostics -> "waveform.path.ecg"
        CareTopic.policies -> "brain"; CareTopic.gamepad -> "gamecontroller.fill"; CareTopic.photos -> "photo.on.rectangle.angled"; CareTopic.tags -> "wave.3.right"
        CareTopic.recognition -> "eye.fill"; CareTopic.looks -> "paintpalette.fill"; CareTopic.wifi -> "wifi"; CareTopic.account -> "person.crop.circle"
        CareTopic.updates -> "arrow.down.circle.fill"; CareTopic.system -> "cpu.fill"; CareTopic.services -> "list.bullet.rectangle.fill"; CareTopic.report -> "doc.text.fill"
    }
/** What a person finds there, for the first page and for a simulated duck. */
val CareTopic.about: String
    get() = when (this) {
        CareTopic.health -> "Battery, temperatures and sensors"; CareTopic.power -> "Start, rest, restart and shut down"
        CareTopic.lifetime -> "Everything it has done so far"; CareTopic.diagnostics -> "Live sensor values and video sending"
        CareTopic.policies -> "The networks it walks and stands with"; CareTopic.gamepad -> "A gamepad that talks to the robot"
        CareTopic.photos -> "Pictures it took and keeps"; CareTopic.tags -> "Stickers that start something"; CareTopic.recognition -> "Seeing ducks and people"
        CareTopic.looks -> "The robot's own name, shell and stickers"; CareTopic.wifi -> "Its network, and others in reach"; CareTopic.account -> "Hugging Face and usage data"
        CareTopic.updates -> "Versions of the robot's programs"; CareTopic.system -> "The system under the programs"; CareTopic.services -> "Every program and its log"
        CareTopic.report -> "A file for people who help you"
    }
