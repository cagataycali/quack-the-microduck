package technology.tiny.quack.kit

import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * What the demo's real duck knows about itself, and the photos it keeps. The answers are data in demo.json; the calls
 * below change them, so a screen that checks what it did finds it done.
 */
internal class DemoFirmware(content: JSON, private val wall: Double) {
    /** `loaded` are the sizes that the robot has sent already: true is the small one. */
    data class Photo(val name: String, val taken: Double, val shot: DemoShot, val loaded: Set<Boolean> = emptySet())

    val answers = content["firmware"].fields.orEmpty().mapValues { dated(it.value) }.toMutableMap()
    var photos = content["photos"].array.orEmpty().map { p ->
        val from = p["from"]
        Photo(p["name"].string ?: "", (wall - (p["ago"].double ?: 0.0)).rounded(), DemoShot(DemoEye(from[0].double ?: 0.0, from[1].double ?: 0.0, from[2].double ?: 0.0, -0.08), DemoRoom.flat))
    }
    /** How far an update is, for `updates` in the live state. */
    val progress = mutableMapOf<String, JSON>()
    val jobs = mutableMapOf<String, Deferred<JSON>>()

    /** "ago:60" in the data is a time one minute ago. */
    private fun dated(j: JSON): JSON = when (j) {
        is JSON.Text -> if (j.value.startsWith("ago:")) JSON.of((wall - (j.value.drop(4).toDoubleOrNull() ?: 0.0)).rounded()) else j
        is JSON.Arr -> JSON.Arr(j.items.map(::dated))
        is JSON.Obj -> JSON.Obj(j.entries.mapValues { dated(it.value) })
        else -> j
    }
    operator fun get(call: String): JSON = answers[call] ?: JSON.Null
    fun change(call: String, vararg fields: Pair<String, Any?>): JSON = this[call].with(*fields).also { answers[call] = it }
    /** Changes the rows of a list for which `test` holds. */
    fun edit(call: String, list: String, test: (JSON) -> Boolean, vararg fields: Pair<String, Any?>) {
        change(call, list to this[call][list].array.orEmpty().map { if (test(it)) it.with(*fields) else it })
    }
    fun took(shot: DemoShot, name: String, wall: Double) { photos = listOf(Photo(name, wall.rounded(), shot)) + photos }
}

internal fun DemoWorld.care(d: DemoDuck): DemoFirmware = firmware.getOrPut(d.id) {
    DemoFirmware(if (d.isReal) content.json else JSON.Null, clock.wall).also {
        if (d.isReal) it.change("system.info", "name" to d.name, "looks" to json("colour" to d.color, "pattern" to "none"))
    }
}
internal const val AWAY = "Wi-Fi management unavailable. The duck does not answer."
private val tags = mapOf(
    "microduck_gamepad_pairing" to "Pair a gamepad", "walk_mode" to "Walk", "roller_skating_mode" to "Roller skates", "laser_mode" to "Laser chase",
    "soccer_mode" to "Ball game", "autonomous_mode" to "Wander", "take_photo" to "Take a photo",
)

internal suspend fun DemoWorld.firmwareAnswer(r: DemoRequest): DemoAnswer {
    val d = need(r.path.getOrElse(1) { "" })
    val f = care(d)
    val peer = peers[r.body["peer"].string]
    return when (listOf(r.method, r.path.size, r.path.getOrElse(2) { "" }).joinToString(" ").trim()) {
        "GET 2" -> {
            val near = d.isReal && d.online
            DemoAnswer(
                json("sim" to !d.isReal, "radio" to near, "link" to if (near) "wifi" else "", "why" to if (d.isReal && !d.online) AWAY else "", "tags" to tags, "receiver" to "", "host" to d.host, "locked" to false),
            )
        }
        "POST 2" -> run(f) { call(d, r.body["call"].string ?: "", r.body["params"], peer) }
        "POST 3 get-up" -> run(f) { json("accepted" to true, "reason" to getUp(d, peer)) }
        "POST 3 report" -> run(f) { report(d) }
        "POST 3 slot" -> run(f) { use(d, r.body) }
        "GET 4 jobs" -> wait(f, r.path[3])
        "GET 4 photos" -> {
            val small = r.query["preview"].let { it == "1" || it == "true" }
            val photo = f.photos.firstOrNull { it.name == r.path[3] }
            if (photo == null || small !in photo.loaded) throw DemoRefused("Load the photo first", 404)
            DemoAnswer(draw(photo.shot, if (small) 320 else 960))
        }
        else -> throw DemoRefused("Not Found", 404)
    }
}

// Jobs

/** Answers with the result, or after a while with a job to ask about again, as the dashboard does. */
private suspend fun DemoWorld.run(f: DemoFirmware, work: suspend () -> JSON): DemoAnswer {
    val key = random.key("job")
    f.jobs[key] = scope.async { work() }
    return wait(f, key)
}
private suspend fun DemoWorld.wait(f: DemoFirmware, key: String): DemoAnswer {
    val job = f.jobs[key] ?: throw DemoRefused("That job is gone", 404)
    val done = try { clock.within(4.5) { job.await() } } catch (no: DemoRefused) { f.jobs.remove(key); throw no } ?: return DemoAnswer(json("job" to key))
    f.jobs.remove(key)
    return DemoAnswer(json("result" to done))
}

// Getting up

private fun mayMove(d: DemoDuck, peer: DemoPeer?) {
    if (!d.isReal) throw DemoRefused("Only a real duck has this")
    if (!d.online || !d.allowMotion) throw DemoRefused(blocked(d) ?: "")
    d.control.stranger?.let { throw DemoRefused("${it.name} has control of this duck") }
    if (d.control.owner.let { it != null && it !== peer }) throw DemoRefused("Another tab has control of this duck")
    if (d.control.driver != null || d.control.show != null) throw DemoRefused("Stop the duck first")
}
internal fun DemoWorld.getUp(d: DemoDuck, peer: DemoPeer?): String {
    if (!d.isReal) return "${d.name} is already up"
    mayMove(d, peer)
    if (!d.fallen && !d.limp && d.started) return "${d.name} is already up"
    val said = "${d.name} is ${if (d.fallen) "getting up" else "starting"}"
    rise(d)
    note("operator", "care", said, d)
    return said
}
private fun rise(d: DemoDuck) { d.fallen = false; d.limp = false; d.started = true; d.sitting = false; d.falls = false }
/** It goes away, and comes back by itself: nobody can press a power button in a demo. */
private fun DemoWorld.leaveNetwork(d: DemoDuck, seconds: Double) {
    disarm(d, "Connection lost")
    d.finish()
    d.pace = DemoTwist()
    d.online = false
    d.sees = emptyList()
    scope.launch { clock.sleep(seconds); d.online = true; rise(d) }
}

// Calls

/** What the log says when a call worked. */
private val said = mapOf(
    "robot.enable" to "Changed policy control", "robot.init" to "Stand at home", "robot.rest" to "Rest", "robot.relax" to "Go limp", "robot.rebootMotors" to "Restarted motors", "robot.shutdown" to "Shut down",
    "system.reboot" to "Restarted the computer", "robot.setSkill" to "Changed a skill", "robot.removeSkill" to "Removed a skill override", "system.setName" to "Renamed the robot", "system.setLooks" to "Changed its looks",
    "telemetry.set" to "Changed usage data", "account.login" to "Started a Hugging Face sign-in", "account.logout" to "Signed out of Hugging Face", "pad.bind" to "Changed a gamepad button", "pad.forget" to "Forgot a gamepad",
    "robot.loadPolicy" to "Changed policy slots", "robot.reloadPolicies" to "Reloaded its policies", "policy.install" to "Installed the official policies", "detector.install" to "Installed a detector",
    "os.apply" to "Started a system update", "os.switch" to "Started the other system", "os.set" to "Changed system updates", "map.wipe" to "Forgot the map", "net.connect" to "Joined a Wi-Fi network",
    "net.forget" to "Forgot a Wi-Fi network", "pad.pair" to "Paired a gamepad", "robot.setMode" to "Changed between feet and skates", "robot.vetbookNote" to "Wrote a note into the lifetime record",
    "vetbook.share" to "Published the lifetime record", "nfc.write" to "Wrote a tag", "nfc.hold" to "Held back tags", "photo.delete" to "Deleted a photo",
)
private val updates = setOf("update.apply", "update.select", "update.rollback")
private val moving = setOf("robot.enable", "robot.init", "robot.rest", "robot.relax", "robot.rebootMotors", "robot.shutdown", "system.reboot")
private val everyones = setOf("robot.vetbook", "robot.health", "map.wipe")

private suspend fun DemoWorld.call(d: DemoDuck, name: String, params: JSON, peer: DemoPeer?): JSON {
    if (name !in said && name !in updates && name !in setOf("photo.list", "photo.get", "os.check") && content.json["firmware"][name].isNull) throw DemoRefused("Unknown call", 404)
    if (name in moving) mayMove(d, peer) else if (!d.isReal && name !in everyones) throw DemoRefused("Only a real duck has this")
    if (!d.online) throw DemoRefused(AWAY)
    val result = try { if (name in moving) move(d, name, params) else change(d, care(d), name, params) } catch (no: DemoRefused) {
        said[name]?.let { note("operator", "warning", "$it did not work. ${no.text}", d) }
        throw no
    }
    val words = if (name in updates) "$name · ${result["outcome"].text}" else said[name]
    if (words != null) note("operator", "care", words, d)
    return result
}
private suspend fun DemoWorld.move(d: DemoDuck, name: String, params: JSON): JSON {
    d.finish()
    d.games = emptyMap()
    when (name) {
        "robot.enable" -> if (params["on"].bool ?: true) rise(d) else d.started = false
        "robot.init" -> rise(d)
        "robot.rest" -> { d.sitting = true; clock.sleep(1.6); d.started = false }
        "robot.relax" -> { d.limp = true; disarm(d, "The motors are off") }
        "robot.rebootMotors" -> clock.sleep(1.2)
        "robot.shutdown" -> { d.sitting = true; clock.sleep(1.6); leaveNetwork(d, 25.0) }
        else -> leaveNetwork(d, 12.0)
    }
    return json("accepted" to true)
}
private suspend fun DemoWorld.change(d: DemoDuck, f: DemoFirmware, name: String, params: JSON): JSON {
    val wall = clock.wall.rounded()
    fun text(key: String) = params[key].string ?: ""
    /** Rows that name the same thing as the call. */
    fun same(key: String) = { row: JSON -> row[key] == params[key] }
    when (name) {
        "robot.health" -> return liveJSON(d, null, detailed = false)["health"].let { if (d.isReal) f[name].with(it.fields.orEmpty()) else it }
        "robot.vetbook" -> {
            if (d.isReal) return f[name]
            val up = maxOf(1.0, now - began)
            val life = json(
                "powered_s" to up, "walking_s" to up * 0.3, "standing_s" to up * 0.7, "sitting_s" to 0, "theremin_s" to 0, "distance_m" to up * 0.03, "turned_rad" to up * 0.05,
                "boots" to 1, "sit_downs" to 0, "stand_ups" to 0, "skills" to json(), "tallies" to json("sounds" to 0),
            )
            return json("schema" to 1, "opened" to (wall - up).rounded(), "life" to life, "motors" to emptyList<JSON>(), "events" to emptyList<JSON>())
        }
        "robot.vetbookNote" -> f.change("robot.vetbook", "events" to f["robot.vetbook"]["events"].array.orEmpty() + json("at" to wall, "kind" to "note", "text" to text("text")))
        "vetbook.share" -> {
            clock.sleep(1.5)
            return json("url" to "$demoAddress/lifetime", "image" to "", "dataset" to "demo-pond/lifetime", "card" to "walker", "listed" to (params["listed"].bool ?: false), "pending" to false)
        }
        "map.wipe" -> { val n = d.map.stops.size; d.map.wipe(); d.places = emptyList(); d.sightings = emptyList(); return json("keyframes" to n) }
        "map.status" -> return f[name].with("state" to json("collecting" to d.collecting, "keyframes" to d.map.stops.size))

        "system.info" -> return f[name].with("uptime_seconds" to (18_400 + now - began).rounded())
        "system.setName" -> { f.change("system.info", "name" to params["name"]); return json("name" to params["name"]) }
        "system.setLooks" -> { f.change("system.info", "looks" to params); return params }
        "system.logs" -> {
            val own = f[name].with("unit" to params["unit"])
            return if (text("unit") == "robotd.service") own else own.with("lines" to listOf("${text("unit").replace(".service", "")} 1.4.0 started", "ready"))
        }

        "net.scan" -> clock.sleep(1.4)
        "net.connect" -> {
            clock.sleep(2.0)
            val network = f["net.scan"]["networks"].array?.firstOrNull(same("ssid")) ?: throw DemoRefused("Nothing was found.")
            // Eight letters is the shortest password such a network can have.
            if (network["security"].string != "open" && !(network["saved"].bool == true && params["psk"].isNull) && text("psk").letters < 8) throw DemoRefused("The password is wrong.")
            f.edit("net.scan", "networks", same("ssid"), "saved" to true)
            f.change("net.status", "ssid" to params["ssid"], "signal" to network["signal"])
            return json("outcome" to "connected")
        }
        "net.forget" -> { f.edit("net.scan", "networks", same("ssid"), "saved" to false); return json("removed" to true) }
        "telemetry.set" -> return json("enabled" to params["enabled"], "active" to params["enabled"]).also { f.answers["telemetry.status"] = it }
        "account.login" -> {
            val page = "$demoAddress/device"
            val login = json("user_code" to "DUCK-2026", "verification_uri" to page, "verification_uri_complete" to "$page?user_code=DUCK-2026", "expires_in" to 900, "interval" to 5)
            f.change("account.status", "login" to login)
            return login
        }
        "account.logout" -> {
            val was = f["account.status"]["account"]["username"]
            f.answers["account.status"] = json("account" to null, "login" to null, "last_error" to null)
            return json("was" to was)
        }

        "pad.bind" -> { val none = params["skill"].isNull; f.edit("pad.bindings", "bindings", same("button"), "skill" to if (none) "" else params["skill"], "overridden" to !none) }
        "pad.forget" -> {
            f.change("pad.status", "pads" to f["pad.status"]["pads"].array.orEmpty().filter { it["mac"].string?.lowercase() != text("mac").lowercase() })
            return json("removed" to true)
        }
        "pad.pair" -> {
            clock.sleep(3.0)
            val pad = json("mac" to "02:00:5e:00:53:10", "name" to "Xbox Wireless Controller", "paired" to true, "trusted" to true, "connected" to true, "battery" to json("level" to "medium", "charging" to false))
            f.change("pad.status", "pads" to listOf(pad))
            return json("outcome" to "paired", "pad" to pad)
        }

        "robot.policies" -> return f[name].with("enabled" to d.started, "homed" to d.started, "sitting" to d.sitting)
        "robot.loadPolicy" -> {
            clock.sleep(1.5)
            val off = params["disable"].bool == true
            val slots = f["robot.policies"]["slots"].array.orEmpty().map {
                if (params["reset_all"].bool == true || it["slot"] == params["slot"]) it.with("overridden" to off, "origin" to if (off) null else "official", "path" to if (off) null else "/data/policies/${it["slot"].string ?: ""}.onnx") else it
            }
            f.change("robot.policies", "slots" to slots)
        }
        "robot.reloadPolicies" -> clock.sleep(1.5)
        "robot.setMode" -> { clock.sleep(2.0); f.change("robot.policies", "mode" to params["mode"]); f.answers["robot.mode"] = json("mode" to params["mode"]) }
        "robot.setSkill" -> {
            clock.sleep(1.2)
            f.edit("robot.skills", "skills", same("name"), *params.fields.orEmpty().toList().toTypedArray(), "overridden" to true)
            d.moves = d.moves.map { if (it.move.name == text("name")) it.copy(move = it.move.copy(trusted = false)) else it }
        }
        "robot.removeSkill" -> {
            if (f["robot.skills"]["skills"].array.orEmpty().none { it["name"] == params["name"] && it["overridden"].bool == true }) throw DemoRefused("Choose an existing skill or override")
            clock.sleep(1.2)
            f.edit("robot.skills", "skills", same("name"), "overridden" to false, "gain_ratio" to 1, "action_scale" to 1)
        }
        "policy.search" -> {
            clock.sleep(0.8)
            return json("models" to findMoves(text("query")).map { json("id" to repository(it), "description" to it["about"], "origin" to "community", "likes" to it["likes"], "downloads" to (it["likes"].double ?: 0.0) * 11) })
        }
        "policy.check", "detector.check", "update.check", "os.check" -> { clock.sleep(1.0); return f[if (name == "os.check") "os.status" else name] }
        "policy.install", "detector.install" -> {
            clock.sleep(4.0)
            val check = name.replace("install", "check")
            val old = f[check]["installed"]
            val new = params["version"].orNull ?: f[check]["available"]
            f.change(check, "installed" to new)
            return json("installed" to new, "previous" to old, "reloaded" to true)
        }

        "os.set" -> { f.answers["os.status"] = f["os.status"].with(params.fields.orEmpty()); return f["os.status"] }
        "os.apply", "os.switch" -> { leaveNetwork(d, 15.0); return json("started" to true) }
        in updates -> return update(f, name, params)

        "media.stream" -> if (text("action") == "start" || text("action") == "stop") throw DemoRefused("No trusted frame receiver configured")
        "nfc.write" -> { clock.sleep(2.0); return json("written" to true, "uid" to "04:a1:22:7c") }
        "nfc.read" -> clock.sleep(2.0)
        "photo.list" -> return json("photos" to f.photos.map { json("name" to it.name, "bytes" to 118_000, "taken_s" to it.taken) })
        "photo.get" -> {
            if (f.photos.none { it.name == text("name") }) throw DemoRefused("The robot did not send that photo")
            val small = params["preview"].bool ?: false
            clock.sleep(if (small) 0.3 else 1.2)
            f.photos = f.photos.map { if (it.name == text("name")) it.copy(loaded = it.loaded + small) else it }
            return json("name" to params["name"], "preview" to small)
        }
        "photo.delete" -> { f.photos = f.photos.filter { it.name != text("name") }; return json("deleted" to true) }
    }
    return f[name].orNull ?: json("accepted" to true)
}

private class Phase(val name: String, val from: Int, val to: Int)
private suspend fun DemoWorld.update(f: DemoFirmware, name: String, params: JSON): JSON {
    val part = params["component"].string ?: "daemon"
    val list = f["update.listInstalled"].array.orEmpty()
    fun version(active: Boolean) = list.firstOrNull { (it["active"].bool == true) == active }?.get("version")?.string
    val old = version(active = true) ?: ""
    val new = if (name == "update.rollback") version(active = false) ?: old else params["version"].string ?: f["update.check"]["candidate"].string ?: old
    if (params["dry_run"].bool == true) { clock.sleep(1.5); return json("outcome" to "dry_run_passed", "candidate" to new) }
    if (new == old) return json("outcome" to "already_current", "version" to old, "stale" to emptyList<String>())
    val phases = if (name == "update.apply") listOf(Phase("downloading", 0, 60), Phase("checking", 60, 70), Phase("installing", 70, 90), Phase("restarting", 90, 100))
    else listOf(Phase("installing", 0, 70), Phase("restarting", 70, 100))
    try {
        for (phase in phases) for (percent in phase.from..<phase.to step 5) {
            f.progress[part] = json("phase" to phase.name, "percent" to percent, "detail" to "$old → $new", "received" to clock.wall)
            clock.sleep(0.35)
        }
    } finally { f.progress.remove(part) }
    val wall = clock.wall.rounded()
    val log = f["update.log"].array.orEmpty()
    val added = if (list.any { it["version"].string == new }) emptyList() else listOf(json("version" to new, "active" to true, "golden" to false, "source_revision" to null))
    f.answers["update.listInstalled"] = JSON.of(added + list.map { it.with("active" to (it["version"].string == new)) })
    f.answers["update.status"] = JSON.of(f["update.status"].array.orEmpty().map { if (it["component"].string == part) it.with("installed" to new, "last_checked" to wall) else it })
    f.answers["update.log"] = JSON.of(listOf(json("at" to wall, "component" to part, "from" to old, "to" to new, "outcome" to json("kind" to "success"), "run" to 8 + log.size)) + log)
    f.change("update.check", "installed" to new, "state" to if (new == f["update.check"]["candidate"].string) "up_to_date" else "available")
    return json("outcome" to "applied", "from" to old, "to" to new)
}
private suspend fun DemoWorld.use(d: DemoDuck, body: JSON): JSON {
    if (!d.isReal) throw DemoRefused("Only a real duck has this")
    val policy = content.library.firstOrNull { it["id"] == body["id"] && it["slot"] == body["slot"] } ?: throw DemoRefused("Choose a compatible policy for this slot and driving mode")
    clock.sleep(2.0)
    val slot = body["slot"].string ?: ""
    val name = policy["name"].string ?: ""
    care(d).edit("robot.policies", "slots", { it["slot"].string == slot }, "path" to "/data/policies/library/$name.onnx", "origin" to "community", "overridden" to true)
    note("operator", "care", "Uses ${repository(policy)} for $slot", d)
    return json("text" to "${d.name} now uses $name for $slot")
}
/** A report for the makers of the robot, without anything private in it. */
private suspend fun DemoWorld.report(d: DemoDuck): JSON {
    if (!d.isReal) throw DemoRefused("Choose a real duck")
    if (!d.online) throw DemoRefused(AWAY)
    clock.sleep(2.0)
    val f = care(d)
    val parts = mapOf("greeting" to "hello", "health" to "robot.health", "services" to "system.services", "os_status" to "os.status", "policies" to "robot.policies", "mode" to "robot.mode")
    return json(
        "kind" to "microduck-report", "version" to 1, "source" to "quack-demo", "created_at" to Instant.ofEpochMilli((clock.wall * 1000).toLong()).truncatedTo(ChronoUnit.SECONDS).toString(),
        "robot" to parts.mapValues { f[it.value] }, "logs" to json("robotd.service" to f["system.logs"]["lines"]), "logs_previous_boot" to json(), "errors" to json(),
    )
}
