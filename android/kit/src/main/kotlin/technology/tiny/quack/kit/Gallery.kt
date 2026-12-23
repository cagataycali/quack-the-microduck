package technology.tiny.quack.kit

import java.io.File
import java.text.Collator
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Where published moves live. The phone loads nothing from the internet but these public files. */
object Hub {
    val site: HttpUrl = "https://huggingface.co".toHttpUrl()
    /** Pollen Robotics makes the duck; its own set lives in one repository. */
    const val maker = "pollen-robotics"
    const val official = "$maker/microduck-policies"

    /** The addresses come from a dashboard, so only Hugging Face itself is ever asked. */
    fun allows(url: HttpUrl?): Boolean {
        if (url == null || !url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        return url.host == "huggingface.co" || url.host.endsWith(".huggingface.co") || url.host.endsWith(".hf.co")
    }
    fun page(repo: String): HttpUrl = site.newBuilder().addPathSegments(repo).build()
    internal fun link(text: String?): HttpUrl? = text?.toHttpUrlOrNull()?.takeIf(::allows)
}

/** A short film of a move. */
data class Clip(
    val video: HttpUrl,
    val poster: HttpUrl? = null,
    /** The version of the move that was filmed. */
    val sha: String = "",
    /** Filmed by the author instead of Pollen's own simulator. */
    val byAuthor: Boolean = false,
) : Writes {
    override val json: JSON get() = sparse("video" to video.toString(), "poster" to poster?.toString(), "sha" to sha, "authorVideo" to byAuthor)
    /** As the dashboard sends it, with "" for what is missing, and as the phone keeps it. */
    companion object : Reads<Clip> {
        override fun read(json: JSON): Clip? =
            Clip(Hub.link(json["video"].string) ?: return null, Hub.link(json["poster"].string), json["sha"].string ?: "", json["authorVideo"].bool ?: false)
    }
}

/** A move somebody published, as a card in the library. */
data class GalleryMove(
    /** "owner/repository", or "owner/repository#file" when the repository holds several. */
    val id: String,
    val title: String,
    val about: String = "",
    val event: String = "",
    val license: String = "",
    val rollers: Boolean = false,
    val modified: Boolean = false,
    val likes: Int = 0,
    val downloads: Int = 0,
    /** ISO 8601; sorts as text. */
    val changed: String = "",
    val clip: Clip? = null,
    /** Pollen's simulator in the browser. */
    val simulator: HttpUrl? = null,
    /** Null until its manifest was read: the gallery does not say. */
    val seated: Boolean? = null,
) : Writes {
    val repo: String get() = id.substringBefore('#')
    val owner: String get() = id.substringBefore('/')
    val author: String get() = if (owner == Hub.maker) "Pollen Robotics" else owner
    val official: Boolean get() = owner == Hub.maker
    val date: Instant? get() = runCatching { OffsetDateTime.parse(changed).toInstant() }.getOrNull()

    /** In the dashboard's own words, so one reader understands both. */
    override val json: JSON
        get() = sparse(
            "id" to id, "description" to about, "event" to event, "license" to license, "rollers" to rollers, "mods" to modified, "likes" to likes,
            "downloads" to downloads, "modified" to changed, "simulator" to simulator?.toString(),
        ).let { JSON.Obj(it.fields.orEmpty() + clip?.json?.fields.orEmpty()) }

    companion object : Reads<GalleryMove> {
        override fun read(json: JSON): GalleryMove? {
            val id = json["id"].string?.takeIf { '/' in it } ?: return null
            return GalleryMove(
                id, title(id), json["description"].string ?: "", json["event"].string ?: "", json["license"].string ?: "",
                rollers = json["rollers"].bool ?: false, modified = json["mods"].bool ?: false, likes = json["likes"].int ?: 0, downloads = json["downloads"].int ?: 0,
                changed = json["modified"].string ?: "", clip = json.read(Clip), simulator = Hub.link(json["simulator"].string),
            )
        }
        /** A search result has no gallery entry of its own, but may share its film. */
        operator fun invoke(p: Policy, clip: Clip? = null) = GalleryMove(
            p.id, p.label.ifEmpty { title(p.id) }, p.about, rollers = p.mode == "roller", likes = p.likes,
            clip = Hub.link(p.video)?.let { Clip(it, sha = p.sha, byAuthor = true) } ?: clip, seated = if (p.problem.isEmpty()) p.seated else null,
        )
        /** A move a duck knows. Null when the robot does not say where it came from. */
        operator fun invoke(move: Move, clip: Clip? = null): GalleryMove? = move.origin?.let { GalleryMove(it.id, move.label, move.about, clip = clip) }

        private val prefix = Regex("^microduck[-_]", RegexOption.IGNORE_CASE)
        /** "owner/microduck-happy-hop" → "Happy hop". */
        internal fun title(id: String): String = id.substringAfterLast('/').substringBefore('#').replace(prefix, "").replace("-", " ").titled
    }
}

/** A published policy and its version. */
data class Origin(val id: String, val sha: String) {
    val repo: String get() = id.substringBefore('#')
}
/** The published policy and version it was made from: "owner/repository#file@version". */
val Move.origin: Origin? get() = if ('@' in source && '/' in source) Origin(source.substringBeforeLast('@'), source.substringAfterLast('@')) else null

val Policy.repo: String get() = id.substringBefore('#')
val Policy.file: String get() = id.substringAfter('#', "")
val Policy.source: String get() = "$id@$sha"
/** Runs until it is stopped, so a person chooses for how long. */
val Policy.endless: Boolean get() = seconds == null && problem.isEmpty()

/** The public library: every move in Pollen's gallery, and films of many more. */
data class Gallery(
    val moves: List<GalleryMove>,
    /** By repository. Covers moves that only a search finds. */
    val clips: Map<String, Clip>,
    /** The dashboard could not reach the gallery and answered from memory. */
    val stale: Boolean,
    val fetched: Instant,
) : Writes {
    override val json: JSON get() = json("policies" to moves, "clips" to clips, "stale" to stale, "fetched" to fetched.toEpochMilli())

    companion object : Reads<Gallery> {
        /** As the phone keeps it. */
        override fun read(json: JSON): Gallery? = made(json, json["clips"], Instant.ofEpochMilli(json["fetched"].long ?: return null))
        /** Two answers of the dashboard in one. The films may be missing. */
        internal fun read(gallery: ByteArray, clips: ByteArray?, at: Instant = Instant.now()): Gallery =
            JSON.parse(gallery)?.let { made(it, clips?.let(JSON::parse) ?: JSON.Null, at) } ?: throw QuackError.Unreadable

        private fun made(answer: JSON, clips: JSON, at: Instant): Gallery? {
            val films = clips.dictionary(Clip) ?: emptyMap()
            val moves = answer["policies"].list(GalleryMove)?.distinctBy { it.id } ?: return null
            return Gallery(moves.map { move -> films[move.id]?.let { move.copy(clip = it) } ?: move }, films, answer["stale"].bool ?: false, at)
        }
    }
}

/** About 1.3 MB of JSON in two answers, read away from the main thread. */
suspend fun API.library(): Gallery = coroutineScope {
    val films = async { try { data("/api/moves/previews", timeout = 60.0) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } }
    val moves = data("/api/moves/gallery", timeout = 60.0)
    val clips = films.await()
    withContext(Dispatchers.Default) { Gallery.read(moves, clips) }
}

/** The app's own place for what can be fetched again. Android empties it when space runs out. */
internal val cachesDirectory: File get() = File(System.getProperty("java.io.tmpdir") ?: ".")

/** Keeps the gallery on the phone, so it opens at once and also without a network. */
class GalleryShelf(dashboard: Dashboard, folder: File = cachesDirectory) {
    private val file = File(folder, if (dashboard.isDemo) "gallery-demo-1.json" else "gallery-1.json")
    suspend fun load(): Gallery? = withContext(Dispatchers.IO) { runCatching { JSON.parse(file.readBytes()) }.getOrNull()?.read(Gallery) }
    suspend fun save(gallery: Gallery): Unit = withContext(Dispatchers.IO) {
        // Written beside it first, so an app that ends half-way leaves the old one whole.
        runCatching { File(file.path + ".new").run { parentFile?.mkdirs(); writeText(gallery.json.line); renameTo(file) } }
    }
    companion object {
        /** Seconds. */
        const val day = 86_400L
    }
}

/** What to show of the gallery, and in which order. */
data class GalleryFilter(
    val text: String = "",
    val event: String = "",
    val gear: Gear? = null,
    val official: Boolean = false,
    val filmed: Boolean = false,
    val saved: Boolean = false,
    /** Only moves that start from sitting. See [MovesLibrary.lookFurther]. */
    val seated: Boolean = false,
    val order: Order = Order.featured,
) {
    enum class Order(val title: String) { featured("Featured"), likes("Most liked"), downloads("Most downloaded"), newest("Newest"), alphabet("Name") }
    enum class Gear { feet, rollers, modified }
    /** Nothing is left out and the order is Pollen's own. */
    val isPlain: Boolean get() = this == GalleryFilter()

    fun apply(to: List<GalleryMove>, saved: Set<String> = emptySet()): List<GalleryMove> {
        val words = words(text)
        val found = to.filter { m ->
            if (official && !m.official || filmed && m.clip == null || this.saved && m.id !in saved || seated && m.seated != true) return@filter false
            if (event.isNotEmpty() && m.event != event) return@filter false
            val fits = when (gear) { Gear.feet -> !m.rollers && !m.modified; Gear.rollers -> m.rollers; Gear.modified -> m.modified; null -> true }
            if (!fits || words.isEmpty()) return@filter fits
            val all = "${m.id} ${m.title} ${m.event} ${m.about} ${m.license}".lowercase()
            words.all { it in all }
        }
        // Equal ones stay in the order they had.
        return when (order) {
            Order.featured -> found
            Order.likes -> found.sortedByDescending { it.likes }
            Order.downloads -> found.sortedByDescending { it.downloads }
            Order.newest -> found.sortedByDescending { it.changed }
            Order.alphabet -> found.sortedWith(compareBy(ByName()) { it.title })
        }
    }
    internal companion object {
        private val gaps = Regex("[\\s/_-]+")
        fun words(text: String): List<String> = text.lowercase().split(gaps).filter { it.isNotEmpty() }
    }
}

/** As a person sorts names: without capitals, and 2 before 10. */
internal class ByName : Comparator<String> {
    private val letters = Collator.getInstance().apply { strength = Collator.SECONDARY }
    private val part = Regex("\\d+|\\D+")
    override fun compare(a: String, b: String): Int {
        val one = part.findAll(a).map { it.value }.toList(); val two = part.findAll(b).map { it.value }.toList()
        for ((x, y) in one.zip(two)) {
            val numbers = x[0].isDigit() && y[0].isDigit()
            val order = if (numbers) compareValuesBy(x, y, { it.trimStart('0').length }, { it.trimStart('0') }) else letters.compare(x, y)
            if (order != 0) return order
        }
        return one.size - two.size
    }
}
