package technology.tiny.quack.kit

// Finding, rehearsing and learning moves. All of them are invented.

private fun policy(m: JSON): JSON {
    val id = m["id"].string ?: ""
    return json(
        "id" to id, "sha" to m["sha"], "name" to m["name"], "label" to m["label"], "about" to m["about"], "author" to id.substringBefore('/'), "url" to "$demoAddress/moves/${m["name"].string ?: ""}",
        "likes" to m["likes"], "slot" to (m["slot"].string ?: ""), "mode" to (m["mode"].string ?: "walk"), "official" to (m["official"].bool ?: false), "seconds" to m["seconds"],
        "seated" to (m["seated"].bool ?: false), "command" to listOf(0, 0, 0), "problem" to (m["problem"].string ?: ""), "video" to "",
    )
}
private fun verdict(m: JSON): String {
    if (m["ok"].bool == false) return "It fell over in the rehearsal."
    val far = m["travel"].double ?: 0.0
    val high = m["height"].double ?: 0.0
    val parts = listOfNotNull("moved ${far.places(2)} m".takeIf { far >= 0.05 }, "left the floor by ${near(high * 100)} cm".takeIf { high >= 0.01 })
    return "It stayed up in the rehearsal" + parts.joinToString("") { " and $it" } + "."
}
/** An id without the file it names. */
internal fun repository(m: JSON): String = (m["id"].string ?: "").substringBefore('#')

internal fun DemoWorld.findMoves(text: String, slot: String = "", mode: String = "walk"): List<JSON> {
    val wanted = text.lowercase().split(' ').filter { it.isNotEmpty() }
    return content.library.filter { m ->
        val all = listOf("label", "name", "about", "id").joinToString(" ") { m[it].string ?: "" }.lowercase()
        (m["mode"].string ?: "walk") == mode && (slot.isEmpty() || m["slot"].string == slot) && wanted.all { it in all }
    }.sortedWith(compareByDescending<JSON> { it["official"].bool == true }.thenByDescending { it["likes"].double ?: 0.0 })
}
private suspend fun DemoWorld.lesson(body: JSON): JSON {
    val m = content.library.firstOrNull { it["id"] == body["id"] } ?: throw DemoRefused("That move is not in the library any more")
    m["problem"].string?.takeIf { it.isNotEmpty() }?.let { throw DemoRefused("${m["label"].string ?: "It"} cannot run as a move. $it.") }
    clock.sleep(1.6)
    return m
}
internal fun DemoWorld.learn(d: DemoDuck, m: JSON, anyway: Boolean = false, actor: String = "operator"): String {
    var move = content.move(m)
    if (m["seconds"].double == null) move = move.copy(move = move.move.copy(seconds = 4.0))
    if (d.playing != null || d.control.show != null && actor == "operator") throw DemoRefused("Wait for the current action to finish")
    if (d.isReal) {
        if (!d.online) throw DemoRefused(blocked(d) ?: "Offline")
        if (!move.move.trusted && (!anyway || actor != "operator")) throw DemoRefused("${move.move.label} fell over in the rehearsal, so it is not on ${d.name}")
    }
    d.moves = listOf(move) + d.moves.filter { it.move.name != move.move.name }
    note(actor, "learn", "Learned ${move.move.label} from ${repository(m)}", d)
    return "${d.name} learned ${move.move.name}. ${verdict(m)}"
}
internal fun DemoWorld.forget(d: DemoDuck, move: DemoMove, actor: String): String {
    d.moves = d.moves.filter { it !== move }
    note(actor, "learn", "Forgot ${move.move.label}", d)
    return "${d.name} forgot ${move.move.name}"
}

internal suspend fun DemoWorld.movesAnswer(r: DemoRequest): JSON {
    val path = r.path.drop(1)
    return when {
        r.method == "GET" && path.isEmpty() -> {
            val found = findMoves(r.query["q"] ?: "", r.query["slot"] ?: "", r.query["mode"] ?: "walk")
            val skip = r.query["skip"]?.toIntOrNull() ?: 0
            json("moves" to found.drop(skip).take(24).map(::policy), "more" to (found.size > skip + 24))
        }
        r.method == "GET" && path == listOf("gallery") -> json(
            "generated" to "2026-12-01T10:00:00.000Z", "stale" to false,
            "policies" to content.library.map { m ->
                json(
                    "id" to repository(m), "description" to m["about"], "event" to "", "rollers" to (m["mode"].string == "roller"), "mods" to false, "license" to "demo", "likes" to m["likes"],
                    "downloads" to (m["likes"].double ?: 0.0) * 11, "modified" to "2026-12-01T10:00:00.000Z", "video" to "", "poster" to "", "authorVideo" to false, "simulator" to "",
                )
            },
        )
        r.method == "GET" && path == listOf("previews") -> json()
        r.method == "POST" && path == listOf("rehearse") -> {
            val m = lesson(r.body)
            json("name" to m["name"], "seconds" to (m["seconds"].double ?: r.body["seconds"].double ?: 4), "ok" to (m["ok"].bool ?: true), "travel" to m["travel"], "height" to m["height"], "text" to verdict(m))
        }
        r.method == "POST" && path.isEmpty() -> {
            val wanted = r.body["ducks"].array.orEmpty().mapNotNull { it.string }
            if (wanted.isEmpty()) throw DemoRefused("Choose a duck first")
            val m = lesson(r.body)
            val results = wanted.map(::need).map { d ->
                try { Outcome(d.id, d.name, true, learn(d, m, r.body["anyway"].bool ?: false)) } catch (no: DemoRefused) { Outcome(d.id, d.name, false, no.text) }
            }
            json("results" to DemoWorld.json(results), "names" to results.filter { it.ok }.associate { it.id to m["name"] }, "message" to DemoWorld.summary(results))
        }
        r.method == "DELETE" && path.size == 2 -> {
            val d = need(path[0])
            val move = d.moves.firstOrNull { it.move.name == path[1] } ?: throw DemoRefused("${d.name} does not know ${path[1]}")
            if (d.isReal && content.library.firstOrNull { it["name"].string == path[1] }?.get("official")?.bool == true) throw DemoRefused("${move.move.label} is part of the robot's own set")
            json("message" to forget(d, move, "operator"))
        }
        else -> throw DemoRefused("Not Found", 404)
    }
}
