package technology.tiny.quack.kit

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.fold
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The map and telemetry against the dashboard of this repository, with its simulated duck. */
class MapLiveTests {
    private val api = API(localDashboard())

    /** A connected flock whose one duck is ours to move and whose map is watched. */
    private fun ready(body: suspend CoroutineScope.(Flock, String) -> Unit) = alone(300.0) {
        val flock = Flock(api, this)
        flock.start()
        try {
            until("connected", 40.0) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
            val id = flock.about[0].id
            flock.watch("map test", Sense.map)
            flock.rested(id)
            until("a map", 40.0) { flock.grids[id] != null && flock.duck(id)?.live?.map?.seen?.pose != null && flock.duck(id)?.ready == true }
            body(flock, id)
            stop(flock, id)
        } finally { flock.stop() }
    }
    private suspend fun stop(flock: Flock, id: String) {
        val before = flock.duck(id)!!.live.control.epoch
        flock.halt()
        // The answer comes before the next state does; until then the duck still looks ready.
        until("ready after Stop", 40.0) { flock.duck(id)?.let { it.live.control.epoch > before && it.ready } == true }
    }
    private suspend fun go(step: String, flock: Flock, id: String): String = flock.send("combo", mapOf("steps" to listOf(step))) { it.id == id }
    /** Only an agent with a model can name places, and a camera makes sightings, so the test writes them where the server keeps them. */
    private fun remember(sql: String) {
        val port = testDashboard().toHttpUrl().port
        val file = File(System.getProperty("java.io.tmpdir"), "quack-sim-$port/data/preview/memory.db")
        assertEquals(0, ProcessBuilder("/usr/bin/sqlite3", "-cmd", ".timeout 3000", file.path, sql).inheritIO().start().waitFor())
    }

    @Test fun sendsTheDuckToAPoint() = ready { flock, id ->
        fun spot() = MapStatus.pose(flock.duck(id)!!, flock.grids[id])!!.spot
        // Somewhere half a metre away that is open floor in the pretend room.
        val goal = MapSpot(if (spot().x > 0) spot().x - 0.5 else spot().x + 0.5, spot().y)
        val said = go(MapTrip.step(goal), flock, id)
        assertTrue(said, "Combo started" in said && "go to" in said)
        until("a route", 40.0) { MapTrip.length(flock.duck(id)?.live?.map?.route ?: emptyList()) > 0.1 }
        assertNotNull(flock.duck(id)?.live?.control?.combo)
        // A second trip takes the place of the first. The way back to the goal is the third.
        val away = go(MapTrip.step(MapSpot(goal.x, goal.y + 0.3)), flock, id)
        assertTrue(away, "Combo started" in away || "Next" in away)
        until("the second trip", 40.0) { flock.duck(id)?.live?.control?.combo?.steps?.singleOrNull()?.let { "%.2f".format(java.util.Locale.ROOT, goal.y + 0.3) in it } == true }
        val back = go(MapTrip.step(goal), flock, id)
        assertTrue(back, "Combo started" in back || "Next" in back)
        until("the third trip", 40.0) { flock.duck(id)?.live?.control?.combo?.steps?.singleOrNull()?.let { "%.2f".format(java.util.Locale.ROOT, goal.y + 0.3) !in it } == true }
        until("the end of the trip", 90.0) { flock.duck(id)?.live?.control?.combo == null }
        assertTrue("${spot()} is far from $goal", spot().distance(goal) < 0.25)
    }
    @Test fun looksAroundExploresAndWanders() = ready { flock, id ->
        go(MapTrip.lookAround, flock, id).let { assertTrue(it, "look all around" in it) }
        stop(flock, id)
        go(MapTrip.explore, flock, id).let { assertTrue(it, "explore" in it) }
        stop(flock, id)
        flock.send("play", mapOf("name" to "solo", "on" to true, "alone" to true)) { it.id == id }
        until("wandering", 40.0) { GameName.solo in flock.duck(id)!!.live.games }
        flock.send("play", mapOf("name" to "solo", "on" to false, "alone" to true)) { it.id == id }
        until("the end of wandering", 40.0) { flock.duck(id)!!.live.games.isEmpty() }
    }
    @Test fun placesAndSightingsAndForgetting() = ready { flock, id ->
        val now = System.currentTimeMillis() / 1000.0
        remember("""
            INSERT OR REPLACE INTO places VALUES ('$id','Kitchen door',0.4,0.3,$now);
            INSERT INTO sightings(duck,label,x,y,from_x,from_y,bearing,first,last,seen,score) VALUES ('$id','cat',-0.3,0.5,0,0,0,${now - 60},${now - 30},2,0.8);
        """.trimIndent())
        until("the place and the cat", 40.0, { flock.duck(id)?.live?.map }) { flock.duck(id)?.live?.map?.let { it.places.isNotEmpty() && it.sightings.isNotEmpty() } == true }
        val map = flock.duck(id)!!.live.map!!
        val kitchen = map.places[0]; val cat = map.sightings[0]
        assertTrue("$kitchen, $cat", kitchen.name == "Kitchen door" && kitchen.spot == MapSpot(0.4, 0.3) && cat.label == "cat")
        assertEquals(now - 30, cat.last, 1.0)
        // Both are found by name, and the dashboard says that name while the duck walks.
        go(MapTrip.step(kitchen), flock, id).let { assertTrue(it, "go to kitchen door" in it.lowercase()) }
        stop(flock, id)
        go(MapTrip.step(cat, map.sightings, map.places), flock, id).let { assertTrue(it, "go to the cat" in it) }
        flock.halt()

        assertNotNull(api.firmware(id, "map.wipe")["keyframes"].int)
        // The dashboard forgets places at once, and counts the stops with the duck's next reading. A state in between has the old count.
        until("an empty map", 40.0, { flock.duck(id)?.live?.map }) { flock.duck(id)?.live?.map?.let { it.places.isEmpty() && it.sightings.isEmpty() && (it.seen?.keyframes ?: 9) <= 1 } == true }
    }
    /** The preview's agent has no model and cannot name places. The app has to notice that instead of claiming it worked. */
    @Test fun namingAsksTheAgent() = ready { flock, id ->
        assertEquals("local", api.settings().agent?.current?.id)
        api.permit(SharedKind.messages)
        val parts = api.ask(MapTrip.name(MapSpot(0.2, 0.2), "desk", flock.about[0].name), flock.peer).fold(emptyList<Part>()) { all, part -> Part.add(part, all) }
        assertTrue(parts.isNotEmpty())
        assertTrue(flock.duck(id)?.live?.map?.places?.none { it.name == "desk" } == true)
    }
    @Test fun distancesAndDiagnostics() = ready { flock, id ->
        flock.watch("map test", Sense.depth); flock.watch("map test 2", Sense.diagnostics)
        until("distances", 40.0) { flock.duck(id)?.live?.let { it.depth?.seen != null && it.diagnostics != null } == true }
        val live = flock.duck(id)!!.live; val depth = live.depth!!.seen!!
        assertTrue(depth.rows == 8 && depth.cols == 8 && depth.nearest != null)
        assertNotNull(live.diagnostics!!["model"]["trunk_height_m"].double)
        assertTrue(live.safety?.lean != null && live.limbs[1].joints[2].measured != null)
        val readings = Readings().add(live, Clock.now())
        assertTrue(Readings.Value.entries.all { readings[it].isNotEmpty() })
    }
    @Test fun recordsAndReplays() = ready { flock, id ->
        val before = api.takes(id)
        api.takes(id, record = true)
        until("recording", 40.0) { flock.duck(id)?.live?.recording != null }
        assertTrue(failure { api.takes(id, record = true) } is QuackError)
        until("a second of it", 30.0) { (flock.duck(id)?.live?.recording ?: 0.0) > 1.3 }
        val after = api.takes(id, record = false)
        assertEquals(before.size + 1, after.size)
        val take = after.first { it !in before }
        val replay = api.replay(take, id)
        assertTrue(replay.frames.size > 2 && replay.frames[0].joints?.size == 15 && replay.length > 1 && replay.frames.last().spot != null)
        assertTrue(replay.duck(flock.about[0], 0.5).live.joints?.size == 15 && replay.chapters().isNotEmpty())
        val folder = Files.createTempDirectory("quack-takes").toFile()
        try { assertTrue(api.takeFile(take, id, folder).let { it.parentFile == folder && it.length() > 1000 }) } finally { folder.deleteRecursively() }
        assertEquals(before.size, api.delete(take = take.id, duck = id).size)
        assertTrue(failure { api.replay(take, id) } is QuackError)
    }
}
