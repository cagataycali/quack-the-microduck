package technology.tiny.quack.kit

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.withContext

/** One picture from a duck's camera: where it looked from and what lay about. Drawn away from the demo's clock. */
internal class DemoShot(val eye: DemoEye, val room: DemoRoom, val ball: DemoSpot? = null, val dot: DemoSpot? = null, val tags: List<DemoTag> = emptyList())

/** Something a duck recognises, how sure it is, and where in the room it is. */
internal class DemoFound(val seen: Seen, val score: Double, val x: Double, val y: Double)

/** Too small to recognise, or too far away. */
private const val SMALLEST = 0.004
private const val FARTHEST = 4.2

/**
 * What a duck recognises in its picture, found from the room itself. Only what is really visible counts, so the boxes
 * always fit the picture.
 */
internal fun DemoShot.things(at: Double): List<DemoFound> {
    val out = mutableListOf<DemoFound>()
    room.things.forEachIndexed { n, thing ->
        if (hypot(thing.x - eye.x, thing.y - eye.y) >= FARTHEST) return@forEachIndexed
        var x0 = 1.0; var y0 = 1.0; var x1 = 0.0; var y1 = 0.0
        var asked = 0
        var found = 0
        for (solid in room.solids) if (solid.thing == n) for (p in solid.points) {
            asked += 1
            val v = eye.see(p[0], p[1], p[2])
            if (v.ahead <= 0.05 || !v.inside) continue
            // A line from the eye to this point that meets nothing else first.
            val hit = room.meets(eye.x, eye.y, eye.z, p[0] - eye.x, p[1] - eye.y, p[2] - eye.z, 0.98)
            if (hit != null && hit.thing != n) continue
            found += 1
            x0 = min(x0, v.x); y0 = min(y0, v.y); x1 = max(x1, v.x); y1 = max(y1, v.y)
        }
        if (found <= 3 || found.toDouble() / asked <= 0.12) return@forEachIndexed
        val size = (x1 - x0) * (y1 - y0)
        if (size <= SMALLEST) return@forEachIndexed
        // A detector is surer of what is large and whole, and never quite sure.
        val score = (min(0.94, 0.52 + 0.6 * sqrt(size) + 0.25 * found / asked + 0.015 * sin(at * 0.8 + n)) * 100).rounded() / 100
        out += DemoFound(Seen(thing.label, listOf(x0, y0, x1, y1).map { (it * 1000).rounded() / 1000 }, score), score, thing.x, thing.y)
    }
    return out.sortedByDescending { it.score }.take(6)
}

internal fun DemoWorld.shot(d: DemoDuck) = DemoShot(DemoEye.of(d), d.room, d.ball, if (GameName.laser in d.games) d.dot else null, DemoTag.all)

/** Recognises things a few times a second, and remembers where they are, as the dashboard does. */
internal fun DemoWorld.lookAround() {
    for (d in ducks) {
        if (!d.isReal || !d.online) continue
        val found = shot(d).things(now - began)
        d.sees = found.map { it.seen }
        if (!preferences.camera || beats % 15 != 0) continue
        for (one in found) if (one.score > 0.6) {
            // The same kind of thing close by is the same thing, seen once more.
            val known = d.sightings.indexOfFirst { it.label == one.seen.label && hypot(it.x - one.x, it.y - one.y) < 0.7 }
            d.sightings = if (known < 0) d.sightings + Sighting(one.seen.label, one.x, one.y, clock.wall)
            else d.sightings.mapIndexed { n, old -> if (n == known) old.copy(last = clock.wall) else old }
        }
    }
}

/** What to look for by name in the camera, and since when. */
internal class DemoLook(val words: List<String> = emptyList(), val since: Double = Double.NEGATIVE_INFINITY)

/** What the dashboard's finder says. It takes a moment for new words, and it starts again once the duck has walked. */
internal fun DemoWorld.foundJSON(d: DemoDuck): JSON {
    val words = d.look.words
    val looks = now - d.look.since < 1.2 || !d.online
    val boxes = if (looks) emptyList() else d.sees.mapNotNull { one ->
        val name = if (words.isEmpty()) one.label else words.firstOrNull { one.label.contains(it, ignoreCase = true) || it.contains(one.label, ignoreCase = true) }
        name?.let { json("label" to it, "box" to one.box) }
    }
    return json("words" to words, "state" to if (looks) "looking" else "ok", "boxes" to boxes, "age_ms" to if (looks) null else 640, "moved" to (!looks && d.isWalking))
}
internal fun DemoWorld.lookAnswer(r: DemoRequest): JSON {
    val typed = r.body["words"].strings?.takeIf { it.size <= 20 && r.body.fields?.size == 1 } ?: throw DemoRefused("Invalid request", 422)
    val d = need(r.path.getOrNull(1) ?: "")
    if (!d.isReal) throw DemoRefused("Looking for things by name is not set up for this duck")
    val words = typed.map { word -> word.map { if (it in "<>|" || it.isISOControl()) ' ' else it }.joinToString("").trim().replace(Regex("\\s+"), " ") }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    if (words.any { it.length > 60 }) throw DemoRefused("Use at most 60 characters for one thing")
    if (words.size > 6) throw DemoRefused("Look for at most 6 things at once")
    d.look = DemoLook(words, now)
    return foundJSON(d)
}

/** Takes a picture now and keeps it under a new key. */
internal fun DemoWorld.keep(d: DemoDuck): Picture {
    val key = random.key()
    store.pictures[key] = shot(d)
    return Picture(key, d.name)
}
/** Drawing takes a few milliseconds, which the ducks need not wait for. */
internal suspend fun DemoWorld.draw(shot: DemoShot, wide: Int): ByteArray {
    val painter = DemoTransport.painter ?: throw DemoRefused("No fresh camera frame", 503)
    return withContext(clock.aside) { shot.jpeg(painter, wide) }
}

/** Sends a picture each time the app asks for the next one, about ten a second. */
internal suspend fun DemoWorld.video(line: DemoLine, id: String) {
    val d = duck(id) ?: ducks.firstOrNull().takeIf { id.isEmpty() } ?: return line.end(1013)
    var last = Double.NEGATIVE_INFINITY
    while (true) {
        val frame = clock.within(5.0) { line.inbox.next() } ?: break
        val tags = frame == SocketFrame.Text("tags")
        if (!tags && frame != SocketFrame.Text("next")) return line.end(1008)
        // The server closes with 1013 when there is no picture.
        if (!d.isReal || !d.online || d !in ducks) { clock.sleep(1.5); break }
        while (now - last < 0.095) if (!nextBeat()) return
        last = now
        val picture = try { draw(shot(d), 640) } catch (_: DemoRefused) { break }
        if (tags) line.tell(DemoTag.header(clock.wall))
        line.tell(picture)
    }
    line.end(1013)
}
