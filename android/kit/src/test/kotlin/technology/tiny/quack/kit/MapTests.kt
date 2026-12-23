package technology.tiny.quack.kit

import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.GeneralPath
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun near(a: Double, b: Double, slack: Double = 1e-6) = abs(a - b) <= slack
private fun json(text: String) = JSON.parse(text)!!
private fun sighting(label: String, x: Double, y: Double, last: Double = 0.0) = Sighting(label, x, y, last)
/** A map from drawn rows, the top row first as a person reads it. */
private fun grid(vararg rows: String, res: Double = 0.1, origin: List<Double> = listOf(0.0, 0.0)) =
    Grid(res, origin, rows[0].length, rows.size, rows.reversed().joinToString(""))
private fun duck(text: String) = Duck(About("d", "Sky", mode = Mode.robot), json(text).read(Live)!!)
/** The signed area of an outline: positive when it runs around its inside with the left hand on it. */
private fun area(loop: List<MapPoint>) = (loop + loop[0]).zipWithNext { a, b -> (a.x * b.y - b.x * a.y) / 2 }.sum()

class MapCameraTests {
    private val view = MapViewport(MapSize(400.0, 800.0), top = 100.0, bottom = 300.0)

    @Test fun screenAndMetresAgree() {
        val camera = MapCamera(1.0, -2.0, 50.0)
        assertEquals(MapPoint(200.0, 300.0), camera.point(MapSpot(1.0, -2.0), view))
        // Up on the map is up on the screen, where y grows downward.
        assertEquals(250.0, camera.point(MapSpot(1.0, -1.0), view).y, 0.0)
        for (p in listOf(MapPoint(0.0, 0.0), MapPoint(399.0, 20.0), MapPoint(123.0, 640.0))) {
            val back = camera.point(camera.spot(p, view), view)
            assertTrue(near(back.x, p.x) && near(back.y, p.y))
        }
    }
    @Test fun zoomKeepsTheSpotUnderTheFinger() {
        val camera = MapCamera(0.3, 0.7, 60.0); val finger = MapPoint(90.0, 480.0)
        val before = camera.spot(finger, view)
        for (factor in listOf(0.01, 0.5, 1.7, 400.0)) {
            val after = camera.zoomed(factor, finger, view)
            assertTrue(after.scale in MapCamera.scales)
            val spot = after.spot(finger, view)
            assertTrue(near(spot.x, before.x, 1e-9) && near(spot.y, before.y, 1e-9))
        }
    }
    @Test fun fitsBesideTheBars() {
        val area = MapArea(-3.0, -1.0, 5.0, 2.0)
        val rect = MapCamera.fitting(area, view).rect(area, view)
        assertTrue(rect.x >= -1e-6 && rect.right <= 400 + 1e-6 && rect.y >= 100 - 1e-6 && rect.bottom <= 500 + 1e-6)
        val beside = MapViewport(MapSize(400.0, 800.0), leading = 10.0, trailing = 90.0)
        assertTrue(MapCamera.fitting(area, beside).rect(area, beside).right <= 310 + 1e-6)
        assertEquals(160.0, MapCamera.fitting(MapArea(MapSpot(0.0, 0.0), 0.1), view, closest = 160.0).scale, 0.0)
    }
    @Test fun draggingAndKeeping() {
        assertEquals(MapCamera(-0.5, 0.5, 100.0), MapCamera(0.0, 0.0, 100.0).moved(50.0, 50.0))
        val kept = MapCamera(90.0, -90.0, 10.0).kept(MapArea(0.0, 0.0, 4.0, 4.0))
        assertTrue(kept.x == 4.0 && kept.y == 0.0)
    }
    @Test fun rulerIsRound() {
        for (scale in listOf(6.0, 31.0, 80.0, 200.0, 900.0)) {
            val r = MapCamera(scale = scale).ruler(120.0)
            assertTrue(r.points <= 120 && r.points > 40 && near(r.points, r.metres * scale))
        }
        assertEquals("50 cm", MapLength.ruler(0.5))
        assertEquals("2 m", MapLength.ruler(2.0))
    }
    @Test fun seenAreaInMetres() {
        val g = grid("???????", "???????", "???.???", "???????", "???????", origin = listOf(-1.0, 2.0))
        val a = g.area
        // Three cells of room (0.3 m) around the one seen cell at column 3, row 2.
        assertTrue(near(a.minX, -1.0) && near(a.maxX, -0.3) && near(a.minY, 1.9) && near(a.maxY, 2.6))
        assertTrue(g.hasSeen && !grid("??", "??").hasSeen)
        assertEquals(Grid.Cell.floor, g.kind(MapSpot(-0.65, 2.25)))
        assertEquals(Grid.Cell.unseen, g.kind(MapSpot(40.0, 40.0)))
        assertEquals(Grid.Cell.unseen, g.kind(MapSpot(1e300, -1e300)))
    }
}

class MapTraceTests {
    @Test fun aRoomHasTwoOutlines() {
        val g = grid("#######", "#.....#", "#.....#", "#.....#", "#######")
        val walls = MapTrace.walls(g, 0..6, 0..4)
        assertEquals(2, walls.size)
        // The outer one runs around the wall and the inner one around the hole, so they turn opposite ways.
        val areas = walls.map(::area).sorted()
        assertTrue(areas[0] < 0 && areas[1] > 0)
        assertTrue(areas[1] > 30 && areas[1] < 40 && -areas[0] > 11 && -areas[0] < 18)
        assertEquals(1, MapTrace.floor(g, 0..6, 0..4).size)
    }
    @Test fun oneCellStaysAndAStairIsOneWall() {
        assertEquals(1, MapTrace.walls(grid("???", "?#?", "???"), 0..2, 0..2).size)
        assertEquals(1, MapTrace.walls(grid("#????", "?#???", "??#??", "???#?", "????#"), 0..4, 0..4).size)
        assertTrue(MapTrace.walls(grid("???", "???"), 0..2, 0..1).isEmpty())
    }
    @Test fun outlinesStayWhereTheCellIs() {
        val loop = MapTrace.walls(grid("?????", "?????", "???#?", "?????", "?????"), 0..4, 0..4)[0]
        assertTrue(near(loop.map { it.x }.average(), 3.5, 0.01) && near(loop.map { it.y }.average(), 2.5, 0.01))
    }
    /** Paints with this computer's own graphics, as the phone does with its. */
    private fun paint(sheet: MapPicture.Sheet): BufferedImage {
        val image = BufferedImage(sheet.width, sheet.height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        for ((loops, color) in listOf(sheet.floor to Color.GREEN, sheet.walls to Color.BLACK)) {
            val path = GeneralPath(GeneralPath.WIND_EVEN_ODD)
            MapTrace.path(loops, object : MapPen {
                override fun move(x: Double, y: Double) = path.moveTo(x, y)
                override fun curve(controlX: Double, controlY: Double, x: Double, y: Double) = path.quadTo(controlX, controlY, x, y)
                override fun close() = path.closePath()
            })
            g.color = color; g.fill(path)
        }
        g.dispose()
        return image
    }
    @Test fun drawsTheRealGrid() {
        val g = (Packet.parse(fixture("grid.json")) as Packet.Map).grid
        val picture = MapPicture.draw(g, paint = ::paint)!!
        assertEquals(g.area, picture.area)
        assertTrue(picture.image.width in 301..2048)
        assertTrue(near(picture.image.width.toDouble() / picture.image.height, g.area.width / g.area.height, 0.01))
        assertNull(MapPicture.draw(grid("??", "??"), paint = ::paint))
        val other = Grid(g.res, g.origin, g.width, g.height, g.cells.copyOf(), g.keyframes, Pose(9.0, 9.0, 0.0))
        assertEquals(MapPicture.Key(g, true), MapPicture.Key(other, true))
        assertNotEquals(MapPicture.Key(g, true), MapPicture.Key(g, false))
    }
    @Test fun thePictureStandsUpright() {
        // A wall along the top and one lone cell at the lower left.
        val g = grid("########", "........", "........", "........", "#.......")
        val picture = MapPicture.draw(g, paint = ::paint)!!
        fun at(x: Double, y: Double): Int { // in metres
            val a = picture.area
            return picture.image.getRGB(((x - a.minX) / a.width * picture.image.width).toInt(), ((a.maxY - y) / a.height * picture.image.height).toInt())
        }
        assertEquals(Color.BLACK.rgb, at(0.45, 0.45))
        assertEquals(Color.BLACK.rgb, at(0.05, 0.05))
        assertEquals(Color.GREEN.rgb, at(0.75, 0.05))
        assertEquals(0, at(-0.25, 0.25))
    }
    @Test fun aHugeMapStillFits() {
        val wide = MapPicture.draw(Grid(0.05, listOf(0.0, 0.0), 5000, 3, ".".repeat(15_000))) { it }!!.image
        assertTrue(wide.width in 1..2048 && wide.height >= 1)
    }
}

class MapLabelTests {
    @Test fun aCrowdedHomeKeepsRoomBetweenSymbols() {
        fun seen(label: String, x: Double, last: Double) = SightingGroup(Sighting(label, x, 0.0, last), 1)
        val all = listOf(seen("chair", 0.0, 30.0), seen("tv", 0.5, 20.0), seen("cat", 0.8, 10.0), seen("oven", 3.0, 5.0))
        assertEquals(4, SightingGroup.clear(all, 300.0).size)
        // From afar the cat stays although the furniture was seen later.
        assertEquals(setOf(all[2].id, all[3].id), SightingGroup.clear(all, 40.0))
        assertEquals("TV", all[1].title)
    }
    @Test fun namesNeverOverlap() {
        // A crowd like a living room full of chairs.
        val items = (0 until 60).map { i ->
            val a = i * 2.4; val r = 6 * sqrt(i.toDouble()) * 3
            MapLabels.Item("$i", MapPoint(200 + r * cos(a), 300 + r * sin(a)), MapSize(62.0, 15.0), rank = if (i < 4) 0 else 1)
        }
        val duck = MapBox(185.0, 285.0, 30.0, 30.0)
        val rects = MapLabels.place(items, listOf(duck)).values.toList()
        assertTrue(rects.size > 12)
        rects.forEachIndexed { i, a ->
            assertTrue(!a.intersects(duck))
            for (b in rects.drop(i + 1)) assertTrue(!a.intersects(b))
        }
    }
    @Test fun aLonelyNameStandsToTheRight() {
        val r = MapLabels.place(listOf(MapLabels.Item("a", MapPoint(50.0, 50.0), MapSize(40.0, 12.0))))["a"]!!
        assertTrue(r.x > 55 && near(r.midY, 50.0))
    }
    @Test fun placesComeFirst() {
        val size = MapSize(300.0, 200.0)
        val placed = MapLabels.place(listOf(MapLabels.Item("chair", MapPoint(0.0, 0.0), size, rank = 1), MapLabels.Item("kitchen", MapPoint(4.0, 0.0), size, rank = 0)))
        assertNotNull(placed["kitchen"])
    }
    @Test fun theSameThingsJoin() {
        val all = listOf(sighting("chair", 0.0, 0.0, 5.0), sighting("chair", 0.2, 0.0, 9.0), sighting("chair", 3.0, 0.0), sighting("cup", 0.1, 0.0))
        val groups = SightingGroup.groups(all, 0.4)
        assertTrue(groups.size == 3 && groups[0].count == 2 && groups[0].newest.last == 9.0 && groups[0].title == "Chair ×2")
        assertEquals(4, SightingGroup.groups(all, 0.0).size)
    }
    @Test fun aFingerFindsTheNearest() {
        val view = MapViewport(MapSize(400.0, 400.0)); val camera = MapCamera(scale = 100.0)
        val kitchen = Place("kitchen", 0.0, 0.0); val groups = SightingGroup.groups(listOf(sighting("cup", 0.05, 0.0)), 0.0)
        fun hit(x: Double, y: Double) = MapHit.find(MapPoint(x, y), camera, view, listOf(kitchen), groups, MapSpot(1.0, 1.0))
        assertEquals(MapHit.Place(kitchen), hit(201.0, 200.0))
        assertEquals(MapHit.Sighting(groups[0]), hit(209.0, 200.0))
        assertEquals(MapHit.Duck, hit(300.0, 104.0))
        assertNull(hit(20.0, 20.0))
    }
}

class MapWordTests {
    @Test fun statusSaysWhy() {
        val g = grid("...", "...", "...")
        fun status(map: String, grid: Grid?) = MapStatus(duck("""{"online":true,"map":$map}"""), grid)
        assertEquals(MapStatus(MapStatus.Kind.lost, "Lost", "Someone carried it."), status("""{"seen":{"lost":"carried","keyframes":4}}""", g))
        assertEquals("Let it look around.", status("""{"seen":{"lost":"new reason"}}""", g).detail)
        assertEquals(MapStatus(MapStatus.Kind.looking, "Looking around", "1 stop"), status("""{"seen":{"collecting":true,"keyframes":1}}""", g))
        assertEquals("3 stops", status("""{"seen":{"keyframes":3}}""", g).title)
        assertEquals(MapStatus.Kind.empty, status("""{"seen":{"keyframes":0}}""", grid("??")).kind)
        assertEquals(MapStatus.Kind.waiting, status("""{"seen":null}""", null).kind)
        val stale = status("""{"seen":null,"age":12.4,"trouble":"No recent samples"}""", g)
        assertTrue(stale.title == "Stale" && "12 s old" in stale.detail)
        assertEquals(MapStatus(MapStatus.Kind.trouble, "No map", "Mapping is off"), status("""{"trouble":"mapping is off"}""", null))
        assertEquals("Asleep", MapStatus(duck("""{"online":false,"error":"Asleep"}"""), null).detail)
    }
    @Test fun aLostDuckIsNowhere() {
        val g = Grid(1.0, listOf(0.0, 0.0), 1, 1, ".", pose = Pose(7.0, 7.0, 0.0))
        assertNull(MapStatus.pose(duck("""{"online":true,"map":{"seen":{"lost":"boot"}}}"""), g))
        assertEquals(7.0, MapStatus.pose(duck("""{"online":true,"map":{"seen":{"keyframes":2}}}"""), g)?.x)
        assertEquals(1.0, MapStatus.pose(duck("""{"online":true,"map":{"seen":{"pose":{"x":1,"y":2,"yaw":0}}}}"""), g)?.x)
        assertNull(MapStatus.pose(duck("""{"online":true,"map":{"trouble":"x","seen":{"pose":{"x":1,"y":2,"yaw":0}}}}"""), g))
    }
    @Test fun agesAndLengths() {
        assertEquals(listOf("just now", "44 s ago", "5 min ago", "2 h ago"), listOf(-3.0, 44.0, 300.0, 7200.0).map { MapAge.words(it) })
        assertEquals(listOf("35 cm", "1.8 m", "1.0 m", "12 m"), listOf(0.353, 1.84, 0.999, 12.3).map(MapLength::words))
        assertEquals("1.20, −0.40", MapLength.coordinates(MapSpot(1.2, -0.4)))
        assertEquals("0.00, 0.00", MapLength.coordinates(MapSpot(-0.001, 0.0)))
        assertEquals(6.0, MapTrip.length(listOf(listOf(0.0, 0.0), listOf(3.0, 4.0), listOf(3.0, 5.0))), 1e-6)
        assertEquals(0.0, MapTrip.length(emptyList()), 0.0)
    }
    @Test fun stepsTheDashboardUnderstands() {
        assertEquals("go to 1.23 0.00", MapTrip.step(MapSpot(1.234, -0.001)))
        assertEquals("go to kitchen door", MapTrip.step(Place("Kitchen door", 1.0, 2.0)))
        for (odd in listOf("left", "3rd room", "the bed", "Zoé's desk", "kitchen,door", "a  b", "Küche", "x-1.2 y")) {
            assertEquals(odd, "go to 1.00 2.00", MapTrip.step(Place(odd, 1.0, 2.0)))
        }
        val cat = sighting("cat", 1.0, 1.0, 9.0); val old = sighting("cat", 2.0, 2.0, 3.0); val carrot = sighting("carrot", 3.0, 3.0, 12.0)
        assertEquals("go to cat", MapTrip.step(cat, listOf(old, cat), emptyList()))
        assertEquals("go to 2.00 2.00", MapTrip.step(old, listOf(old, cat), emptyList()))
        assertEquals("go to 1.00 1.00", MapTrip.step(cat, listOf(cat), listOf(Place("Cat bed", 0.0, 0.0))))
        val car = sighting("car", 1.0, 1.0, 9.0)
        assertEquals("go to 1.00 1.00", MapTrip.step(car, listOf(car, carrot), emptyList()))
    }
    @Test fun sentencesForTheAgent() {
        assertEquals("Name the spot at x 1.20, y -0.40 on Sky's map “my new desk”. Do not walk there.", MapTrip.name(MapSpot(1.2, -0.4), "  my \n “new” desk ", "Sky"))
        assertEquals(40, MapTrip.clean("a".repeat(60)).length)
    }
    @Test fun theNearestThing() {
        fun depth(vararg mm: Double?) = Depth(2, 4, mm.toList())
        assertEquals(DepthNearest(0.35, 6, "ahead, low down"), depth(null, null, null, null, 900.0, null, 350.0, 2000.0).nearest)
        assertEquals("to the left, high up", depth(200.0, null, null, null, 900.0, null, 350.0, 2000.0).nearest?.side)
        assertEquals(DepthNearest(0.59, 5, "ahead, low down"), depth(900.0, 900.0, 900.0, 900.0, 590.0, 600.0, 605.0, 595.0).nearest)
        assertNull(depth(null, null, null, null, null, null, null, null).nearest)
        assertNull(Depth(3, 4, listOf(1.0, 2.0)).nearest)
        assertTrue(Depth.nearness(80.0) == 1.0 && Depth.nearness(4000.0) == 0.0 && Depth.nearness(300.0) > Depth.nearness(900.0))
    }
    @Test fun neighbours() {
        val heard = json("""[{"id":43981,"rssi":-65,"singing":false},{"id":7,"rssi":null,"singing":true}]""").list(Heard)!!
        val flock = listOf(About("a", "Sky", beacon = 7), About("b", "Sun", beacon = 43981))
        assertEquals(listOf("nearby", "in range"), heard.map { it.nearness })
        assertEquals(listOf("Sun", "Duck 0007"), heard.map { it.name(flock, besides = "a") })
    }
}

class ReadingTests {
    @Test fun keepsAMinute() {
        var live = duck("""{"online":true,"loop":{"hz":50,"missed":0},"move":{"applied":[0.3,0.4,0],"requested":[0,0,0],"limited_by":[]},"health":{"battery":{"percent":80},"cpu_temp_c":41}}""").live
        var r = Readings()
        val start = 1000.0
        for (i in 0 until 200) r = r.add(live, start + i)
        assertEquals(62, r[Readings.Value.loop].size)
        assertEquals(0.5, r[Readings.Value.speed].last().value, 1e-9)
        assertTrue(r[Readings.Value.battery].all { it.run == 0 })
        // While offline nothing is added, and the line does not pretend to go on.
        live = live.copy(online = false)
        for (i in 200 until 210) r = r.add(live, start + i)
        assertEquals(start + 199, r[Readings.Value.loop].last().time, 0.0)
        live = live.copy(online = true)
        r = r.add(live, start + 210)
        assertEquals(1, r[Readings.Value.loop].last().run)
        r = r.add(live, start + 999)
        assertTrue(r[Readings.Value.loop].size <= 2)
        assertEquals(0.0..100.0, r.scale(Readings.Value.battery))
        assertTrue(r.scale(Readings.Value.speed).endInclusive >= 0.5)
    }
    @Test fun checkup() {
        assertEquals("Stand · 80% battery", Checkup(duck("""{"online":true,"policy":"stand","health":{"battery":{"percent":80}}}""")).detail)
        assertTrue(!Checkup(duck("""{"online":true,"safety":{"fallen":true}}""")).well)
        assertEquals("Motor 23 is silent", Checkup(duck("""{"online":true,"health":{"healthy":false,"reason":"Motor 23 is silent"}}""")).detail)
        assertEquals("Sky is offline", Checkup(duck("""{"online":false}""")).title)
    }
    @Test fun leanAndJoints() {
        assertEquals(0.0, duck("""{"safety":{"gravity":[0,0,-1]}}""").live.safety!!.lean!!.side, 0.0)
        val lean = duck("""{"safety":{"gravity":[0.5,-0.5,-0.707]}}""").live.safety!!.lean!!
        assertTrue(near(lean.front, 35.27, 0.1) && near(lean.side, 35.27, 0.1))
        val limbs = (Packet.parse(fixture("state.json")) as Packet.State).ducks["duck"]!!.limbs
        assertEquals(listOf(5, 5, 5), limbs.map { it.joints.size })
        assertTrue(limbs[1].joints[2].id == 7 && near(limbs[1].joints[2].measured!!, 20.0, 0.1) && limbs[0].joints[0].velocity == null)
    }
}

class ReplayTests {
    private val replay = Replay(Take("1-3", 1.0, 3.0), Replay.frames((0 until 30).joinToString(",", """{"name":"Sky","frames":[""", "]}") { i ->
        """{"t":${i / 10.0},"joints":[1],"pose":[${maxOf(0, i - 10) * 0.05},0,0],"body":[null,1,0,0,0],"policy":"${if (i < 10) "stand" else "walk"}","effect":${if (i >= 25) "\"yes\"" else "null"},"imu":{"gyro":[0,0]},"map_pose":null}"""
    }))
    @Test fun findsTheFrame() {
        assertEquals(listOf(0.0, 1.0, 2.9, 0.0), listOf(0.0, 1.05, 99.0, -1.0).map { replay.frame(it)?.t })
        val then = replay.duck(About("d", "Sky"), 2.0)
        assertTrue(then.live.policy == "walk" && then.live.simPose?.get(0) == 0.5 && then.live.simBody?.size == 5)
    }
    @Test fun tellsWhatHappened() {
        assertEquals(0.95, replay.walked, 0.01)
        val chapters = replay.chapters()
        assertEquals(listOf("Stand", "Walk", "Yes"), chapters.map { it.name })
        assertEquals(1.0, chapters[1].start, 0.0)
        assertEquals("1:15", Replay.clock(75.0))
    }
    @Test fun oddFramesAreReadAsFarAsTheyGo() {
        val odd = Replay.frames("""{"frames":[{"t":1,"joints":"none","pose":[1,null],"body":7,"policy":3,"battery":"full"}]}""").single()
        assertEquals(Take.Frame(1.0), odd)
        assertTrue(runCatching { Replay.frames("[]") }.exceptionOrNull() is QuackError)
    }
}
