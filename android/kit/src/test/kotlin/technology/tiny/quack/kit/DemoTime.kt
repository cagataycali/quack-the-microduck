package technology.tiny.quack.kit

import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Time for the demo's tests. It stands still while anything is left to do and then jumps to whatever comes next, so a call
 * of a minute takes a moment, and a busy computer changes nothing. Everything in it happens on the thread that calls [run].
 *
 *     DemoTime().run { … sleep(60.0) … }
 */
@OptIn(InternalCoroutinesApi::class)
internal class DemoTime : DemoClock {
    private class Sleeper(val until: Double, val order: Long, val wake: () -> Unit)

    private val lock = Object()
    private val ready = ArrayDeque<Runnable>()
    private val sleepers = PriorityQueue<Sleeper>(compareBy({ it.until }, { it.order }))
    private var order = 0L
    private var broken: Throwable? = null
    @Volatile override var uptime = 1000.0
        private set
    override val wall: Double get() = 1_790_000_000 + uptime

    /** `delay` and `withTimeout` of the app's own code run on this time too. */
    private inner class Place : CoroutineDispatcher(), Delay {
        override fun dispatch(context: CoroutineContext, block: Runnable) = synchronized(lock) { ready += block; lock.notifyAll() }
        override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) { wake(timeMillis / 1000.0) { if (continuation.isActive) continuation.resume(Unit) } }
        override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle {
            val sleeper = wake(timeMillis / 1000.0) { block.run() }
            return DisposableHandle { synchronized(lock) { sleepers -= sleeper } }
        }
    }
    private val place = Place() + CoroutineExceptionHandler { _, e -> synchronized(lock) { if (broken == null) broken = e } }
    override fun line(): CoroutineContext = place
    override val aside: CoroutineContext get() = place

    override suspend fun sleep(seconds: Double) = suspendCancellableCoroutine { who -> wake(seconds) { if (who.isActive) who.resume(Unit) } }
    private fun wake(after: Double, wake: () -> Unit) = synchronized(lock) { Sleeper(uptime + maxOf(0.0, after), order++, wake).also { sleepers += it } }

    /** `seconds` of this time are the most it may take. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> run(seconds: Double = 300.0, test: suspend CoroutineScope.() -> T): T {
        val scope = CoroutineScope(SupervisorJob() + place)
        val job = scope.async(block = test)
        val end = uptime + seconds
        val patience = System.nanoTime() + 120e9.toLong()
        while (!job.isCompleted) {
            next()?.run()
            broken?.let { throw AssertionError("A job of the demo ended with an error", it) }
            if (uptime > end || System.nanoTime() > patience) throw AssertionError("Waited in vain, for ${(uptime - end + seconds).toInt()} s of the demo's time")
        }
        scope.cancel()
        job.getCompletionExceptionOrNull()?.let { throw it }
        return job.getCompleted()
    }
    private fun next(): Runnable? = synchronized(lock) {
        // Answers are read on other threads, which need a moment that this clock does not see.
        if (ready.isEmpty()) lock.wait(1)
        if (ready.isEmpty()) sleepers.poll()?.let { uptime = maxOf(uptime, it.until); it.wake() }
        ready.removeFirstOrNull()
    }
}

/** A person with the app open: the live link of a demo of their own, and what it says now. */
internal class DemoPerson private constructor(val time: DemoTime, val api: API) {
    val world: DemoWorld get() = (api.transport as DemoTransport).world
    val link: Socket = api.socket("/ws")
    var peer = ""
        private set
    var ducks: JSON = JSON.Null
        private set
    private suspend fun read() {
        while (true) {
            val packet = JSON.parse((try { link.receive() } catch (_: SocketClosed) { return } as SocketFrame.Text).text)!!
            if (packet["type"].string == "state") { peer = packet["peer"].string!!; ducks = packet["ducks"] }
        }
    }
    suspend fun until(what: String, seconds: Double = 60.0, met: suspend () -> Boolean) {
        val end = time.uptime + seconds
        while (!met()) { if (time.uptime > end) throw AssertionError("Waited in vain for $what"); time.sleep(0.05) }
    }
    /** `select` or a command, as the app sends it. */
    suspend fun send(vararg fields: Pair<String, Any?>) = link.send(SocketFrame.Text(json(*fields).line))

    companion object {
        /** Everything that `test` starts, and the link, ends with it. */
        fun opens(vararg scenes: String, selected: List<String> = emptyList(), test: suspend CoroutineScope.(DemoPerson) -> Unit) {
            DemoTransport.painter = AwtPainter
            val time = DemoTime()
            time.run {
                val me = DemoPerson(time, API(Dashboard.demo, DemoTransport(time, *scenes)))
                async { me.read() }
                me.until("the first state") { me.peer.isNotEmpty() }
                if (selected.isNotEmpty()) me.send("select" to selected)
                test(me)
                me.link.close()
            }
        }
    }
}
