package technology.tiny.quack.kit

private class Newcomer(val id: String, val name: String, val color: Shell, val mode: Mode, val battery: Double, vararg val learned: String)
private val flock = listOf(
    Newcomer("biscuit", "Biscuit", Shell.cream, Mode.robot, 78.0, "puddle_hop", "heron_stand"),
    Newcomer("puddle", "Puddle", Shell.sky, Mode.sim, 86.0, "slow_twirl", "peekaboo"),
    Newcomer("plum", "Plum", Shell.lavender, Mode.sim, 64.0),
)

/** Sets the demo up as if people had lived with it for a while. */
internal fun DemoWorld.furnish() {
    val wall = clock.wall
    fun ago(row: JSON) = wall - (row["ago"].double ?: 0.0) * 60
    peers[itself.id] = itself
    flock.forEachIndexed { n, one ->
        val d = DemoDuck(one.id, one.name, one.color, one.mode, one.battery, seed + n * 97)
        teachStarters(d)
        for (move in content.library) if (move["name"].string in one.learned) d.moves = listOf(content.move(move)) + d.moves
        agents.thinkers[one.id] = DemoThinker(on = one.id == "plum" && DemoScene.fresh !in scenes, next = now + 20)
        ducks = ducks + d
    }
    duck("biscuit")?.let {
        it.host = "biscuit.local"
        it.robotID = "demo-0001"
        it.hasSetup = true
        it.sightings = listOf(
            Sighting("couch", -1.9, -0.6, wall - 900), Sighting("cat", 1.02, -1.32, wall - 1300),
            Sighting("book", 0.72, 0.92, wall - 1360), Sighting("potted plant", -2.08, 0.76, wall - 1500),
        )
    }
    duck("puddle")?.yaw = 0.7
    duck("plum")?.let { it.x = -0.5; it.y = 0.5; it.yaw = -0.6 }
    if (DemoScene.fresh in scenes) { agents.telegram = false; agents.telegramToken = false; return }

    agents.people = content.json["people"].list(TelegramInfo.Person).orEmpty()
    val rows = content.json["timeline"].array.orEmpty() + content.json["log"].array.orEmpty()
    for (row in rows.sortedByDescending { it["ago"].double ?: 0.0 }) {
        store.add(
            row["actor"].string ?: "", row["kind"].string ?: "", row["text"].string ?: "", row["channel"].string ?: "chat", row["duck"].string ?: "",
            row["parts"].list(Part).orEmpty(), ago(row),
        )
    }
    for ((key, at) in content.json["pictures"].fields.orEmpty()) store.pictures[key] = DemoShot(DemoEye(at[0].double ?: 0.0, at[1].double ?: 0.0, at[2].double ?: 0.0), DemoRoom.flat)
    store.notes = content.json["notes"].array.orEmpty().mapIndexed { n, note -> Note(n + 1, ago(note), note["text"].string ?: "") }
    friends = content.json["friends"].list(Friend).orEmpty().map { it.copy(expires = wall + it.expires * 60, seen = if (it.seen == 0.0) 0.0 else wall + it.seen * 60) }
    store.thoughts("Plum").firstOrNull()?.let { agents.thinkers["plum"]?.last = it.text; agents.thinkers["plum"]?.lastAt = it.ts }
    stage()
}

/** The scenes that need no screen to be there. */
private fun DemoWorld.stage() {
    val real = ducks.first { it.isReal }
    for (scene in scenes) when (scene) {
        DemoScene.offline -> real.online = false
        DemoScene.fallen -> real.fallen = true
        DemoScene.held -> real.pickedUp = true
        DemoScene.asleep -> real.started = false
        DemoScene.low -> real.battery = 9.0
        DemoScene.sitting -> { real.sitting = true; real.seat = 1.0 }
        DemoScene.busy -> real.control.stranger = DemoStranger("Another tab", false)
        DemoScene.guest -> real.control.stranger = DemoStranger("Robin", true)
        DemoScene.driving -> for (d in ducks) if (!d.isReal) d.games = mapOf(GameName.solo to DemoGame(true, now))
        else -> Unit
    }
}
/** The scenes in which this screen already has the controls. */
internal fun DemoWorld.dress(peer: DemoPeer) {
    val real = ducks.firstOrNull { it.isReal } ?: return
    if (scenes.none { it == DemoScene.armed || it == DemoScene.playing || it == DemoScene.wandering } || real.control.owner != null) return
    real.control.owner = peer
    real.control.keep = true
    real.control.epoch += 1
    if (DemoScene.playing in scenes) real.games = mapOf(GameName.ball to DemoGame(true, now))
    if (DemoScene.wandering in scenes) real.games = mapOf(GameName.solo to DemoGame(true, now))
}
