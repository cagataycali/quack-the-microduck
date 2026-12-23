package technology.tiny.quack.kit

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.Headers.Companion.toHeaders
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Fetches the public films and posters of the gallery, and keeps them for next time.
 *
 * Players and image views would tell Hugging Face about the phone, its language and the session. This sends a plain
 * request to Hugging Face alone, without cookies, and hands out a file.
 */
class GalleryMedia(
    private val folder: File = File(cachesDirectory, "gallery"),
    private val limit: Long = 200L shl 20,
    /** Answers instead of the network, in tests. */
    network: Interceptor? = null,
) {
    private class Job(val task: Deferred<File>) { var waiting = 0 }
    private val running = mutableMapOf<HttpUrl, Job>()
    /** Whether the person wants to save mobile data now. Films then only come when somebody asks for one. */
    @Volatile var saving: () -> Boolean = { false }

    private val client = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 4 })
        // Each step is looked at here, so OkHttp follows none.
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .apply { network?.let(::addInterceptor) }
        .build()

    internal fun place(url: HttpUrl): File {
        val name = MessageDigest.getInstance("SHA-256").digest(url.toString().encodeToByteArray()).take(16).joinToString("") { "%02x".format(it) }
        return File(folder, name + if (isFilm(url)) ".mp4" else ".jpg")
    }
    /** The file when it is here already. */
    suspend fun kept(url: HttpUrl): File? = withContext(Dispatchers.IO) { here(url) }
    // The oldest go first when space runs out, so using one makes it young again.
    private fun here(url: HttpUrl): File? = place(url).takeIf { it.exists() }?.also { it.setLastModified(System.currentTimeMillis()) }

    /**
     * The file, fetched when needed. The download ends when nobody waits for it any more. `wanted` means that a person
     * asked for this one, so it comes although films are to save data now.
     */
    suspend fun file(url: HttpUrl, wanted: Boolean = false): File {
        kept(url)?.let { return it }
        if (!Hub.allows(url)) throw QuackError.Refused("Only previews on Hugging Face can be shown.")
        if (isFilm(url) && !wanted && saving()) throw QuackError.Refused("Films wait while the phone saves data.")
        val job = synchronized(running) {
            (running[url] ?: Job(background.async(Dispatchers.IO) { here(url) ?: fetch(url) }).also { running[url] = it }).also { it.waiting += 1 }
        }
        try { return job.task.await() } finally {
            synchronized(running) {
                job.waiting -= 1
                if (job.waiting == 0) { if (running[url] === job) running.remove(url); job.task.cancel() }
            }
        }
    }
    private suspend fun fetch(url: HttpUrl): File {
        folder.mkdirs()
        val part = File(folder, "${UUID.randomUUID()}.part")
        try {
            var next = url
            // Hugging Face sends downloads on to its own file servers. Anywhere else is refused.
            repeat(6) {
                val away = try {
                    client.newCall(Request.Builder().url(next).headers(headers.toHeaders()).build()).answer { response ->
                        if (response.isRedirect) return@answer response.header("Location")?.let(next::resolve)?.takeIf(Hub::allows) ?: throw gone
                        if (response.code != 200) throw gone
                        if (response.body.contentLength() > largest) throw tooLarge
                        if (response.body.byteStream().pour(part) { so -> if (so > largest) throw tooLarge } == 0L) throw gone
                        null
                    }
                } catch (_: IOException) { throw QuackError.Refused("Hugging Face cannot be reached.") }
                if (away == null) {
                    val file = place(url)
                    file.delete()
                    if (!part.renameTo(file)) throw gone
                    trim()
                    return file
                }
                next = away
            }
            throw gone
        } finally { part.delete() }
    }
    private fun trim() = synchronized(this) {
        // What another download is writing now does not count.
        val files = folder.listFiles().orEmpty().filter { it.extension != "part" }.sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (file in files) { if (total <= limit) break; total -= file.length(); file.delete() }
    }

    companion object {
        val shared: GalleryMedia by lazy { GalleryMedia() }
        /** One film may be this large. The rest stay a poster with a link. */
        internal const val largest = 24L shl 20
        /** The same for every phone. */
        internal val headers = mapOf("User-Agent" to "Quack", "Accept-Language" to "*", "Accept" to "*/*")
        private val gone = QuackError.Refused("This preview is not available.")
        private val tooLarge = QuackError.Refused("This film is too large to play here.")
        fun isFilm(url: HttpUrl): Boolean = url.pathSegments.last().substringAfterLast('.', "").lowercase() == "mp4"
    }
}
