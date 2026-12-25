package technology.tiny.quack.kit

import java.io.ByteArrayOutputStream
import java.util.Collections
import kotlin.math.floor
import kotlin.math.max

// The dashboard ends a run after a second of rest, and starts a new one after two minutes.
private const val TAIL = 1.0
private const val SEGMENT = 120.0
/** Samples enough for an evening, and little for the phone's memory. */
private const val MOST = 9_000

// Recording a run

private val restarts = setOf("move", "seat", "express", "play")
/** Keeps a command that a duck accepted. */
internal fun DemoWorld.record(d: DemoDuck, cmd: DemoCommand, title: String, show: DemoShow?) {
    val args = cmd.args
    if (!runSettings.enabled || args == null) return
    val turn = show?.turn ?: asking
    val source = turn?.source ?: "manual"
    val old = captures[d.id]
    if (old != null && (old.run.source != source || old.turn !== turn || turn == null && (cmd.action == "combo" || show == null && cmd.action in restarts))) endRun(d, "next")
    val capture = captures[d.id] ?: beginRun(d, source, turn?.group ?: random.key("group"), turn?.prompt.orEmpty().ifEmpty { title }, title, turn)
    val more = mutableMapOf<String, Any?>("args" to args)
    if (cmd.action == "drive") more["twist"] = readings(d.twist.x, d.twist.y, d.twist.turn)
    if (show != null && cmd.action != "combo") more["step"] = show.at
    if (cmd.action == "move") d.moves.firstOrNull { it.move.name == cmd.name }?.move?.source?.takeIf { it.isNotEmpty() }?.let { more["policy_source"] = it }
    if (turn != null && turn.tool.isNotEmpty()) {
        capture.calls += turn.call
        more["tool"] = "duck_" + turn.tool
        more["call"] = turn.call
        if (turn.said.isNotEmpty()) { more["thought"] = turn.said.joinToString("\n\n"); turn.said = emptyList() }
        if (turn.reasoned.isNotEmpty()) { more["reasoning"] = turn.reasoned.joinToString("\n\n"); turn.reasoned = emptyList() }
    }
    event(d, cmd.action, *more.toList().toTypedArray())
}
internal fun DemoWorld.event(d: DemoDuck, action: String, vararg more: Pair<String, Any?>) {
    val c = captures[d.id] ?: return
    c.last = now
    c.run.events += json("t" to reading(now - c.began), "action" to action, *more)
}
/** How an agent's tool ended, beside the commands it gave. */
internal fun DemoWorld.toolEnded(turn: DemoTurn, good: Boolean, text: String) {
    for (d in ducks) if (captures[d.id]?.calls?.remove(turn.call) == true) event(d, "tool_result", "call" to turn.call, "ok" to good, "result" to text)
    turn.tool = ""
    turn.call = ""
}
/** What the agent answered in the end belongs to every run of its turn. */
internal fun DemoWorld.answered(turn: DemoTurn, reply: String) {
    for (c in captures.values) if (c.turn === turn) c.run.reply = reply
    for (run in runs) if (run.group == turn.group) run.reply = reply
}
private fun DemoWorld.beginRun(d: DemoDuck, source: String, group: String, task: String, title: String, turn: DemoTurn?): DemoCapture {
    val run = DemoRun(random.key("run"), group, d.id, d.mode, source, task, title, turn?.model ?: "", turn?.prompt ?: "", clock.wall)
    val capture = DemoCapture(run, turn, now)
    captures[d.id] = capture
    sample(d, capture)
    return capture
}
internal fun DemoWorld.endRun(d: DemoDuck, why: String) {
    val c = captures.remove(d.id) ?: return
    c.run.status = why
    runs = listOf(c.run) + runs
    while (runs.size > 1 && runs.sumOf { it.samples.size } > MOST) runs = runs.dropLast(1)
}
/** Ten samples a second of every duck that does something, and fifteen of one that is being recorded by hand. */
internal fun DemoWorld.recordAll() {
    for (d in ducks) {
        val byHand = d.id in takes.under
        if (byHand) takeSample(d)
        if (byHand && d.id !in captures && runSettings.enabled && d.online) beginRun(d, "recording", random.key("group"), "Recording", "Recording", null)
        val c = captures[d.id] ?: continue
        if (now < c.due) continue
        if (!d.online) { endRun(d, "offline"); continue }
        if (now - c.began >= SEGMENT) {
            endRun(d, "continued")
            beginRun(d, c.run.source, c.run.group, c.run.task, c.run.title, c.turn).run.prompt = c.run.prompt
            event(d, "continue")
            continue
        }
        sample(d, c)
        if (d.id in takes.under || d.control.driver != null || d.control.show != null || d.control.effect != null || d.games.isNotEmpty() || d.playing != null) c.last = now
        else if (now - c.last >= TAIL) endRun(d, "idle")
    }
}
private val copied = listOf("policy", "joints", "head", "loop", "safety", "games", "stance", "locomotion", "targets", "velocities", "currents_ma")
private fun DemoWorld.sample(d: DemoDuck, c: DemoCapture) {
    val live = liveJSON(d, null, detailed = true)
    val more = sensor("diagnostics", d, now - began)
    val t = now - c.began
    val n = c.run.samples.size
    val route = d.control.show?.route.orEmpty()
    val one = json(
        "i" to n, "t" to reading(t), "state_age" to 0.02, "robot_time" to live["t"], "effect" to live["control"]["effect"], "pose" to live["sim_pose"], "body" to live["sim_body"], "room" to live["sim_room"],
        "odom" to more["odom"], "imu" to more["imu"], "head_imu" to null, "map_pose" to readings(d.x, d.y, d.yaw), "map_lost" to null, "depth" to depthJSON(d),
        "route" to if (route.isEmpty()) null else route.map { readings(it.x, it.y) }, "sensor_frames" to more["frames"], "hearing" to if (d.isReal) json("noises" to 0, "voices" to 0) else null,
        "impact_guard" to if (d.isReal) Collections.nCopies(15, 0) else null, "requested" to live["move"]["requested"], "applied" to live["move"]["applied"], "limited_by" to live["move"]["limited_by"], "detections" to live["sees"],
        "step" to d.control.show?.at, "api_version" to 79, "battery" to live["health"]["battery"]["percent"], "image" to if (d.isReal) n else null, "image_t" to if (d.isReal) reading(t) else null, "apriltags" to null, "found" to null, "talking" to 0,
    ).with(copied.associateWith { live[it] })
    if (d.isReal) c.run.shots[n] = shot(d)
    c.run.samples += one.line.encodeToByteArray()
    c.run.times += t
    c.due += 0.1
}

// The list

internal suspend fun DemoWorld.runsAnswer(r: DemoRequest): DemoAnswer {
    remember()
    val key = r.path.getOrElse(1) { "" }
    fun fits(run: DemoRun) = listOf("duck" to run.duck, "outcome" to run.outcome, "id" to run.id).all { (name, own) -> r.query[name].orEmpty().let { it.isEmpty() || it == own } }
    fun invalid() = DemoRefused("Invalid request", 422)
    val run by lazy { runs.firstOrNull { it.id == key } ?: throw DemoRefused("Run unavailable", 404) }
    return when {
        r.method == "GET" && key.isEmpty() -> {
            val offset = (r.query["offset"] ?: "0").toIntOrNull()?.takeIf { it >= 0 } ?: throw invalid()
            val found = runs.filter(::fits)
            DemoAnswer(
                json(
                    "count" to found.size, "frames" to found.sumOf { it.samples.size }, "images" to found.sumOf { it.shots.size }, "runs" to found.drop(offset).take(20).map { it.row.with("picture" to it.picture) },
                    "bytes" to runs.sumOf { it.bytes }, "free" to 64e9, "ducks" to runs.map { it.duck }.distinct().sorted(), "can_sync" to false,
                    "enabled" to runSettings.enabled, "camera" to runSettings.camera, "audio" to runSettings.audio, "text" to runSettings.text, "error" to "", "active" to captures.keys.sorted(),
                ),
            )
        }
        r.path == listOf("runs", "settings") && r.method == "POST" -> {
            fun switch(name: String) = r.body[name].bool ?: throw invalid()
            if (r.body.fields?.size != 4) throw invalid()
            runSettings = DemoRunSettings(switch("enabled"), switch("camera"), switch("audio"), switch("text"))
            if (!runSettings.enabled) for (d in ducks) endRun(d, "paused")
            DemoAnswer(json("ok" to true))
        }
        r.path == listOf("runs", "hub") && r.method == "GET" -> DemoAnswer(json("repo" to "", "total" to 0, "checked" to 0, "changed" to 0, "running" to false, "error" to ""))
        r.path == listOf("runs", "hub") && r.method == "POST" -> throw DemoRefused("The demo flock shares nothing on Hugging Face", 403)
        r.path == listOf("runs", "export") && r.method == "GET" -> {
            val found = runs.filter(::fits)
            if (found.isEmpty()) throw DemoRefused(if (r.query["id"].isNullOrEmpty()) "No runs to export" else "Run unavailable", 404)
            fun lines(all: List<ByteArray>) = ByteArrayOutputStream().also { out -> for (one in all) { out.write(one); out.write('\n'.code) } }.toByteArray()
            DemoAnswer(
                DemoZip.pack(
                    found.flatMap {
                        listOf(
                            "episodes/${it.id}/run.json" to it.detail.line.encodeToByteArray(), "episodes/${it.id}/frames.jsonl" to lines(it.samples),
                            "episodes/${it.id}/events.jsonl" to lines(it.story.map { event -> event.line.encodeToByteArray() }),
                        )
                    },
                ),
            )
        }
        r.path.size == 2 && r.method == "GET" -> DemoAnswer(run.whole)
        r.path.size == 2 && r.method == "POST" -> {
            val task = r.body["task"].string?.takeIf { it.isNotEmpty() } ?: throw invalid()
            val outcome = r.body["outcome"].string?.takeIf { it in DemoRun.outcomes } ?: throw invalid()
            val note = r.body["note"].string ?: throw invalid()
            if (task.isBlank()) throw DemoRefused("Enter a task", 422)
            run.task = task.trim()
            run.outcome = outcome
            run.note = note.trim()
            DemoAnswer(run.detail)
        }
        r.path.size == 2 && r.method == "DELETE" -> { runs = runs - run; DemoAnswer(json("ok" to true)) }
        r.path.size == 4 && r.method == "GET" && r.path[2] == "camera" -> DemoAnswer(draw(run.shots[r.path[3].toIntOrNull()] ?: throw DemoRefused("Frame unavailable", 404), 480))
        r.path.size == 3 && r.method == "GET" && (r.path[2] == "video" || r.path[2] == "sound") -> { run; throw DemoRefused("Nothing recorded", 404) }
        else -> throw DemoRefused("Not Found", 404)
    }
}

// Recordings by hand

internal suspend fun DemoWorld.takesAnswer(r: DemoRequest): DemoAnswer {
    remember()
    val d = need(r.query["duck"] ?: "")
    val key = r.path.getOrElse(1) { "" }
    val saved = takes.saved[d.id].orEmpty()
    val take by lazy { saved.firstOrNull { it.id == key } ?: throw DemoRefused("That recording is gone", 404) }
    when {
        r.method == "GET" && key.isEmpty() -> Unit
        r.method == "POST" && key.isEmpty() -> {
            if (d.id in takes.under) throw DemoRefused("Already recording")
            if (!d.online) throw DemoRefused("Nothing to record while the duck is offline")
            takes.under[d.id] = DemoTakes.Under(now, floor(clock.wall))
            note("operator", "record", "Started a recording", d)
        }
        r.method == "POST" && key == "stop" -> { if (d.id !in takes.under) throw DemoRefused("Not recording"); endTake(d) }
        r.method == "GET" -> return DemoAnswer(DemoRun.parts("{\"name\":${JSON.of(take.name).line},\"ts\":${take.ts.toLong()},\"frames\":[", take.samples, "]}"))
        r.method == "DELETE" -> takes.saved[d.id] = saved - take
        else -> throw DemoRefused("Not Found", 404)
    }
    return DemoAnswer(json("takes" to takes.saved[d.id].orEmpty().map { json("id" to it.id, "ts" to it.ts, "seconds" to it.seconds) }))
}
private fun DemoWorld.takeSample(d: DemoDuck) {
    val take = takes.under[d.id] ?: return
    if (now - take.since >= 600) return endTake(d)
    if (!d.online) return
    val live = liveJSON(d, null, detailed = false)
    val more = sensor("diagnostics", d, now - began)
    take.samples += json(
        "t" to ((now - take.since) * 100).rounded() / 100, "joints" to live["joints"], "pose" to live["sim_pose"], "body" to live["sim_body"], "policy" to live["policy"], "effect" to live["control"]["effect"],
        "move" to live["move"]["applied"], "battery" to live["health"]["battery"]["percent"], "odom" to more["odom"], "imu" to more["imu"], "map_pose" to readings(d.x, d.y, d.yaw),
    ).line.encodeToByteArray()
}
internal fun DemoWorld.endTake(d: DemoDuck) {
    val take = takes.under.remove(d.id)?.takeIf { it.samples.isNotEmpty() } ?: return
    val seconds = max(1.0, (now - take.since).rounded())
    takes.saved[d.id] = listOf(DemoTakes.Take("${take.ts.toLong()}-${seconds.toLong()}", take.ts, seconds, d.name, take.samples)) + takes.saved[d.id].orEmpty()
    note("operator", "record", "Saved a recording of ${seconds.toLong()} seconds", d)
}
