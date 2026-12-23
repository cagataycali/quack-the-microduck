package technology.tiny.quack.kit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** One turn of a conversation: who asked where, and everything the agent says and does about it. */
internal class DemoTalk(
    val channel: String,
    val peer: DemoPeer?,
    val turn: DemoTurn,
    /** The duck whose voice it is, in a call or a thought. */
    val duck: DemoDuck? = null,
    private val tell: (Part) -> Unit = {},
) {
    var parts = listOf<Part>()
        private set
    val text: String get() = parts.filterIsInstance<Part.Text>().map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
    fun show(part: Part) { parts = Part.add(part, parts); tell(part) }
}
/** What a tool answers. */
internal class DemoSaid(val text: String, val pictures: List<Picture> = emptyList(), val ok: Boolean = true)
/** How it went with one duck. */
internal class DemoDone(val duck: DemoDuck, val ok: Boolean, val text: String)

internal fun summary(all: List<DemoDone>): String = DemoWorld.summary(all.map { Outcome(it.duck.id, it.duck.name, it.ok, it.text) })

// The agent's tools: the same names, inputs and answers as the real agent's, so the cards look alike.

/** Says something word by word, as a model does. */
internal suspend fun DemoWorld.say(talk: DemoTalk, text: String) {
    if (text.isEmpty()) return
    for (word in text.split(' ')) {
        talk.show(Part.Text("$word "))
        clock.sleep(0.028)
    }
    talk.turn.said += text
}
/** Uses one tool, with a card that shows it while it works. */
internal suspend fun DemoWorld.use(talk: DemoTalk, tool: String, input: Map<String, Any?> = emptyMap(), work: suspend () -> DemoSaid): DemoSaid {
    val card = Part.Tool(random.key("call"), tool, JSON.of(input).pretty)
    val began = real
    talk.show(card)
    talk.turn.tool = tool
    talk.turn.call = card.id!!
    val said = try {
        clock.sleep((160 + random.below(161)) / 1000.0)
        work()
    } catch (no: DemoRefused) { DemoSaid(no.text, ok = false) } catch (gone: CancellationException) { toolEnded(talk.turn, false, "Stopped"); throw gone }
    toolEnded(talk.turn, said.ok, said.text)
    currentCoroutineContext().ensureActive()
    val done = card.copy(images = said.pictures, ms = ((real - began) * 1000).rounded(), ok = said.ok, text = said.text)
    talk.show(done)
    store.add("agent", "tool", "${tool.replace('_', ' ')} · ${said.text}", talk.channel, talk.duck?.name ?: "", if (talk.channel == "voice") listOf(done) else emptyList())
    return said
}
/**
 * A tool for several ducks at the same time. It worked if it worked for any of them. When the person takes the question
 * back, every duck still says how far it came: that belongs into the record.
 */
internal suspend fun DemoWorld.use(talk: DemoTalk, tool: String, on: List<DemoDuck>, input: Map<String, Any?> = emptyMap(), work: suspend (DemoDuck) -> String): List<DemoDone> {
    val done = arrayOfNulls<DemoDone>(on.size)
    fun all() = on.mapIndexed { n, d -> done[n] ?: DemoDone(d, false, "Stopped") }
    val name = if (on.size == ducks.size && on.size > 1) "all" else on.joinToString { it.name }
    use(talk, tool, input + ("name" to name)) {
        try {
            coroutineScope {
                on.forEachIndexed { n, d -> launch { done[n] = try { DemoDone(d, true, work(d)) } catch (no: DemoRefused) { DemoDone(d, false, no.text) } } }
            }
        } catch (_: CancellationException) {}
        DemoSaid(summary(all()), ok = all().any { it.ok })
    }
    return all()
}
/** Steps, with the person's own controls or, for what a duck does by itself, with its own. */
internal suspend fun DemoWorld.perform(talk: DemoTalk, steps: List<String>, on: List<DemoDuck>, tool: String = "perform", input: Map<String, Any?> = mapOf("steps" to steps)): List<DemoDone> =
    use(talk, tool, on, input) { d ->
        val peer = talk.peer ?: throw DemoRefused("Open the dashboard to control this duck")
        val own = talk.channel == "thinker"
        combo(d, peer, steps, if (own) "thinker" else "agent", own, talk.turn)
    }
/** One command that is no step, such as a game. */
internal fun DemoWorld.command(talk: DemoTalk, d: DemoDuck, command: DemoCommand): String =
    asked(talk.turn) { perform(d, talk.peer, command.copy(epoch = d.control.epoch, stamp = real), "agent") }

internal fun statusText(d: DemoDuck): String {
    if (!d.online) return "Offline. ${blocked(d) ?: ""}. No current readings."
    return listOfNotNull(
        if (d.isReal) "Connected." else "Simulation.", "Policy ${d.policy}.", "Battery ${near(d.battery)}%.", "Board ${d.cpu.places(1)} °C.", "Hottest motor ${d.heat.places(1)} °C.", blocked(d),
    ).joinToString(" ")
}
internal fun DemoWorld.ago(ts: Double): String {
    val s = maxOf(0.0, clock.wall - ts)
    for ((size, unit) in listOf(86400 to "day", 3600 to "hour", 60 to "minute")) if (s >= size) return (s / size).toInt().let { "$it $unit${if (it == 1) "" else "s"} ago" }
    return "just now"
}
