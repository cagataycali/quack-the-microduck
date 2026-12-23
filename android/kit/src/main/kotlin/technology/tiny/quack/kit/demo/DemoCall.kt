package technology.tiny.quack.kit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * A voice call. Nothing here understands speech, so the duck says that first and then plays a short example: what a person
 * could ask, and what really happens then.
 */
internal class DemoCall(
    /** Null for a call through the duck's own microphone, which this phone only watches. */
    val line: DemoLine?,
    val peer: DemoPeer,
    val duck: DemoDuck? = null,
) {
    var over = false
    /** Somebody spoke into its words. */
    var cut = false
    /** When somebody was last loud, and since when. */
    var loudAt = Double.NEGATIVE_INFINITY
    var loudSince = Double.NEGATIVE_INFINITY
}

/** The largest piece of sound the dashboard takes. */
private const val PIECE = 4096
internal const val RECONNECTED = "Dashboard reconnected. Start voice again."
internal fun hangUp(line: DemoLine, why: String) = line.tell(json("type" to "end", "text" to why))

internal suspend fun DemoWorld.voice(line: DemoLine) {
    val id = (clock.within(5.0) { line.inbox.next() } as? SocketFrame.Text)?.text
    val peer = peers[id] ?: return hangUp(line, RECONNECTED)
    if (agents.phone != null) return hangUp(line, "Voice is already in use in another tab.")
    val call = DemoCall(line, peer)
    agents.phone = call
    line.tell(json("type" to "ready", "input" to DemoSound.RATE, "output" to DemoSound.RATE, "barge" to true))
    val provider = mapOf("openai" to "OpenAI", "gemini" to "Google Gemini", "nova" to "Amazon Nova")[agents.provider]
    store.add("system", "voice", "Voice started with $provider", "voice")
    val talking = scope.launch { converse(call) }
    try {
        while (true) when (val frame = line.inbox.next() ?: return) {
            is SocketFrame.Text -> {
                if (JSON.parse(frame.text)?.get("type")?.string != "barge") return
                call.cut = true
                line.tell(json("type" to "flush"))
            }
            is SocketFrame.Data -> {
                if (frame.data.isEmpty() || frame.data.size % 2 != 0 || frame.data.size > PIECE) return hangUp(line, "Unexpected audio from the microphone.")
                if (DemoSound.level(frame.data) > 0.03) { if (real - call.loudAt > 0.6) call.loudSince = real; call.loudAt = real }
            }
        }
    } finally {
        call.over = true
        talking.cancel()
        agents.phone = null
    }
}
/** A call through the duck's own microphone: what is said shows up in the shared conversation. */
internal fun DemoWorld.deviceCall(d: DemoDuck, peer: DemoPeer?) {
    if (d.id in agents.lines) return
    val call = DemoCall(null, peer ?: throw DemoRefused("Open the dashboard to control this duck"), d)
    agents.lines[d.id] = call
    store.add("system", "voice", "Voice started with ${d.name}'s own microphone", "voice", d.name)
    scope.launch { converse(call) }
}
internal fun DemoWorld.endDeviceCall(id: String) { agents.lines.remove(id)?.over = true }

private suspend fun DemoWorld.converse(call: DemoCall) {
    val script = content.json["call"]
    wait(call, 0.5)
    speak(call, script["greeting"].string ?: "")
    for (ask in script["asks"].strings.orEmpty()) {
        pause(call, 1.6)
        if (call.over) return
        asked(call, ask)
        val turn = DemoTurn("voice", agents.voiceModel, ask, random.key("group"))
        val talk = DemoTalk("voice", call.peer, turn, call.duck) { part -> if (part is Part.Tool && part.ok != null) call.line?.tell(DemoStore.json(part)) }
        try { answer(talk, ask) } catch (_: DemoRefused) { return }
        answered(turn, talk.text)
        speak(call, talk.text)
        try { suggest(talk, ask) } catch (_: DemoRefused) {}
    }
    pause(call, 1.0)
    speak(call, script["goodbye"].string ?: "")
    // From here it answers a voice with its own: it hears that somebody spoke, and no more.
    var heard = real
    while (!call.over) {
        pause(call, 0.3)
        if (call.loudAt <= heard || real - call.loudAt <= 0.8) continue
        val long = call.loudAt - call.loudSince > 0.25
        heard = real
        if (long) speak(call, random.pick(script["heard"].strings.orEmpty()) ?: "Quack.")
    }
}
/** Being cancelled is the end of the call. What was said until then is still told and kept. */
private suspend fun DemoWorld.wait(call: DemoCall, seconds: Double) { try { clock.sleep(seconds) } catch (_: CancellationException) { call.over = true } }
private suspend fun DemoWorld.pause(call: DemoCall, seconds: Double) {
    val end = real + seconds
    while (real < end && !call.over) wait(call, 0.1)
}
/** The words of the example's person, as they would be recognised. */
private suspend fun DemoWorld.asked(call: DemoCall, text: String) {
    val id = random.key("ask")
    for (word in text.split(' ')) {
        if (call.over) return
        call.line?.tell(transcript("user", id, "$word ", false))
        wait(call, 0.17)
    }
    call.line?.tell(transcript("user", id, text, true))
    store.add("operator", "user", text, "voice", call.duck?.name ?: "")
    wait(call, 0.4)
}
private fun transcript(role: String, id: String, text: String, final: Boolean) = json("type" to "transcript", "role" to role, "id" to id, "text" to text, "final" to final)
/** Words with their sound. A model is faster than its own voice, and so is this one: a little sound is always ahead. */
private suspend fun DemoWorld.speak(call: DemoCall, text: String) {
    val words = text.replace("*", "").split(Regex("\\s+")).filter { it.isNotEmpty() }
    val id = random.key("say")
    if (words.isEmpty() || call.over) return
    call.cut = false
    call.line?.tell(json("type" to "reply"))
    val said = mutableListOf<String>()
    var until = real
    for ((n, word) in words.withIndex()) {
        if (call.over || call.cut) break
        val sound = DemoSound.speech(word, n.toDouble() / words.size)
        said += word
        call.line?.tell(transcript("reply", id, "$word ", false))
        call.line?.tell(DemoSound.bytes(sound))
        until += sound.size.toDouble() / DemoSound.RATE
        if (until - real > 0.5) wait(call, until - real - 0.5)
    }
    call.line?.tell(transcript("reply", id, said.joinToString(" "), true))
    store.add("agent", "reply", said.joinToString(" "), "voice", call.duck?.name ?: "")
    while (real < until && !call.over && !call.cut) wait(call, 0.06)
}
