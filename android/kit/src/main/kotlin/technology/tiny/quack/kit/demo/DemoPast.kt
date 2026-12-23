package technology.tiny.quack.kit

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.floor
import kotlinx.coroutines.async

/** The runs and recordings of the last days. */
internal class DemoPast(val runs: List<DemoRun>, val takes: Map<String, List<DemoTakes.Take>>)

/**
 * They are acted out by the same ducks with the same rules, in a world of their own whose clock does not wait, so they look
 * like runs that really happened. Nobody asks for them at the start, so they are made on the first look at the list.
 */
internal suspend fun DemoWorld.remember() {
    if (remembered || rushed || DemoScene.fresh in scenes) return
    val job = past ?: scope.async(clock.aside) { DemoWorld(seed + 7, clock = clock, rushed = true).actOut() }.also { past = it }
    val old = job.await()
    if (remembered) return
    remembered = true
    past = null
    runs = runs + old.runs
    for ((id, all) in old.takes) takes.saved[id] = takes.saved[id].orEmpty() + all
}

private suspend fun DemoWorld.actOut(): DemoPast {
    open()
    val everyone = ducks
    val peer = DemoPeer("past", null)
    peers[peer.id] = peer
    val all = mutableListOf<DemoRun>()
    for (spec in content.json["runs"].array.orEmpty()) {
        val d = everyone.firstOrNull { it.id == spec["duck"].string } ?: continue
        ducks = listOf(d)
        runs = emptyList()
        d.x = spec["at"][0].double ?: 0.0
        d.y = spec["at"][1].double ?: 0.0
        d.yaw = spec["at"][2].double ?: 0.0
        d.battery = spec["battery"].double ?: d.battery
        val ts = clock.wall - (spec["ago"].double ?: 0.0) * 60
        val source = spec["source"].string ?: "manual"
        val take = spec["take"].bool == true
        if (d.isReal) d.control.owner = peer
        d.control.paused = false
        // A new duck needs a moment to find its feet.
        repeat(12) { nextBeat() }
        if (take) takes.under[d.id] = DemoTakes.Under(now, floor(ts))
        var turn: DemoTurn? = null
        if (source != "manual" && source != "guest") {
            turn = DemoTurn(source, spec["model"].string ?: preferences.model, spec["prompt"].string ?: "", random.key("group"))
            turn.tool = "perform"
            turn.call = random.key("call")
            turn.said = listOfNotNull(spec["thought"].string)
            turn.reasoned = listOfNotNull(spec["reasoning"].string)
        }
        spec["stop"].double?.let { stopAt = now + it }
        for (leg in spec["hand"].array.orEmpty()) {
            val until = now + (leg[3].double ?: 0.0)
            while (now < until) {
                val c = DemoCommand("drive", d.control.epoch, real, x = leg[0].double ?: 0.0, y = leg[1].double ?: 0.0, turn = leg[2].double ?: 0.0, speed = 0.25)
                try { perform(d, peer, c) } catch (_: DemoRefused) {}
                nextBeat()
            }
        }
        release(d, peer)
        spec["steps"].strings?.let { steps -> act(d, peer, steps, turn, spec["reply"].string) }
        for (n in 0..<60) { if (d.id !in captures || take) break; nextBeat() }
        stopAt = Double.POSITIVE_INFINITY
        // A recording is only that: its run would tell the same twice.
        if (take) { endTake(d); endRun(d, "idle"); continue }
        for (run in runs) {
            run.ts = ts
            run.source = source
            run.outcome = spec["outcome"].string ?: "unrated"
            run.note = spec["note"].string ?: ""
        }
        all += runs
    }
    return DemoPast(all.sortedByDescending { it.ts }, takes.saved)
}
private suspend fun DemoWorld.act(d: DemoDuck, peer: DemoPeer, steps: List<String>, turn: DemoTurn?, reply: String?) {
    var problem = ""
    try {
        asked(turn) { perform(d, peer, DemoCommand("combo", d.control.epoch, real, steps = steps), if (turn == null) "operator" else "agent") }
        d.control.show?.let { run(it, d); problem = it.problem }
    } catch (no: DemoRefused) { problem = no.text }
    if (turn == null) return
    toolEnded(turn, problem.isEmpty(), problem.ifEmpty { "Finished " + steps.joinToString() })
    answered(turn, reply ?: problem)
}

internal object DemoZip {
    fun pack(files: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in files) {
                // Not packed smaller: that costs time, and nobody sends these away.
                zip.putNextEntry(ZipEntry(name).apply { method = ZipEntry.STORED; size = data.size.toLong(); crc = CRC32().also { it.update(data) }.value })
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
