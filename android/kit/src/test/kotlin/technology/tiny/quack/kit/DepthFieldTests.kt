package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every number here came out of the web page's own `distance.ts` for the same frame. */
class DepthFieldTests {
    private val mm = List(64) { if (it % 11 == 0) null else 300.0 + 37 * (it * 29 % 53) }
    private val at = List(64) { if (it % 13 == 5 || it % 11 == 0) null else DepthSpot(0.2 + 0.08 * (it % 8), 0.15 + 0.09 * (it / 8)) }
    private val seen = Depth(8, 8, mm, at)
    private val field = seen.field(4.0 / 3)!!
    private fun same(expected: List<Double?>, now: List<Double?>) = assertEquals(expected, now.map { v -> v?.let { Math.round(it * 1000) / 1000.0 } })

    @Test fun placesCountInHeights() {
        assertEquals(54, field.hits.size)
        assertEquals(DepthField.Hit(1, 1373.0, 0.28 * 4 / 3, 0.15), field.hits[0])
        assertEquals(0.106667, field.gap, 1e-6)
    }
    @Test fun measuresBetweenItsZones() {
        val spots = listOf(0.6 to 0.5, 0.3 to 0.2, 0.2 to 0.12, 1.05 to 0.8, 0.05 to 0.5, 1.2 to 0.95).map { (x, y) -> field.measure(x, y)!! }
        same(listOf(1003.820, 1262.714, 1161.614, 1308.204, 1012.217, 1225.0), spots.map { it.mm })
        same(listOf(1.0, 1.0, 0.0, 0.221, 0.0, 0.0), spots.map { it.sure })
        assertNull("Far from every zone", field.measure(5.0, 5.0))
    }
    @Test fun aBoxHasTheDistanceOfWhatIsInIt() {
        val boxes = listOf(listOf(0.3, 0.3, 0.6, 0.6), listOf(0.41, 0.46, 0.43, 0.47), listOf(0.0, 0.0, 0.1, 0.1), listOf(0.5, 0.2, 0.9, 0.9), listOf(0.77, 0.1, 0.8, 0.3))
        same(listOf(929.0, 1011.815, null, 929.0, 1061.555), boxes.map(field::inBox))
        assertNull("No box", field.inBox(emptyList()))
    }
    @Test fun aNumberForEachNinth() {
        val all = field.ninths()
        assertEquals((0..8).toList(), all.map { it.key })
        same(listOf(485.0, 522.0, 707.0, 559.0, 596.0, 633.0, 818.0, 300.0, 1225.0), all.map { it.mm })
        same(listOf(0.373, 0.693, 0.971, 0.373, 0.693, 0.949, 0.373, 0.693, 0.942), all.map { it.x })
        same(listOf(0.24, 0.253, 0.222, 0.51, 0.499, 0.528, 0.726, 0.735, 0.75), all.map { it.y })
    }
    @Test fun theWashIsStrongerWhereThingsAreNear() {
        val wash = field.wash(12, 9)
        val web = listOf(
            0, 0, 0, 0, 2, 1, 0, 0, 0, 0, 0, 0, 0, 0, 13, 30, 36, 32, 36, 33, 30, 17, 0, 0, 0, 0, 26, 27, 30, 26, 30, 33, 30, 23, 0, 0, 0, 3, 33, 30, 31, 27, 25, 25, 26, 8, 0, 0, 0, 2, 30, 26, 29, 31, 28, 29, 28, 15,
            0, 0, 0, 2, 24, 22, 23, 26, 34, 38, 32, 14, 0, 0, 0, 1, 26, 22, 23, 25, 36, 40, 29, 6, 0, 0, 0, 0, 4, 2, 12, 17, 18, 19, 11, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
        )
        assertEquals(web, wash.map { it ushr 24 })
        assertTrue(wash.all { it == 0 || it and 0xFFFFFF == 0x184EFF })
        val near = Depth(8, 8, List(64) { 80.0 }, List(64) { DepthSpot(it % 8 / 7.0, it / 8 / 7.0) }).field(1.0)!!
        assertEquals("Right in front of the beak it covers no more than 28 %", 72, near.wash(8, 8).maxOf { it ushr 24 })
    }
    @Test fun smallChangesComeInSlowly() {
        val next = seen.copy(mm = mm.mapIndexed { i, v -> if (i == 1) null else if (i == 11) 500.0 else v?.let { if (i % 2 == 1) it + 30 else it * 1.2 } })
        same(listOf(null, null, 582.0, 1564.0, 804.0, 1749.0, 1026.0, 1934.0, 1248.0, 2119.0, 1470.0, 500.0, 1692.0, 528.0, 1914.0, 713.0), next.settled(seen).mm.take(16))
        assertEquals(seen, seen.settled(null))
        assertEquals("A sensor of another size starts anew", seen, seen.settled(Depth(1, 1, listOf(5.0))))
    }
    @Test fun withoutPlacesThereIsNothingToDraw() {
        assertNull(seen.copy(at = null).field(1.0))
        assertNull(seen.copy(mm = mm.map { null }).field(1.0))
        assertNull("Zones that lie on each other", seen.copy(at = at.map { DepthSpot(0.5, 0.5) }).field(1.0))
        assertNull("Too few rows", seen.copy(rows = 9).field(1.0))
    }

    private fun read(at: String) = JSON.parse("""{"rows": 1, "cols": 3, "mm": [400, null, 90]$at}""")!!.read(Depth)!!.at
    @Test fun readsThePlaces() {
        assertEquals(listOf(DepthSpot(0.25, 0.5), null, null), read(""", "at": [[0.25, 0.5], null, [1]]"""))
        for (none in listOf("", """, "at": null""", """, "at": 4""")) assertNull(none, read(none))
        assertNull("One place too few would put every distance after it somewhere else", read(""", "at": [[0, 0], null]"""))
    }
    /** The practice camera's distances lie where its picture shows those things. */
    @Test fun theDemoHasPlacesToo() {
        val world = DemoTime()
        val api = API(Dashboard.demo, DemoTransport(world))
        val depth = world.run {
            val socket = api.socket("/ws")
            socket.send(SocketFrame.Text(json("select" to listOf("biscuit")).line)); socket.send(SocketFrame.Text(json("watch" to listOf("depth")).line))
            var found: Depth? = null
            while (found == null) found = JSON.parse((socket.receive() as SocketFrame.Text).text)!!["ducks"]["biscuit"]["depth"].read(Sensor.of(Depth))?.seen
            socket.close(); found
        }
        val field = assertNotNull(depth.at).let { depth.field(4.0 / 3)!! }
        assertTrue("${field.hits.size}", field.hits.size > 20 && field.hits.all { it.x in 0.0..4.0 / 3 && it.y in 0.0..1.0 })
        val rows = field.hits.groupBy { it.zone / 8 }.toSortedMap().values.map { row -> row.sumOf { it.y } / row.size }
        assertEquals("The upper rows are higher in the picture", rows.sorted(), rows)
        val first = field.hits.filter { it.zone / 8 == field.hits[0].zone / 8 }.map { it.x }
        assertEquals("and the left ones further left", first.sorted(), first)
    }
}
