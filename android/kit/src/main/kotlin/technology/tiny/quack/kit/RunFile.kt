package technology.tiny.quack.kit

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Where exports and videos lie while somebody looks at them. Other apps cannot read them here. */
val exportsFolder: File get() = File(cachesDirectory, "quack-files")

/**
 * Saves something large, such as an export or a video, straight into a file. `progress` gets the bytes so far, and all of
 * them when the dashboard knows; it is called on another thread. The file lives until the caller deletes it.
 */
suspend fun API.save(path: String, query: Map<String, String> = emptyMap(), name: String, progress: (Long, Long?) -> Unit = { _, _ -> }): File {
    val folder = File(exportsFolder, UUID.randomUUID().toString())
    // The name comes from the dashboard or a person: no slashes.
    val file = File(folder, name.replace('/', '-'))
    try {
        withContext(Dispatchers.IO) { folder.mkdirs() }
        if (transport is NetworkTransport) {
            val from = file(path, query)
            val request = Request.Builder().url(from.url).apply { for ((key, value) in from.headers) header(key, value) }.build()
            try {
                downloads.newCall(request).answer { response ->
                    if (response.code !in 200..299) throw API.failure(response.code, response.body.bytes())
                    val all = response.body.contentLength().takeIf { it > 0 }
                    response.body.byteStream().pour(file) { so -> progress(so, all) }
                }
            } catch (_: IOException) { throw QuackError.Unreachable }
        } else {
            val whole = data(path, query, timeout = 60.0)
            withContext(Dispatchers.IO) { file.writeBytes(whole) }
        }
        return file
    } catch (e: Throwable) { folder.deleteRecursively(); throw e }
}
/** Removes files of earlier exports. */
suspend fun API.Companion.tidy(): Unit = withContext(Dispatchers.IO) { exportsFolder.deleteRecursively() }

/** The dashboard packs an export before it answers, which can take minutes. */
private val downloads by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).addInterceptor(SameAddress)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(600, TimeUnit.SECONDS).build()
}

/** Asks, and reads the answer on the network's own thread. When the caller is cancelled, the connection ends at once. */
internal suspend fun <T> Call.answer(read: (Response) -> T): T = suspendCancellableCoroutine { out ->
    out.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = out.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) {
            val answer = runCatching { response.use(read) }
            answer.fold(out::resume, out::resumeWithException)
        }
    })
}
/** Writes everything into a file and returns how many bytes that were. */
internal fun InputStream.pour(file: File, progress: (Long) -> Unit): Long {
    var so = 0L
    val piece = ByteArray(64 * 1024)
    file.outputStream().use { out ->
        while (true) {
            val n = read(piece)
            if (n < 0) return so
            try { out.write(piece, 0, n) } catch (_: IOException) { throw QuackError.Refused("This phone has no room left for the file.") }
            so += n
            progress(so)
        }
    }
}
