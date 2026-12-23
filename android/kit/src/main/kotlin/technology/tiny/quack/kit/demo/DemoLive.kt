package technology.tiny.quack.kit

import kotlinx.coroutines.launch

/** What came from the phone's camera and microphone in a live session. */
private class DemoSession {
    /** Pictures with sound that came so far. */
    var packets = 0
    val confirmed = mutableSetOf<String>()
    var problem = ""
}
// Four packets a second, each with a quarter of a second of sound at 16 kHz. A turn looks at the last four seconds.
private const val PER_SECOND = 4
private const val SOUND = 8000
private const val SEEN = 16
private const val PICTURE = 256 shl 10
private const val SILENT = "The panel stopped sending media. Check the selected devices and connection."
private val paces = listOf(4, 6, 15, 30, 60)

/**
 * A live session: the Thinker looks and listens through this phone, and answers with an expression and a line. It has no
 * model, so its lines never pretend to know what is in the picture.
 */
internal suspend fun DemoWorld.thinker(line: DemoLine) {
    fun end(why: String) = hangUp(line, why)
    val start = JSON.parse((clock.within(5.0) { line.inbox.next() } as? SocketFrame.Text ?: return end(SILENT)).text) ?: JSON.Null
    val id = start["peer"].string
    val epoch = start["epoch"].int
    val seconds = start["seconds"].int
    val asked = start["duck"].string
    if (start.fields?.keys != setOf("peer", "duck", "epoch", "seconds") || id == null || epoch == null || seconds !in paces || asked.isNullOrEmpty()) return end("Check the selected duck and timing.")
    val d = duck(asked) ?: return end("That duck is not on this dashboard")
    val peer = peers[id]
    val t = agents.thinkers.getOrPut(d.id) { DemoThinker() }
    fun problem(): String? = when {
        peer == null || peers[id] !== peer -> "Dashboard reconnected. Start live interaction again."
        !watches -> "Select GPT-6.3 Astra in Settings and start again."
        !t.settings.gestures || d.isReal && !preferences.gestures -> "Allow gestures before starting live interaction."
        d !in ducks || d.control.epoch != epoch || !armed(d, peer) -> "Controls changed or expired. Start again when ready."
        d.control.driver != null || d.games.isNotEmpty() -> "End other actions before starting live interaction."
        blocked(d) != null -> blocked(d)
        d.isReal && (!preferences.camera || !d.online) -> "Allow camera access and wait for a fresh duck camera feed."
        else -> null
    }
    if (t.live.isNotEmpty() || t.thinking || t.settings.senses) return end("The thinker is already in use.")
    problem()?.let { return end(it) }
    if (d.control.show != null) return end("Wait for the current action to finish.")
    t.live = d.id
    line.tell(json("type" to "ready", "fps" to PER_SECOND, "rate" to 16000, "seconds" to 4, "chunk_bytes" to 32768, "jpeg_bytes" to PICTURE, "microphone" to if (d.isReal) "duck" else "browser"))
    val session = DemoSession()
    val reading = scope.launch { watch(line, session, simulated = !d.isReal) }
    try { react(line, session, d, peer!!, epoch, seconds!!, ::problem)?.let(::end) } finally { reading.cancel(); t.live = "" }
}
/** Turn after turn, until something is wrong. Says what, or nothing when the other side has left. */
private suspend fun DemoWorld.react(line: DemoLine, session: DemoSession, d: DemoDuck, peer: DemoPeer, epoch: Int, seconds: Int, problem: () -> String?): String? {
    val lines = content.json["reactions"].array.orEmpty().filter { content.faces[it["expression"].string]?.seats == false }
    var turn = 0
    var due = 0.0
    /** False when the session is over, or the world stands still. */
    suspend fun wait(seconds: Double, until: () -> Boolean = { false }): Boolean {
        val end = now + seconds
        while (now < end && !until()) if (!nextBeat() || !line.isOpen || session.problem.isNotEmpty()) return false
        return true
    }
    while (line.isOpen) {
        (session.problem.ifEmpty { problem() })?.let { return it }
        if (session.packets < SEEN || now < due || d.control.effect != null || d.control.show != null) { if (wait(0.1) || isRunning) continue else return null }
        turn += 1
        due = now + seconds
        line.tell(json("type" to "thinking", "turn" to turn))
        if (!wait(1.8)) continue
        val key = random.key("ask")
        line.tell(json("type" to "confirm", "id" to key))
        if (!wait(2.0) { key in session.confirmed }) continue
        if (key !in session.confirmed) return "The tab could not confirm the gesture. No movement sent."
        problem()?.let { return it }
        val answer = lines[(turn - 1) % lines.size]
        val face = answer["expression"].string ?: ""
        val said = answer["message"].string ?: ""
        val asks = DemoTurn("thinker", preferences.model, group = random.key("group"))
        asks.said = listOf(said)
        asks.tool = "expression"
        asks.call = key
        try { toolEnded(asks, true, asked(asks) { perform(d, peer, DemoCommand("express", name = face, epoch = epoch, stamp = real), "agent") }) } catch (no: DemoRefused) { return no.text }
        answered(asks, said)
        val card = Part.Tool(name = "expression", input = "$SEEN frames + audio", ok = true, text = "$face · ${if (d.isReal) "Command accepted" else "Simulated"}")
        thinks(d, said, listOf(card, Part.Text(said)))
        line.tell(json("type" to "reaction", "expression" to face, "message" to said, "frames" to SEEN, "turn" to turn))
    }
    return null
}

/** Takes the pictures and sound in, with the dashboard's rules about their size. */
private suspend fun DemoWorld.watch(line: DemoLine, session: DemoSession, simulated: Boolean) {
    var data = ByteArray(0)
    while (true) {
        when (val frame = clock.within(if (session.packets > 0) 3.0 else 10.0) { line.inbox.next() } ?: break) {
            is SocketFrame.Text -> session.confirmed += frame.text
            is SocketFrame.Data -> data += frame.data
        }
        if (data.size < 4) continue
        val size = (0..3).fold(0L) { n, at -> n shl 8 or (data[at].toLong() and 0xFF) }
        if (size < SOUND || size > SOUND + PICTURE || data.size > size + 4) { session.problem = "Invalid live media size."; return }
        if (data.size < size + 4) continue
        val picture = 4 + SOUND
        if (simulated && (data.size < picture + 2 || data[picture] != 0xFF.toByte() || data[picture + 1] != 0xD8.toByte())) { session.problem = "No panel camera picture."; return }
        if (!simulated && size != SOUND.toLong()) { session.problem = "The duck camera is unavailable."; return }
        session.packets += 1
        data = ByteArray(0)
    }
    if (line.isOpen) session.problem = SILENT
}
