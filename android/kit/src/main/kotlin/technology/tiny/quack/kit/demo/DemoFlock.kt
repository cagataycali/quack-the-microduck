package technology.tiny.quack.kit

// Which ducks there are, and which friends may visit them.

private fun invalid() = DemoRefused("Invalid request", 422)
internal fun DemoWorld.teachStarters(d: DemoDuck) { d.moves = content.library.filter { it["official"].bool == true }.map(content::move) }

internal fun DemoWorld.ducksAnswer(r: DemoRequest): JSON {
    var added: String? = null
    when ("${r.method} ${r.path.size}") {
        "GET 1" -> Unit
        "POST 1" -> {
            val form = check(r.body, null)
            var id = form.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
            if (id.firstOrNull()?.isLetter() != true) id = "duck-$id"
            val free = generateSequence(1) { it + 1 }.map { if (it == 1) id else "$id-$it" }.first { duck(it) == null }
            val d = DemoDuck(free, form.name, form.color, form.mode, 86.0, random.next())
            teachStarters(d)
            settle(d, form)
            // No robot can answer to a code typed into the demo.
            d.online = !d.isReal
            ducks = ducks + d
            agents.thinkers[free] = DemoThinker()
            added = free
            store.add("operator", "flock", "Added this duck", "chat", d.name)
        }
        "PUT 2" -> {
            val old = need(r.path[1])
            val form = check(r.body, old)
            var d = old
            if (form.mode != old.mode) {
                d = DemoDuck(old.id, form.name, form.color, form.mode, 86.0, random.next())
                teachStarters(d)
                d.online = !d.isReal
                disarm(old, "Changed on the dashboard")
                d.control.epoch = old.control.epoch + 1
                ducks = ducks.map { if (it === old) d else it }
            }
            settle(d, form)
            store.add("operator", "flock", "Changed this duck's settings", "chat", form.name)
        }
        "DELETE 2" -> {
            val d = need(r.path[1])
            if (ducks.size < 2) throw DemoRefused("Add another duck before you remove this one")
            disarm(d, "Removed from the dashboard")
            endDeviceCall(d.id)
            ducks = ducks.filter { it !== d }
            agents.thinkers.remove(d.id)
            for (peer in peers.values) peer.selected = peer.selected.filter { it != d.id }
            store.add("operator", "flock", "Removed this duck", "chat", d.name)
        }
        else -> throw DemoRefused("Not Found", 404)
    }
    val rows = ducks.map {
        json("id" to it.id, "name" to it.name, "color" to it.color, "mode" to it.mode, "host" to it.host, "robot_id" to it.robotID, "has_setup" to it.hasSetup, "allow_motion" to it.allowMotion, "locked" to false)
    }
    return json("bluetooth" to false, "ducks" to rows).let { if (added == null) it else it.with("id" to added) }
}
private fun settle(d: DemoDuck, form: DuckForm) {
    d.name = form.name
    d.color = form.color
    d.host = if (d.isReal) form.host else ""
    d.hasSetup = d.isReal
    d.allowMotion = form.allowMotion && d.isReal
}
private fun DemoWorld.check(body: JSON, except: DemoDuck?): DuckForm {
    val name = (body["name"].string ?: throw invalid()).split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    val mode = body["mode"].one<Mode>() ?: throw invalid()
    val host = (body["host"].string ?: throw invalid()).let { if (mode == Mode.robot) it.trim() else it }
    val setup = body["setup"].string ?: throw invalid()
    if (name.none { it.isLetterOrDigit() } || name.letters > 32 || ',' in name) throw DemoRefused("Use letters and numbers in the name")
    if (name.lowercase() in setOf("all", "everyone", "flock", "ducks", "both", "stop", "halt", "freeze")) throw DemoRefused("“$name” is a command. Choose another name.")
    if (ducks.any { it !== except && it.name.lowercase() == name.lowercase() }) throw DemoRefused("Another duck is already called $name")
    if (mode == Mode.robot) {
        if (!Regex("[a-zA-Z0-9][a-zA-Z0-9.-]*").matches(host)) throw DemoRefused("Enter the duck's name or IP address on your network, such as duck-2.local")
        if ((except?.hasSetup != true || setup.isNotEmpty()) && !Regex("md1:[A-Za-z0-9_-]{1,128}:[a-fA-F0-9]{64}").containsMatchIn(setup)) {
            throw DemoRefused("Paste the whole setup code. It starts with md1: and is on the duck's card.")
        }
    }
    return DuckForm(name, body["color"].one<Shell>() ?: throw invalid(), mode, host, setup, body["allow_motion"].bool ?: throw invalid())
}

internal fun DemoWorld.guestsAnswer(r: DemoRequest): JSON {
    var link: String? = null
    when ("${r.method} ${r.path.size}") {
        "GET 1" -> Unit
        "POST 1" -> {
            val name = (r.body["name"].string ?: "").trim()
            val wanted = r.body["ducks"].array.orEmpty().mapNotNull { it.string }
            val hours = r.body["hours"].double ?: 24.0
            if (name.isEmpty() || name.letters > 40 || wanted.isEmpty() || hours !in setOf(1.0, 24.0, 168.0, 720.0)) throw invalid()
            if (wanted.any { duck(it) == null }) throw DemoRefused("Check the name and the ducks")
            friends = friends + Friend(
                (friends.maxOfOrNull { it.id } ?: 0) + 1, name, wanted, r.body["control"].bool ?: true, r.body["supervised"].bool ?: true, hours,
                joined = false, expires = clock.wall + 86_400, seen = 0.0, online = false,
            )
            store.add("owner", "access", "Invited $name")
            link = "$demoAddress/#invite=${random.key("demo")}"
        }
        "DELETE 2" -> {
            if (friends.none { it.id.toString() == r.path[1] }) throw DemoRefused("That invitation is already gone", 404)
            friends = friends.filter { it.id.toString() != r.path[1] }
        }
        else -> throw DemoRefused("Not Found", 404)
    }
    val rows = friends.map {
        json(
            "id" to it.id, "name" to it.name, "ducks" to it.ducks, "control" to it.control, "supervised" to it.supervised, "hours" to it.hours,
            "joined" to it.joined, "expires" to it.expires, "seen" to it.seen, "online" to it.online,
        )
    }
    return json("friends" to rows).let { if (link == null) it else it.with("url" to link) }
}
