package technology.tiny.quack.kit

import java.io.File
import java.time.Instant
import kotlin.math.floor
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** A telemetry recording: up to ten minutes of how a duck moved. */
data class Take(val id: String, val ts: Double, val seconds: Double) {
    val date: Instant get() = instant(ts)

    data class Frame(
        val t: Double,
        val joints: List<Double>? = null,
        val pose: List<Double>? = null,
        val mapPose: List<Double>? = null,
        val body: List<Double?>? = null,
        val policy: String? = null,
        val effect: String? = null,
        val move: List<Double>? = null,
        val battery: Double? = null,
    ) {
        /** Where it was: on its map, or in the pretend room of a simulated duck. */
        val spot: MapSpot? get() = (mapPose ?: pose)?.takeIf { it.size >= 2 }?.let { MapSpot(it[0], it[1]) }
        val heading: Double? get() = (mapPose ?: pose)?.getOrNull(2)
    }
    companion object : Reads<Take> {
        override fun read(json: JSON): Take? = Take(json["id"].string ?: return null, json["ts"].double ?: return null, json["seconds"].double ?: return null)
    }
}

/** An opened recording. */
data class Replay(val take: Take, val frames: List<Take.Frame>) {
    val length: Double get() = frames.lastOrNull()?.t ?: 0.0

    /** The frame shown at a time: the last one that began by then. */
    fun frame(at: Double): Take.Frame? {
        if (frames.isEmpty()) return null
        var low = 0; var high = frames.lastIndex
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (frames[middle].t <= at) low = middle else high = middle - 1
        }
        return frames[low]
    }
    /** The duck as it was then, for the view that shows it as it is now. */
    fun duck(about: About, at: Double): Duck {
        val f = frame(at) ?: return Duck(about, Live(online = true))
        return Duck(about, Live(online = true, joints = f.joints, simPose = f.pose, simBody = f.body, policy = f.policy))
    }
    /** Metres walked. Small trembling while it stands does not count. */
    val walked: Double by lazy {
        var total = 0.0
        var last: MapSpot? = null
        for (spot in frames.mapNotNull { it.spot }) {
            val from = last
            if (from == null) { last = spot; continue }
            val far = from.distance(spot)
            if (far >= 0.03) { total += far; last = spot }
        }
        total
    }
    data class Chapter(val start: Double, val seconds: Double, val name: String)
    /** What it did, one after another: each stretch with the same move or way of walking. */
    fun chapters(names: (String) -> String = { it.titled }): List<Chapter> {
        val found = mutableListOf<Chapter>()
        for (f in frames) {
            val name = names(f.effect ?: f.policy ?: continue)
            if (found.lastOrNull()?.name != name) found += Chapter(f.t, 0.0, name)
            found[found.lastIndex] = found.last().let { it.copy(seconds = f.t - it.start) }
        }
        return found.filter { it.seconds >= 0.25 }
    }

    companion object {
        /** "1:15" */
        fun clock(seconds: Double): String { val s = near(floor(max(0.0, seconds))); return "${s / 60}:${(s % 60).toString().padStart(2, '0')}" }

        // Ten minutes are nine thousand frames, each with readings the app does not show. Reading them as loose JSON would
        // take a good part of a small phone's memory, so only the wanted ones are kept.
        @Serializable private class Lines(val frames: List<Line>)
        @Serializable private class Line(
            val t: Double, val joints: JsonElement = JsonNull, val pose: JsonElement = JsonNull, @SerialName("map_pose") val mapPose: JsonElement = JsonNull,
            val body: JsonElement = JsonNull, val policy: JsonElement = JsonNull, val effect: JsonElement = JsonNull, val move: JsonElement = JsonNull,
            val battery: JsonElement = JsonNull,
        )
        private val lenient = Json { ignoreUnknownKeys = true }
        private val JsonElement.text: String? get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        private val JsonElement.number: Double? get() = (this as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
        private val JsonElement.gaps: List<Double?>? get() = (this as? JsonArray)?.map { if (it is JsonNull) null else it.number ?: return null }
        private val JsonElement.numbers: List<Double>? get() = gaps?.map { it ?: return null }

        /** Takes its time: call it away from the main thread. */
        internal fun frames(raw: String): List<Take.Frame> = try {
            lenient.decodeFromString<Lines>(raw).frames.map { l ->
                Take.Frame(l.t, l.joints.numbers, l.pose.numbers, l.mapPose.numbers, l.body.gaps, l.policy.text, l.effect.text, l.move.numbers, l.battery.number)
            }
        } catch (_: IllegalArgumentException) { throw QuackError.Unreadable }
    }
}

private val takes = Reads { it["takes"].list(Take) }
suspend fun API.takes(duck: String): List<Take> = get("/api/recordings", takes, mapOf("duck" to duck))
/** Starts or ends a recording and returns the list as it is then. */
suspend fun API.takes(duck: String, record: Boolean): List<Take> =
    call("POST", if (record) "/api/recordings" else "/api/recordings/stop", takes, query = mapOf("duck" to duck), timeout = 30.0)
suspend fun API.delete(take: String, duck: String): List<Take> = call("DELETE", "/api/recordings/$take", takes, query = mapOf("duck" to duck))
suspend fun API.replay(take: Take, duck: String): Replay {
    val raw = data("/api/recordings/${take.id}", mapOf("duck" to duck), timeout = 60.0)
    return withContext(Dispatchers.Default) { Replay(take, Replay.frames(raw.decodeToString())) }
}
/** The recording as a file in `folder`, to share or keep. */
suspend fun API.takeFile(take: Take, duck: String, folder: File): File {
    val raw = data("/api/recordings/${take.id}", mapOf("duck" to duck), timeout = 60.0)
    return withContext(Dispatchers.IO) {
        folder.mkdirs()
        // Both names come from the dashboard, and neither may lead out of the folder.
        File(folder, "$duck-${take.id}.json".replace(Regex("[^A-Za-z0-9._-]"), "_")).apply { writeBytes(raw) }
    }
}
