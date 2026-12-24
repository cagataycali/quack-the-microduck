package technology.tiny.quack.kit

import java.io.ByteArrayOutputStream
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Who asked, and through what, while an agent or a person at a distance makes a duck do something. */
internal class DemoTurn(
    /** "chat", "voice", "thinker", "telegram", or "manual" for a hand on the controls. */
    val source: String,
    val model: String = "",
    val prompt: String = "",
    val group: String,
) {
    /** What it said and reasoned since its last command. The next command carries it. */
    var said = listOf<String>()
    var reasoned = listOf<String>()
    /** The tool that acts right now. */
    var tool = ""
    var call = ""
}

/**
 * A recorded run: ten samples a second and everything that was asked. Samples are kept as the text they are sent as,
 * which takes a tenth of the memory.
 */
internal class DemoRun(
    val id: String, val group: String, val duck: String, val mode: Mode, var source: String, var task: String, val title: String,
    val model: String, var prompt: String, var ts: Double,
) {
    var reply = ""
    var status = "active"
    var outcome = "unrated"
    var note = ""
    val samples = ArrayList<ByteArray>()
    val times = ArrayList<Double>()
    val shots = HashMap<Int, DemoShot>()
    val events = ArrayList<JSON>()

    val bytes: Long get() = samples.sumOf { it.size.toLong() }
    /** The picture to know it by: from its middle, or else the first there is. */
    val picture get() = shots.keys.filter { it >= samples.size / 2 }.minOrNull() ?: shots.keys.minOrNull()
    val row: JSON
        get() = json(
            "id" to id, "group_id" to group, "duck" to duck, "mode" to mode, "source" to source, "ts" to ts, "task" to task, "model" to model,
            "reply" to reply, "status" to status, "frames" to samples.size, "images" to shots.size, "seconds" to reading(times.lastOrNull() ?: 0.0), "outcome" to outcome,
            "note" to note, "title" to title, "prompt" to prompt, "footage" to "{}",
        )
    val detail: JSON
        get() {
            val real = mode == Mode.robot
            return row.with(
                "footage" to json(),
                "setup" to json(
                    "camera" to if (real) json("width" to 640, "height" to 480, "rotate" to 0) else json(), "model" to json("trunk_height_m" to 0.2, "tof_beams" to beams),
                    "depth" to if (real) json("rows" to 8, "cols" to 8) else null, "head_imu" to null,
                ),
            )
        }
    /** Every event with the number of the sample it belongs to. */
    val story: List<JSON> get() = events.map { e -> e.with("frame_index" to max(0, times.indexOfLast { it <= (e["t"].double ?: 0.0) })) }
    val whole: ByteArray get() = parts("{\"run\":${detail.line},\"frames\":[", samples, "],\"events\":${JSON.of(story).line}}")

    companion object {
        val outcomes = setOf("unrated", "success", "partial", "failure")
        /** The way each of the depth sensor's 64 zones looks. */
        private val beams = JSON.of(
            (0..63).map { n ->
                val down = ((n / 8 + 0.5) / 8 - 0.5) * DemoMap.VIEW
                val side = -((n % 8 + 0.5) / 8 - 0.5) * DemoMap.VIEW
                readings(cos(down) * cos(side), cos(down) * sin(side), -sin(down))
            },
        )
        /** A long answer put together from samples that are text already. */
        fun parts(start: String, samples: List<ByteArray>, end: String): ByteArray {
            val out = ByteArrayOutputStream(samples.sumOf { it.size + 1 } + start.length + end.length)
            out.write(start.encodeToByteArray())
            samples.forEachIndexed { n, one -> if (n > 0) out.write(','.code); out.write(one) }
            out.write(end.encodeToByteArray())
            return out.toByteArray()
        }
    }
}

/** A run that is being recorded now. */
internal class DemoCapture(val run: DemoRun, val turn: DemoTurn?, val began: Double) {
    var last = began
    var due = began
    val calls = mutableSetOf<String>()
}
/** What may be recorded, and what a person sees of it. */
internal class DemoRunSettings(val enabled: Boolean = true, val camera: Boolean = true, val audio: Boolean = true, val text: Boolean = true)

/** Recordings that somebody makes by hand. */
internal class DemoTakes {
    class Take(val id: String, val ts: Double, val seconds: Double, val name: String, val samples: List<ByteArray>)
    /** One that goes on now: since when, on the demo's clock and on the wall's. */
    class Under(val since: Double, val ts: Double) { val samples = ArrayList<ByteArray>() }
    val under = mutableMapOf<String, Under>()
    val saved = mutableMapOf<String, List<Take>>()
}
