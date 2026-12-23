package technology.tiny.quack.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.kit.CareAdvice
import technology.tiny.quack.kit.CareHealth
import technology.tiny.quack.kit.CareNet
import technology.tiny.quack.kit.CareProgram
import technology.tiny.quack.kit.CareSystem
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareUnit
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.JSON

/** The first page: is it well, the one thing to do now, and the way to everything else. */
@Composable
fun CareHome(care: Care, room: PaddingValues) {
    val path = LocalPath.current
    fun open(topic: CareTopic) = path.push("care ${topic.name}") { CareTopicPage(care, topic) }

    LaunchedEffect(care) {
        // A long job may end while another tab is open.
        val desk = care.desk
        desk.onEnd = { job, note -> if (desk.open != job.topic) AppModel.shared.say(note.text, note.bad) }
        care.look()
    }
    var shown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!shown) { shown = true; CareTopic.entries.firstOrNull { it.name == Args.string("care") }?.let(::open) } }

    val reading by remember(care) { derivedStateOf { care.reading } }
    val advice by remember(care) { derivedStateOf { if (care.apart == null) CareAdvice.list(care.duck, reading) else emptyList() } }
    val sure = rememberSure()
    val scope = rememberCoroutineScope()
    var pulled by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    Pictured(scroll.maxValue) { scroll.scrollTo((scroll.maxValue * it).roundToInt()) }

    Pulling(pulled, { pulled = true; scope.launch { try { care.look() } finally { pulled = false } } }, room) {
        Box(Modifier.fillMaxSize().verticalScroll(scroll).padding(room).padding(horizontal = 16.dp).padding(bottom = 24.dp), Alignment.TopCenter) {
            // With room for two, how it is stands beside the way to everything else.
            if (windowSize().width >= 840.dp) Row(Modifier.widthIn(max = 1100.dp), Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(20.dp)) { CareHero(care, advice); CareNow(care, advice, ::open) { sure.value = it } }
                Column(Modifier.weight(1f).padding(top = 16.dp)) { CareTopics(care, ::open) }
            } else Column(Modifier.widthIn(max = 640.dp), Arrangement.spacedBy(20.dp)) {
                CareHero(care, advice)
                CareNow(care, advice, ::open) { sure.value = it }
                CareTopics(care, ::open)
            }
        }
    }
    SureSheet(sure)
}

private val groups = listOf(
    "Body" to listOf(CareTopic.health, CareTopic.power, CareTopic.lifetime, CareTopic.diagnostics),
    "What it can do" to listOf(CareTopic.policies, CareTopic.recognition, CareTopic.gamepad, CareTopic.tags, CareTopic.photos),
    "Who and where" to listOf(CareTopic.looks, CareTopic.wifi, CareTopic.account),
    "Software" to listOf(CareTopic.updates, CareTopic.system, CareTopic.services, CareTopic.report),
)

/** The way to every page, in groups. */
@Composable
private fun CareTopics(care: Care, open: (CareTopic) -> Unit) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(22.dp)) {
        for ((title, all) in groups) {
            val ready = all.filter { care.isReal || !it.needsRobot }
            if (ready.isNotEmpty()) Section(title) {
                for (topic in ready) row(topic.title, care.said(topic) ?: topic.about, onClick = { open(topic) }, leading = { TopicSign(topic) })
            }
        }
        if (!care.isReal) Section("A real duck also has") {
            for (topic in CareTopic.entries) if (topic.needsRobot) row(topic.title, topic.about, enabled = false, leading = { TopicSign(topic) })
        }
    }
}
/** What a page would say, when it is known already. */
private fun Care.said(topic: CareTopic): String? {
    fun <T> said(call: String, read: (JSON) -> T): T? = last(call)?.let(read)
    return when (topic) {
        CareTopic.health -> said("robot.health", CareHealth::read)?.let { if (it.degraded) "Works with a fault" else it.healthy?.let { well -> if (well) "Well" else "Look at it" } }
        CareTopic.wifi -> said("net.status", CareNet::read)?.takeIf { it.ssid.isNotEmpty() }?.let { net -> net.ssid + (net.signal?.let { " · ${it.roundedInt()}%" } ?: "") }
        CareTopic.updates -> said("update.status", CareProgram::list)?.firstOrNull()?.let { if (it.isBusy) CareWords.spoken(it.phase) + "…" else it.installed?.let { version -> "Version $version" } }
        CareTopic.system -> said("os.status", CareSystem::read)?.let { if (it.isBusy) CareWords.spoken(it.phase) + "…" else it.ready?.let { new -> "Version ${new.version} is ready" } }
        CareTopic.services -> said("system.services", CareUnit::list)?.let { units -> val bad = units.count { it.isBad }; if (bad > 0) "$bad not running" else if (units.isEmpty()) null else "All running" }
        else -> null
    }
}

/** Opens the page of a topic. */
@Composable
fun CareTopicPage(care: Care, topic: CareTopic) = when (topic) {
    CareTopic.health -> HealthPage(care)
    CareTopic.power -> PowerPage(care)
    CareTopic.lifetime -> LifetimePage(care)
    CareTopic.diagnostics -> DiagnosticsPage(care)
    CareTopic.policies -> PoliciesPage(care)
    CareTopic.gamepad -> GamepadPage(care)
    CareTopic.photos -> PhotosPage(care)
    CareTopic.tags -> TagsPage(care)
    CareTopic.recognition -> RecognitionPage(care)
    CareTopic.looks -> LooksPage(care)
    CareTopic.wifi -> WifiPage(care)
    CareTopic.account -> AccountPage(care)
    CareTopic.updates -> UpdatesPage(care)
    CareTopic.system -> SystemPage(care)
    CareTopic.services -> ServicesPage(care)
    CareTopic.report -> ReportPage(care)
}
