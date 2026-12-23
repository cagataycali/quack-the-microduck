package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Duration
import java.time.Instant
import kotlin.reflect.KMutableProperty0
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What Hugging Face answered to a search, page by page. */
data class HubSearch(
    val text: String = "",
    val rows: List<Policy> = emptyList(),
    val more: Boolean = false,
    val loading: Boolean = false,
    val trouble: String? = null,
)

/**
 * The moves library of one dashboard: the gallery, searches on the Hub, bookmarks and running lessons.
 * Screens only read finished lists from it.
 */
class MovesLibrary(
    val flock: Flock,
    private val shelf: GalleryShelf = GalleryShelf(flock.api.dashboard),
    private val store: Defaults = Vault.defaults,
) {
    var gallery by mutableStateOf<Gallery?>(null); private set
    var loading by mutableStateOf(false); private set
    /** Why the newest gallery could not be loaded. */
    var trouble by mutableStateOf<String?>(null); private set
    /** The filtered gallery. */
    var shown by mutableStateOf<List<GalleryMove>>(emptyList()); private set
    /** Events in the gallery, for the filter. */
    var events by mutableStateOf<List<String>>(emptyList()); private set
    private var wish by mutableStateOf(GalleryFilter())
    var filter: GalleryFilter
        get() = wish
        set(value) {
            val before = wish
            if (value == before) return
            wish = value
            sift()
            if (value.text != before.text) typed()
        }
    /** More moves on the Hub for the words in the search field. */
    var hub by mutableStateOf(HubSearch()); private set
    /** Pollen's own set for the duck, which is not in the gallery. */
    var official by mutableStateOf(HubSearch()); private set
    /** The search for moves that start sitting looks through the Hub page by page. */
    var further by mutableStateOf(HubSearch()); private set
    /** The three searches as cards: without what the gallery shows already, Pollen's set, and the ones that start sitting. */
    var found by mutableStateOf<List<GalleryMove>>(emptyList()); private set
    var officials by mutableStateOf<List<GalleryMove>>(emptyList()); private set
    var sitting by mutableStateOf<List<GalleryMove>>(emptyList()); private set
    /** Repositories the person bookmarked. */
    var saved by mutableStateOf(store.json(marks).strings.orEmpty().toSet()); private set

    private class Kept(val at: Double, val found: List<Policy>)
    private var typing: Job? = null
    private val details = mutableMapOf<String, Kept>()
    private var trainers by mutableStateOf<Map<String, MoveTrainer>>(emptyMap())

    // The gallery

    /** Shows the kept gallery at once and asks for a new one when it is older than a day. */
    suspend fun open() {
        if (gallery == null) shelf.load()?.let(::show)
        gallery?.let { if (Duration.between(it.fetched, Instant.now()).seconds < GalleryShelf.day) return }
        refresh()
    }
    suspend fun refresh() {
        if (loading) return
        loading = true
        try {
            val new = flock.api.library()
            if (new.moves.isEmpty()) throw QuackError.Refused("The gallery is empty.")
            trouble = null
            show(new)
            // A gallery from the dashboard's memory is not worth a day.
            if (!new.stale) shelf.save(new)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = e.words } finally { loading = false }
    }
    private fun show(new: Gallery) {
        gallery = new
        events = new.moves.map { it.event }.filter { it.isNotEmpty() }.distinct().sorted()
        sift()
    }
    private fun sift() {
        shown = if (filter.seated) emptyList() else filter.apply(gallery?.moves.orEmpty(), saved)
        gather()
    }
    fun clip(repo: String): Clip? = gallery?.let { all -> all.clips[repo] ?: all.moves.firstOrNull { it.id == repo }?.clip }
    fun card(policy: Policy): GalleryMove = GalleryMove(policy, clip(policy.repo))

    fun toggleSaved(id: String) {
        saved = if (id in saved) saved - id else saved + id
        store[marks] = JSON.of(saved.sorted()).line
        sift()
    }

    // The Hub

    private fun gather() {
        val words = GalleryFilter(text = filter.text, gear = filter.gear)
        val here = shown.map { it.repo }.toSet()
        found = hub.rows.filter { it.repo !in here }.map(::card).filter { filter.gear != GalleryFilter.Gear.feet || !it.rollers }
        officials = words.apply(official.rows.map(::card))
        sitting = words.apply(further.rows.filter { it.seated }.map(::card))
    }
    private fun typed() {
        typing?.cancel(); typing = null
        val text = filter.text.trim()
        if (text.length <= 2) return put(::hub, HubSearch())
        put(::hub, HubSearch(text, loading = true))
        typing = flock.scope.launch {
            // Every search makes the dashboard read many files from the Hub, so wait for a pause.
            delay(600)
            load(::hub, text)
        }
    }
    suspend fun moreFound() = load(::hub, hub.text)
    suspend fun openOfficial() { if (official.rows.isEmpty()) load(::official, Hub.official) }
    /**
     * The gallery does not say which moves start sitting; only each move's own manifest does. They are rare, so this goes
     * on for a few pages until it finds one more.
     */
    suspend fun lookFurther() {
        if (further.loading) return
        val before = sitting.size
        repeat(4) {
            load(::further, "")
            if (sitting.size > before || !further.more || further.trouble != null) return
        }
    }

    private fun put(search: KMutableProperty0<HubSearch>, value: HubSearch) { if (search.get() != value) { search.set(value); gather() } }
    private suspend fun load(search: KMutableProperty0<HubSearch>, text: String) {
        put(search, search.get().copy(text = text, loading = true, trouble = null))
        try {
            val page = flock.api.searchMoves(text.take(193), skip = search.get().rows.size)
            val now = search.get()
            if (now.text != text) return
            val known = now.rows.map { it.id }.toSet()
            put(search, now.copy(rows = now.rows + page.moves.filter { it.id !in known }, more = page.more && page.moves.isNotEmpty(), loading = false))
        } catch (e: CancellationException) {
            // The screen that asked has closed. The next one may ask again.
            if (search.get().text == text) put(search, search.get().copy(loading = false))
            throw e
        } catch (e: Exception) {
            if (search.get().text == text) put(search, search.get().copy(trouble = e.words, loading = false))
        }
    }

    /** The moves in a repository, with everything needed to run them. */
    suspend fun policies(repo: String): List<Policy> {
        details[repo]?.let { if (Clock.now() - it.at < 600) return it.found }
        val found = mutableListOf<Policy>()
        while (true) {
            val page = flock.api.searchMoves(repo, skip = found.size)
            found += page.moves
            if (!page.more || page.moves.isEmpty() || found.size > 200) break
        }
        details[repo] = Kept(Clock.now(), found)
        return found
    }

    // Lessons

    fun trainer(policy: Policy): MoveTrainer =
        trainers[policy.source] ?: MoveTrainer(policy, flock).also { trainers = trainers + (policy.source to it) }
    /** A lesson that runs now, also when its page is closed. */
    val teaching: MoveTrainer? get() = trainers.values.firstOrNull { it.isTeaching }

    companion object {
        private const val marks = "moves.saved"
        private var current: MovesLibrary? = null
        /** One per connection, so a page that opens again finds its lesson still running. */
        fun of(flock: Flock): MovesLibrary = current?.takeIf { it.flock === flock } ?: MovesLibrary(flock).also { current = it }
    }
}
