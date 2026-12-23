package technology.tiny.quack.moves

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.Floating
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.kit.About
import technology.tiny.quack.kit.GalleryMove
import technology.tiny.quack.kit.Hub
import technology.tiny.quack.kit.Move
import technology.tiny.quack.kit.MovesLibrary
import technology.tiny.quack.kit.MoveTrainer
import technology.tiny.quack.kit.Policy
import technology.tiny.quack.kit.chosen
import technology.tiny.quack.kit.endless
import technology.tiny.quack.kit.origin
import technology.tiny.quack.kit.repo
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic

/** What the page read about its move. It stays while another page covers this one. */
private class MoveNews {
    /** The moves in its repository. Usually one. */
    var policies by mutableStateOf<List<Policy>>(emptyList())
    var picked by mutableStateOf<String?>(null)
    var trouble by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false)
    /** The person started the film although films do not play by themselves now. */
    var asked by mutableStateOf(false)

    suspend fun load(card: GalleryMove, library: MovesLibrary) {
        if (policies.isNotEmpty() || loading) return
        loading = true; trouble = null
        try {
            val found = library.policies(card.repo)
            policies = found
            picked = (found.firstOrNull { it.id == card.id } ?: found.firstOrNull { it.problem.isEmpty() } ?: found.firstOrNull())?.id
            if (found.isEmpty()) trouble = "This repository has no move that a duck can run."
        } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words } finally { loading = false }
    }
}

/** What each duck calls the move. */
private fun versions(about: List<About>, topic: MoveTopic, picked: String?): Map<String, Move> = about.mapNotNull { duck ->
    val move = when (topic) {
        is MoveTopic.Own -> duck.moves.firstOrNull { it.name == topic.known.id && it.origin == null }
        is MoveTopic.Published -> duck.moves.firstOrNull { move ->
            val id = move.origin?.id ?: return@firstOrNull false
            if (picked != null) id == picked else id == topic.card.id || '#' !in topic.card.id && id.startsWith(topic.card.id + "#")
        }
    }
    move?.let { duck.id to it }
}.toMap()

/** Everything about one move, from its film to the ducks that know it. */
@Composable
fun MovePage(topic: MoveTopic, library: MovesLibrary) {
    val flock = LocalFlock.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val news = retain { MoveNews() }
    val card = (topic as? MoveTopic.Published)?.card
    // The moves of the demo flock are invented, so they have no page.
    val published = !flock.api.dashboard.isDemo
    val policy = news.policies.firstOrNull { it.id == news.picked }
    val title = if (policy != null && news.policies.size > 1) policy.label else when (topic) { is MoveTopic.Published -> topic.card.title; is MoveTopic.Own -> topic.known.move.label }
    // It lives in the library, so a lesson goes on when this page closes and is found again when it opens.
    val trainer = policy?.takeIf { it.problem.isEmpty() }?.let { remember(library, it) { library.trainer(it) } }
    val known = remember(flock.about, topic, news.picked) { versions(flock.about, topic, news.picked) }
    if (card != null) LaunchedEffect(card, library) { news.load(card, library) }

    val scroll = rememberScrollState()
    val past by remember { derivedStateOf { scroll.value > 900 } }
    Page(if (past) title else "", actions = {
        if (card != null) {
            val saved = card.repo in library.saved
            Haptic(HapticFeedbackType.SegmentTick, saved)
            IconButton({ library.toggleSaved(card.repo) }) { Icon(symbol(if (saved) "bookmark.fill" else "bookmark"), if (saved) "Remove bookmark" else "Bookmark", tint = if (saved) Theme.amber else Theme.ink) }
            if (published) IconButton({ context.share(Hub.page(card.repo).toString()) }) { Icon(symbol("square.and.arrow.up"), "Share") }
        }
    }) { room ->
        val top: @Composable () -> Unit = {
            Hero(card?.clip ?: card?.let { library.clip(it.repo) }, title, news)
            Words(title, card, topic, policy, published)
            if (card != null) FactStrip(card, policy, Modifier.bleed(Theme.edge))
            if (news.policies.size > 1) Section { choice("${news.policies.size} moves on this page", policy, news.policies, { it?.label.orEmpty() }) { news.picked = it?.id } }
            if (policy != null && policy.problem.isNotEmpty()) MoveNote("A duck cannot learn this one. ${policy.problem.sentence}.")
        }
        val lesson = remember { BringIntoViewRequester() }
        val rest: @Composable () -> Unit = {
            // Right after a lesson, "run it" belongs where the lesson was, not further up.
            val fresh = trainer?.results?.any { it.ok } == true
            val knows: @Composable () -> Unit = { KnowsCard(title, known, policy?.seated, policy?.sha, fresh) }
            if (known.isNotEmpty() && !fresh) knows()
            if (trainer != null) {
                RehearsalCard(trainer, Modifier.bringIntoViewRequester(lesson))
                if (trainer.busy || trainer.policy.endless || flock.about.any { trainer.known(it) == null }) TeachCard(trainer)
                if (known.isNotEmpty() && fresh) knows()
            }
            if (news.loading) Reading()
            news.trouble?.let { why ->
                MoveNote(why)
                if (card != null) SoftButton("Try again") { scope.launch { news.load(card, library) } }
            }
            if (card != null && published) Links(card, policy)
        }
        if (trainer != null) LaunchedEffect(trainer) { picture(trainer, flock.chosen.map { it.id }) { end -> if (end) scroll.animateScrollTo(scroll.maxValue) else lesson.bringIntoView() } }
        Box(Modifier.fillMaxSize().verticalScroll(scroll).padding(room).padding(horizontal = Theme.edge).padding(top = 4.dp, bottom = 28.dp), Alignment.TopCenter) {
            if (windowSize().width >= 840.dp) Row(Modifier.widthIn(max = 1200.dp), Arrangement.spacedBy(28.dp)) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(18.dp)) { top() }
                Column(Modifier.weight(1f).animateContentSize(), Arrangement.spacedBy(16.dp)) { rest() }
            } else Column(Modifier.widthIn(max = 640.dp), Arrangement.spacedBy(18.dp)) { top(); Column(Modifier.animateContentSize(), Arrangement.spacedBy(16.dp)) { rest() } }
        }
    }
}

@Composable
private fun Hero(clip: technology.tiny.quack.kit.Clip?, title: String, news: MoveNews) {
    var seen by remember { mutableStateOf(false) }
    var awake by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { awake = true; onPauseOrDispose { awake = false } }
    val freely = filmsPlay(reduceMotion())
    Box(Modifier.onVisibilityChanged(minFractionVisible = 0.3f) { seen = it }.clip(RoundedCornerShape(24.dp))) {
        FilmView(clip, seen && awake && (news.asked || freely), Modifier.fillMaxWidth().aspectRatio(16f / 10), width = 1200, name = title, wanted = news.asked)
        if (clip != null && !news.asked && !freely) Floating(Modifier.align(Alignment.BottomEnd).padding(12.dp), androidx.compose.foundation.shape.CircleShape, onClick = { news.asked = true }) {
            Row(Modifier.heightIn(min = 44.dp).padding(start = 14.dp, end = 18.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Icon(symbol("play.fill"), null, tint = Theme.green)
                Text("Play", style = MaterialTheme.typography.labelLarge, modifier = Modifier.semantics { stateDescription = FilmRules.saving ?: "Films do not play by themselves" })
            }
        }
        if (clip?.byAuthor == true) FilmTag("Filmed by the author", "person.fill", Modifier.align(Alignment.BottomStart).padding(12.dp))
    }
}

@Composable
private fun Words(title: String, card: GalleryMove?, topic: MoveTopic, policy: Policy?, published: Boolean) {
    val web = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        if (card != null) Row(
            Modifier.clip(RoundedCornerShape(8.dp)).then(if (published) Modifier.clickable(role = Role.Button, onClickLabel = "Open their page on Hugging Face") { web.openUri(Hub.page(card.owner).toString()) } else Modifier).heightIn(min = 32.dp).padding(end = 6.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            val color = if (published) Theme.green else Theme.sub
            Text("by ${card.author}", style = MaterialTheme.typography.titleSmall, color = color)
            if (card.official) Icon(symbol("checkmark.seal.fill"), "Official", Modifier.size(18.dp), tint = color)
        }
        val about = policy?.about?.ifEmpty { null } ?: when (topic) { is MoveTopic.Published -> topic.card.about; is MoveTopic.Own -> topic.known.move.about }
        if (about.isNotEmpty()) SelectionContainer { Text(about, style = MaterialTheme.typography.bodyLarge) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Reading() = Column(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
    LoadingIndicator(color = Theme.green)
    Text("Reading the move…", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
}

@Composable
private fun Links(card: GalleryMove, policy: Policy?) = Section {
    val page = policy?.url?.toHttpUrlOrNull()?.takeIf(Hub::allows) ?: Hub.page(card.repo)
    link("Page on Hugging Face", page.toString(), sign = "safari")
    card.simulator?.let { link("Try it in Pollen's simulator", it.toString(), sign = "cube") }
}

/** For pictures: `--es moves.do rehearse|teach` presses the button and scrolls there. */
private suspend fun picture(trainer: MoveTrainer, ids: List<String>, show: suspend (Boolean) -> Unit) {
    val job = Args.string("moves.do") ?: return
    if (pressed) return
    pressed = true
    if (job == "teach") trainer.teach(ids) else if (job == "rehearse") trainer.rehearse()
    while (trainer.busy) delay(200)
    delay(600)
    show(job == "teach")
}
private var pressed = false
