package technology.tiny.quack.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round

/** One recorded run with everything a person looks at: ten samples a second, and what was asked and done. */
data class RunDetail(
    val run: Run,
    /** The camera at its own frame rate and the duck's microphone, when they were recorded. */
    val video: Media?,
    val sound: Media?,
    val samples: List<RunSample>,
    val steps: List<RunStep>,
    val charts: List<RunChart>,
) {
    /** `start` is the second of the run at which it begins. */
    data class Media(val frames: Int?, val fps: Double?, val seconds: Double?, val heard: Double?, val start: Double?) {
        companion object : Reads<Media> {
            override fun read(json: JSON): Media? =
                if (json.fields == null) null else Media(json["frames"].int, json["fps"].double, json["seconds"].double, json["heard_s"].double, json["start_t"].double)
        }
    }
    val seconds: Double = maxOf(samples.lastOrNull()?.t ?: 0.0, run.seconds)

    /** The last sample at or before a moment. */
    fun sample(at: Double): RunSample? {
        if (samples.isEmpty()) return null
        var low = 0; var high = samples.size - 1
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (samples[middle].t <= at) low = middle else high = middle - 1
        }
        return samples[low]
    }
    /** The step under way at a moment. */
    fun step(at: Double): RunStep? = steps.lastOrNull { it.t <= at + 0.001 }
    /** The duck as it was at a moment, for the 3D twin. */
    fun duck(at: Double, name: String = "", color: Shell = Shell.cream): Duck {
        val live = sample(at)?.let { s ->
            Live(
                online = true, policy = s.policy, joints = s.joints, targets = s.targets, head = s.head, simPose = s.pose, simBody = s.body, simRoom = s.room,
                games = s.games.mapNotNull { one -> GameName.entries.firstOrNull { it.name == one } }, t = s.t,
            )
        }
        return Duck(About(run.duck, name.ifEmpty { run.duck }, color, if (run.mode == "sim") Mode.sim else Mode.robot), live ?: Live())
    }

    companion object : Reads<RunDetail> {
        override fun read(json: JSON): RunDetail? {
            val footage = json["run"]["footage"]
            val samples = json["frames"].list(RunSample) ?: emptyList()
            return RunDetail(
                json["run"].read(Run) ?: return null, footage["video"].read(Media), footage["audio"].read(Media),
                samples, RunStep.list(json["events"].list(RunEvent) ?: emptyList()), RunChart.all(samples),
            )
        }
    }
}

/** A tenth of a second of a run. Only what the app shows: the dashboard keeps much more. */
data class RunSample(
    val t: Double,
    val policy: String? = null,
    val effect: String? = null,
    val joints: List<Double>? = null,
    val targets: List<Double>? = null,
    val head: List<Double>? = null,
    val pose: List<Double>? = null,
    val room: List<Double>? = null,
    val body: List<Double?>? = null,
    val asked: List<Double> = emptyList(),
    val applied: List<Double> = emptyList(),
    val limits: List<String> = emptyList(),
    val fallen: Boolean = false,
    val held: Boolean = false,
    val games: List<String> = emptyList(),
    val sees: List<String> = emptyList(),
    val battery: Double? = null,
    /** All motors together, in ampere. */
    val current: Double? = null,
    /** The nearest thing the depth sensor saw, in metres. */
    val nearest: Double? = null,
    /** The number of the camera picture taken then. */
    val image: Int? = null,
) {
    companion object : Reads<RunSample> {
        override fun read(json: JSON): RunSample? = if (json.fields == null) null else RunSample(
            t = json["t"].double ?: 0.0, policy = json["policy"].string, effect = json["effect"].string,
            joints = json["joints"].doubles, targets = json["targets"].doubles, head = json["head"].doubles,
            // A real duck has no place in a room; its own odometry says where it went from where it started.
            pose = json["pose"].doubles ?: json["odom"].let { o -> o["position"].doubles?.takeIf { it.size >= 2 }?.let { listOf(it[0], it[1], o["yaw"].double ?: 0.0) } },
            room = json["room"].doubles, body = json["body"].gaps,
            asked = json["requested"].doubles ?: emptyList(), applied = json["applied"].doubles ?: emptyList(), limits = json["limited_by"].strings ?: emptyList(),
            fallen = json["safety"]["fallen"].bool ?: false, held = json["safety"]["picked_up"].bool ?: false,
            games = json["games"].strings ?: emptyList(), sees = json["detections"].array.orEmpty().mapNotNull { it["label"].string },
            battery = json["battery"].double, current = json["currents_ma"].doubles?.sumOf { abs(it) }?.div(1000),
            nearest = json["depth"]["mm"].gaps?.filterNotNull()?.filter { it > 0 }?.minOrNull()?.div(1000), image = json["image"].int,
        )
    }
}

/** Something that was asked of the duck, or done to it, as the dashboard recorded it. */
data class RunEvent(
    val t: Double,
    val action: String,
    val tool: String = "",
    val call: String = "",
    val thought: String = "",
    val reasoning: String = "",
    val result: String = "",
    val args: JSON = JSON.Null,
    val step: Int? = null,
    val ok: Boolean? = null,
) {
    companion object : Reads<RunEvent> {
        override fun read(json: JSON): RunEvent? = if (json.fields == null) null else RunEvent(
            json["t"].double ?: 0.0, json["action"].string ?: "", json["tool"].string ?: "", json["call"].string ?: "", json["thought"].string ?: "",
            json["reasoning"].string ?: "", json["result"].string ?: "", json["args"], json["step"].int, json["ok"].bool,
        )
    }
}

/** A line of a run's story. Driving sends ten commands a second; here they are one line from start to end. */
data class RunStep(
    val id: Int,
    val t: Double,
    val end: Double,
    val action: String,
    val tool: String,
    val text: String,
    /** How many commands this line stands for. */
    val count: Int,
    /** A part of the combo above it. */
    val isPart: Boolean,
    /** What the agent said and reasoned before it. */
    val thought: String,
    val reasoning: String,
    /** What the agent's tool answered. */
    val result: String = "",
    val ok: Boolean? = null,
) {
    val seconds: Double get() = end - t

    companion object {
        private val streams = setOf("drive", "head", "aim", "pose", "mouth")

        fun list(events: List<RunEvent>): List<RunStep> {
            val steps = mutableListOf<RunStep>(); val calls = mutableMapOf<String, Int>()
            var twist = listOf(0.0, 0.0, 0.0)
            for (e in events) {
                if (e.action == "tool_result") {
                    calls[e.call]?.let { steps[it] = steps[it].copy(result = e.result, ok = e.ok) }
                    continue
                }
                val isPart = e.step != null
                val last = steps.lastOrNull()
                if (last != null && e.action in streams && last.action == e.action && last.isPart == isPart && last.tool == e.tool && e.t - last.end < 1 && e.thought.isEmpty()) {
                    if (e.action == "drive") twist = twist.zip(axes(e.args), Double::plus)
                    steps[steps.lastIndex] = last.copy(count = last.count + 1, end = e.t, text = if (e.action == "drive") walk(twist) else words(e))
                    continue
                }
                if (e.action == "drive") twist = axes(e.args)
                if (e.action == "release" && last?.action == "drive") { steps[steps.lastIndex] = last.copy(end = maxOf(last.end, e.t)); continue }
                if (e.call.isNotEmpty() && e.call !in calls) calls[e.call] = steps.size
                steps += RunStep(steps.size, e.t, e.t, e.action, e.tool, words(e), 1, isPart, e.thought, e.reasoning)
            }
            return steps
        }
        internal fun axes(args: JSON): List<Double> = listOf("x", "y", "turn").map { args[it].double ?: 0.0 }
        internal fun walk(v: List<Double>): String {
            val most = v.maxOf { abs(it) }
            if (most <= 0) return "Stand still"
            // A little sideways or turn beside a clear direction is not worth a word.
            fun part(x: Double, more: String, less: String) = if (abs(x) <= most * 0.3) null else if (x > 0) more else less
            return listOfNotNull(
                part(v[0], "walk forward", "walk backward"), part(v[1], "step left", "step right"), part(v[2], "turn left", "turn right"),
            ).joinToString(", ").titled
        }
        internal fun words(e: RunEvent): String {
            val a = e.args; val name = CareWords.spoken(a["name"].string ?: ""); val off = a["on"].bool == false
            fun degrees(vararg keys: String) = keys.mapNotNull { k -> a[k].double?.takeIf { it != 0.0 }?.let { "$k ${near(it)}°" } }.joinToString(", ")
            fun percent() = "${near((a["level"].double ?: 0.0) * 100)}%"
            return when (e.action) {
                "drive" -> walk(axes(a))
                "combo" -> a["steps"].array?.mapNotNull { it.string }?.joinToString(", ")?.let(CareWords::spoken) ?: "Combo"
                "head" -> degrees("yaw", "pitch", "roll", "neck").let { if (it.isEmpty()) "Look ahead" else "Look: $it" }
                "aim" -> "Look at a point in the picture"
                "pose" -> {
                    val height = near(a["height"].double ?: 0.0)
                    "Body: " + listOf(if (height == 0) "" else "height $height mm", degrees("roll", "pitch")).filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { "upright" }
                }
                "mouth" -> "Beak ${percent()} open"
                "volume" -> "Volume ${percent()}"
                "light" -> if (off) "Light off" else "Light ${name.lowercase()}".trim()
                "play" -> if (off) "End the game" else "Play: ${name.lowercase()}"
                "sound" -> if (off) "Sound ends" else "Sound: ${name.lowercase()}"
                "seat" -> name.ifEmpty { "Sit or stand" }
                "photo" -> "Take a photo"
                "stop" -> "Stop"
                "end_game" -> "The game ended"
                "release" -> "Let go"
                "continue" -> "Goes on from the run before"
                "combo_failed" -> "The combo did not finish"
                else -> name.ifEmpty { CareWords.spoken(e.action) }
            }
        }
    }
}

/** A measurement over a run, thinned out so that a chart draws quickly without losing its peaks. */
data class RunChart(val title: String, val unit: String, val lines: List<Line>) {
    data class Point(val t: Double, val value: Double)
    data class Line(val name: String, val points: List<Point>)

    val id: String get() = title
    val scale: Scale get() = Scale(lines.flatMap { line -> line.points.map { it.value } })

    /** Round numbers around everything that was measured, for the lines behind the chart. */
    class Scale(values: List<Double>) {
        val ticks: List<Double>
        init {
            val least = values.minOrNull() ?: 0.0; val most = values.maxOrNull() ?: 1.0
            // A line that never moves still needs some room above and below.
            val room = if (most - least > 1e-9) 0.0 else maxOf(1.0, abs(least) * 0.1)
            ticks = ticks(least - room, most + room, 3)
        }
        /** Where a value stands between the lowest line and the highest one, from 0 to 1. */
        fun part(value: Double): Double = (value - ticks.first()) / (ticks.last() - ticks.first())

        companion object {
            /** Steps of 1, 2 or 5 that reach from below `from` to above `to`, about `count` of them. */
            fun ticks(from: Double, to: Double, count: Int): List<Double> {
                val rough = (to - from) / count
                if (!rough.isFinite() || rough <= 0) return listOf(from, from + 1)
                val ten = 10.0.pow(floor(log10(rough)))
                val step = ten * (listOf(1.0, 2.0, 5.0).firstOrNull { rough / ten <= it } ?: 10.0)
                // Times a whole number, then rounded: three steps of 0.1 are 0.3 and not a hair more.
                return (floor(from / step + 1e-9).toLong()..ceil(to / step - 1e-9).toLong()).map { round(it * step * 1e9) / 1e9 }
            }
        }
    }
    fun value(line: Line, at: Double): Double? = (line.points.lastOrNull { it.t <= at + 0.001 } ?: line.points.firstOrNull())?.value

    companion object {
        internal const val most = 240
        internal fun all(samples: List<RunSample>): List<RunChart> {
            fun line(name: String, value: (RunSample) -> Double?) = Line(name, thin(samples.mapNotNull { s -> value(s)?.let { Point(s.t, it) } }))
            val degrees = 180 / PI
            val charts = listOf(
                RunChart("Speed", "m/s", listOf(line("Forward") { it.applied.getOrNull(0) }, line("To the left") { it.applied.getOrNull(1) })),
                RunChart("Turning", "°/s", listOf(line("Left") { it.applied.getOrNull(2)?.times(degrees) })),
                RunChart("Head", "°", listOf(line("To the left") { it.head?.getOrNull(2)?.times(degrees) }, line("Down") { it.head?.getOrNull(1)?.times(degrees) })),
                RunChart("Nearest thing", "m", listOf(line("Distance") { it.nearest })),
                RunChart("Motor current", "A", listOf(line("All motors") { it.current })),
            )
            // A flat line at nothing says less than no chart.
            return charts.filter { chart -> chart.lines.any { line -> line.points.size > 1 && line.points.any { abs(it.value) > 0.001 } } }
        }
        /** Keeps the lowest and highest value of each stretch. */
        internal fun thin(points: List<Point>): List<Point> {
            if (points.size <= most) return points
            return points.chunked(ceil(points.size / (most / 2.0)).toInt()).flatMap { part ->
                val low = part.minBy { it.value }; val high = part.maxBy { it.value }
                if (low == high) listOf(low) else if (low.t < high.t) listOf(low, high) else listOf(high, low)
            }
        }
    }
}
