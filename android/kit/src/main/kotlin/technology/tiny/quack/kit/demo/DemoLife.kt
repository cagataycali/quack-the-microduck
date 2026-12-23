package technology.tiny.quack.kit

import kotlinx.coroutines.launch

/** What the ducks do when nobody asks: now and then one of them has a thought, and acts on it. */
internal fun DemoWorld.live() {
    if (rushed) return
    for (d in ducks) {
        if (!d.online) continue
        // Somebody walks by and strokes the real one.
        if (d.isReal && now >= nextStroke) { nextStroke = now + 140; if (free(d)) d.pettedUntil = now + 2.5 }
        val t = agents.thinkers[d.id] ?: continue
        if (!t.on || t.thinking || t.live.isNotEmpty() || now < t.next || !free(d)) continue
        t.thinking = true
        scope.launch { try { think(d, t) } finally { t.thinking = false } }
    }
}
/** Nobody is doing anything with it. */
private fun DemoWorld.free(d: DemoDuck) =
    d.control.show == null && d.control.driver == null && d.control.effect == null && d.games.isEmpty() && d.playing == null && d.id !in captures

private suspend fun DemoWorld.think(d: DemoDuck, t: DemoThinker) {
    repeat(30) { if (!nextBeat()) return }
    if (!t.on || !d.online || d !in ducks) return
    // Without a pause of its own it goes on as fast as the real one does with live pictures.
    t.next = now + if (t.settings.minutes > 0) t.settings.minutes * 60.0 else 20.0
    val turn = DemoTurn("thinker", preferences.model, group = random.key("group"))
    // A real duck only moves while a person has its controls on.
    val peer = if (d.isReal) d.control.owner else itself
    val talk = DemoTalk("thinker", peer, turn, d)
    var steps = listOf<String>()
    val thought: String
    if (d.isReal && preferences.camera) {
        thought = (random.pick(content.json["noticed"].strings.orEmpty()) ?: "{view}").replace("{view}", view(shot(d).things(now - began).map { it.seen }))
        use(talk, "camera", mapOf("name" to d.name)) { DemoSaid("One picture from ${d.name}", listOf(keep(d))) }
    } else {
        val all = content.json["thoughts"].array.orEmpty()
        val pick = random.pick(all.indices.filter { it !in agents.used }) ?: return
        agents.used = (agents.used + pick).takeLast(all.size / 2)
        thought = all[pick]["text"].string ?: ""
        steps = all[pick]["steps"].strings.orEmpty()
    }
    turn.said = listOf(thought)
    if (t.settings.gestures && preferences.gestures && steps.isNotEmpty() && armed(d, peer)) perform(talk, steps, listOf(d))
    // Somebody else may have taken it out of the flock, or switched its Thinker off, in the meantime.
    if (d !in ducks || !t.on) return
    talk.show(Part.Text(thought))
    thinks(d, thought, talk.parts)
    answered(turn, thought)
}
internal fun DemoWorld.thinks(d: DemoDuck, thought: String, parts: List<Part>) {
    val row = store.add("thinker", "thought", thought, "thinker", d.name, parts)
    agents.thinkers[d.id]?.let { it.last = thought; it.lastAt = row.ts }
}
