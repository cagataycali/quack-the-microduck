package technology.tiny.quack

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.fail

/** What scripts/taps.sh told this run, such as the address of its private dashboard. */
fun given(name: String): String? = InstrumentationRegistry.getArguments().getString(name)?.ifEmpty { null }

/** The dashboard's own answers, so that a test can tell what really happened from what the screen says. */
class Server(val url: String, val key: String = "") {
    fun call(method: String = "GET", path: String, body: Map<String, Any?>? = null): JSONObject {
        val ask = URL("$url/api/$path").openConnection() as HttpURLConnection
        ask.requestMethod = method; ask.connectTimeout = 5000; ask.readTimeout = 10_000
        if (key.isEmpty()) ask.setRequestProperty("Origin", url) else ask.setRequestProperty("Authorization", "Bearer $key")
        if (body != null) {
            ask.doOutput = true; ask.setRequestProperty("Content-Type", "application/json")
            ask.outputStream.use { it.write(JSONObject(body.mapValues { (_, v) -> if (v is List<*>) JSONArray(v) else v }).toString().toByteArray()) }
        }
        check(ask.responseCode < 400) { "$method $path: ${ask.responseCode} ${ask.errorStream?.bufferedReader()?.readText()?.take(300)}" }
        return ask.inputStream.bufferedReader().readText().let { if (it.startsWith("{")) JSONObject(it) else JSONObject() }
    }
    fun state(duck: String = "") = State(call(path = "state" + if (duck.isEmpty()) "" else "?duck=$duck"))
    fun stop(release: Boolean = false) = call("POST", "control/stop", mapOf("ducks" to emptyList<String>(), "source" to "button", "release" to release))

    class State(private val all: JSONObject) {
        fun at(path: String): Any? = path.split(".").fold(all as Any?) { now, key -> (now as? JSONObject)?.opt(key).takeIf { it != JSONObject.NULL } }
        fun bool(path: String) = at(path) == true
        fun text(path: String) = at(path) as? String ?: ""
        fun numbers(path: String): List<Double> = (at(path) as? JSONArray)?.let { a -> List(a.length()) { a.optDouble(it, 0.0) } } ?: emptyList()
        fun number(path: String): Double? = (at(path) as? Number)?.toDouble()
        /** How far the head is turned at most, in degrees. */
        val looksAside get() = Math.toDegrees(numbers("head").maxOfOrNull { kotlin.math.abs(it) } ?: 0.0)
        val driving get() = bool("control.driving")
    }
}

/** What the dashboard says about a duck while fingers move. `after` is in seconds. */
class Look(val after: Double, val driving: Boolean, val applied: List<Double>)
class Watcher(private val server: Server) {
    private val looks = mutableListOf<Look>()
    private val from = SystemClock.elapsedRealtime()
    @Volatile private var on = true
    private val job = thread {
        while (on) {
            runCatching { server.state() }.getOrNull()?.let { synchronized(looks) { looks += Look((SystemClock.elapsedRealtime() - from) / 1000.0, it.driving, it.numbers("move.applied")) } }
            Thread.sleep(40)
        }
    }
    val now get() = (SystemClock.elapsedRealtime() - from) / 1000.0
    /** How often it was seen driving so far. */
    val drove get() = synchronized(looks) { looks.count { it.driving } }
    val drives get() = synchronized(looks) { looks.lastOrNull()?.driving ?: false }
    fun stop(): List<Look> { on = false; job.join(12_000); return synchronized(looks) { looks.toList() } }
}
val List<Look>.drove get() = filter { it.driving && it.applied.size > 2 }
/** When it was last seen driving. */
val List<Look>.ended get() = lastOrNull { it.driving }?.after ?: 0.0
val List<Look>.story get() = joinToString("\n") { "%.2f %s %s".format(it.after, if (it.driving) "drives" else "-", it.applied.joinToString(" ") { v -> "%.2f".format(v) }) }

/** Waits until something is true, on the screen or on the dashboard. */
fun eventually(what: String, within: Double = 8.0, ok: () -> Boolean) {
    val end = SystemClock.elapsedRealtime() + (within * 1000).toLong()
    while (SystemClock.elapsedRealtime() < end) { if (ok()) return; Thread.sleep(60) }
    fail("Never happened: $what")
}
