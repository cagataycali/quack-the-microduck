package technology.tiny.quack.kit

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.withContext

/** One picture from a duck's camera: where it looked from and what lay about. Drawn away from the demo's clock. */
internal class DemoShot(val eye: DemoEye, val room: DemoRoom, val ball: DemoSpot? = null, val dot: DemoSpot? = null)

/** Something a duck recognises, and where in the room it is. */
internal class DemoFound(val seen: Seen, val x: Double, val y: Double)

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
        val score = min(0.94, 0.52 + 0.6 * sqrt(size) + 0.25 * found / asked + 0.015 * sin(at * 0.8 + n))
        out += DemoFound(Seen(thing.label, listOf(x0, y0, x1, y1).map { (it * 1000).rounded() / 1000 }, (score * 100).rounded() / 100), thing.x, thing.y)
    }
    return out.sortedByDescending { it.seen.score }.take(6)
}

internal fun DemoWorld.shot(d: DemoDuck) = DemoShot(DemoEye.of(d), d.room, d.ball, if (GameName.laser in d.games) d.dot else null)

/** Recognises things a few times a second, and remembers where they are, as the dashboard does. */
internal fun DemoWorld.lookAround() {
    for (d in ducks) {
        if (!d.isReal || !d.online) continue
        val found = shot(d).things(now - began)
        d.sees = found.map { it.seen }
        if (!preferences.camera || beats % 15 != 0) continue
        for (one in found) if (one.seen.score > 0.6) {
            // The same kind of thing close by is the same thing, seen once more.
            val known = d.sightings.indexOfFirst { it.label == one.seen.label && hypot(it.x - one.x, it.y - one.y) < 0.7 }
            d.sightings = if (known < 0) d.sightings + Sighting(one.seen.label, one.x, one.y, clock.wall)
            else d.sightings.mapIndexed { n, old -> if (n == known) old.copy(last = clock.wall) else old }
        }
    }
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
        if (frame != SocketFrame.Text("next")) return line.end(1008)
        // The server closes with 1013 when there is no picture.
        if (!d.isReal || !d.online || d !in ducks) { clock.sleep(1.5); break }
        while (now - last < 0.095) if (!nextBeat()) return
        last = now
        line.tell(try { draw(shot(d), 640) } catch (_: DemoRefused) { break })
    }
    line.end(1013)
}
