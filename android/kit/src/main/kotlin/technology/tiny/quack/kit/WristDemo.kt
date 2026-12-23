package technology.tiny.quack.kit

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/**
 * The demo flock on the watch. A real dashboard is one place that both devices ask, but the pretend one lives inside each
 * app. So with the phone near, the watch asks the phone's: what it sees, says and switches then belongs to the ducks it walks.
 */
internal class WristDemo(
    /** Where [phone] may be used. */
    private val home: CoroutineContext,
    /** The watch's own flock, for when the phone is away. */
    private val own: Transport = API.transport(Dashboard.demo),
    private val phone: () -> WristPipe?,
) : Transport {
    /** Null when the phone is away or did not answer. */
    private suspend fun ask(request: URLRequest): HTTPAnswer? {
        val url = request.url
        val query = url.queryParameterNames.associateWith { url.queryParameter(it) ?: "" }
        val wish = WristAsk.Demo(request.method, "/" + url.pathSegments.joinToString("/"), query, request.body)
        val answer = withContext(home) {
            val pipe = phone()?.takeIf { it.reachable } ?: return@withContext null
            try { pipe.ask(wish, request.timeout) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
        return when (answer) {
            is WristAnswer.Demo -> HTTPAnswer(answer.body, answer.status)
            is WristAnswer.Failed -> throw QuackError.Refused(answer.why)
            else -> null
        }
    }
    override suspend fun data(request: URLRequest): HTTPAnswer = ask(request) ?: own.data(request)
    override fun lines(request: URLRequest): Flow<String> = flow {
        val answer = ask(request) ?: return@flow emitAll(own.lines(request))
        for (line in answer.data.decodeToString().split("\n")) if (line.isNotEmpty()) emit(line)
    }
    override fun socket(request: URLRequest): Socket = own.socket(request)
}
