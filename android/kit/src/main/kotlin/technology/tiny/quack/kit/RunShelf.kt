package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * The recorded runs of a dashboard: pages of twenty, newest first, with filters. The dashboard filters by duck and
 * outcome; who started a run and the words in it are looked up here, in what is loaded.
 */
class RunShelf(val api: API) {
    data class Filter(val duck: String = "", val outcome: String = "", val source: String = "", val text: String = "") {
        /** Only these reach the dashboard, for exports and syncs too. */
        val isWide: Boolean get() = duck.isEmpty() && outcome.isEmpty()
        val isLocal: Boolean get() = source.isNotEmpty() || words.isNotEmpty()
        val isEmpty: Boolean get() = isWide && !isLocal
        private val words: List<String> get() = text.split(" ").filter { it.isNotEmpty() }
        fun fits(run: Run): Boolean {
            if (source.isNotEmpty() && run.source != source) return false
            val all = listOf(run.task, run.title, run.note, run.reply, run.prompt, run.duck, run.source).joinToString(" ")
            return words.all { all.contains(it, ignoreCase = true) }
        }
    }
    data class Day(val date: LocalDate, val runs: List<Run>)

    var filter by mutableStateOf(Filter()); private set
    /** Storage, recording settings and the number of runs that fit duck and outcome. */
    var info by mutableStateOf<Runs?>(null); private set
    var runs by mutableStateOf<List<Run>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var trouble by mutableStateOf<String?>(null); private set
    /** Rises when another duck or outcome is chosen: what was asked before then no longer counts. */
    private var round = 0

    /** More pages wait on the dashboard. */
    val hasMore: Boolean get() = runs.size < (info?.count ?: 0)
    val shown: List<Run> get() = if (filter.isLocal) runs.filter(filter::fits) else runs
    fun days(zone: ZoneId = ZoneId.systemDefault()): List<Day> = days(shown, zone)
    /** Who starts runs: a person here, an agent, a friend. */
    val sources: List<String> get() = (runs.map { it.source } + filter.source).filter { it.isNotEmpty() }.distinct().sorted()

    suspend fun choose(next: Filter) {
        val wide = next.duck != filter.duck || next.outcome != filter.outcome
        filter = next
        if (wide) { round += 1; runs = emptyList(); info = info?.copy(count = 0); refresh() }
        search()
    }
    /** Loads older pages until a local filter has something to show, or everything was looked at. */
    suspend fun search() {
        val start = round
        while (filter.isLocal && hasMore && shown.size < 20 && start == round && trouble == null) { currentCoroutineContext().ensureActive(); more() }
    }
    suspend fun refresh() = load(0)
    suspend fun more() { if (hasMore) load(runs.size) }

    private suspend fun load(offset: Int) {
        val mine = round
        loading = true
        try {
            val page = api.runs(offset, filter.duck, filter.outcome)
            if (mine != round) return
            runs = merge(runs, page, offset)
            info = page; trouble = null
        } catch (e: CancellationException) { throw e } catch (e: Exception) { if (mine == round) trouble = e.words } finally { if (mine == round) loading = false }
    }

    // Changing

    fun put(run: Run) { runs = runs.map { if (it.id == run.id) run else it } }
    suspend fun delete(id: String) {
        api.delete(run = id)
        runs = runs.filter { it.id != id }
        info = info?.let { it.copy(count = it.count - 1) }
    }
    suspend fun set(enabled: Boolean? = null, camera: Boolean? = null, audio: Boolean? = null, text: Boolean? = null) {
        val before = info ?: return
        val next = before.copy(enabled = enabled ?: before.enabled, camera = camera ?: before.camera, audio = audio ?: before.audio, text = text ?: before.text)
        info = next
        try { api.runSettings(next.enabled, next.camera, next.audio, next.text) } catch (e: Exception) { info = before; throw e }
    }
    /** The run after this one in the list, to go on rating. */
    fun next(after: String): Run? = shown.let { list -> list.indexOfFirst { it.id == after }.takeIf { it >= 0 }?.let { list.getOrNull(it + 1) } }

    companion object {
        internal fun days(runs: List<Run>, zone: ZoneId): List<Day> =
            runs.groupBy { it.date.atZone(zone).toLocalDate() }.map { (date, all) -> Day(date, all.sortedByDescending { it.ts }) }.sortedByDescending { it.date }
        /**
         * Puts a page into the list. New runs push older ones onto later pages, so a page can repeat what is there; and
         * what the first page no longer has, somebody deleted.
         */
        internal fun merge(old: List<Run>, page: Runs, at: Int): List<Run> {
            val all = old.associateByTo(mutableMapOf()) { it.id }
            if (at == 0) {
                val end = if (page.runs.size < page.count) page.runs.lastOrNull()?.ts ?: Double.POSITIVE_INFINITY else Double.NEGATIVE_INFINITY
                val there = page.runs.map { it.id }.toSet()
                all.values.removeAll { it.ts >= end && it.id !in there }
            }
            for (run in page.runs) all[run.id] = run
            return all.values.sortedWith(compareByDescending<Run> { it.ts }.thenByDescending { it.id })
        }
    }
}
