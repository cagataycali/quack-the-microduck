package technology.tiny.quack.kit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext
import kotlin.math.ceil

/**
 * The time in which the demo lives. A phone has its own; the tests make theirs, so that a call of a minute takes a moment
 * and a busy computer changes nothing.
 */
internal interface DemoClock {
    /** Seconds since some moment in the past. Only grows. */
    val uptime: Double
    /** Seconds since 1970. */
    val wall: Double
    suspend fun sleep(seconds: Double)
    /** A place in which only one thing happens at a time. Every world has one of its own. */
    fun line(): CoroutineContext
    /** Where long work goes that the ducks need not wait for, such as drawing. */
    val aside: CoroutineContext

    object Phone : DemoClock {
        override val uptime get() = Clock.now()
        override val wall get() = System.currentTimeMillis() / 1e3
        override suspend fun sleep(seconds: Double) = delay(ceil(seconds * 1000).toLong())
        override fun line(): CoroutineContext = Dispatchers.Default.limitedParallelism(1)
        override val aside: CoroutineContext get() = Dispatchers.Default
    }
}

/** What `work` answers, or null when that takes longer than `seconds`. */
internal suspend fun <T> DemoClock.within(seconds: Double, work: suspend () -> T): T? = coroutineScope {
    val job = async { work() }
    val alarm = launch { sleep(seconds); job.cancel() }
    try {
        job.await()
    } catch (late: CancellationException) {
        // Whoever waits here may have been cancelled, too. That is not the same as being late.
        currentCoroutineContext().ensureActive()
        null
    } finally {
        alarm.cancel()
    }
}
