package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagTests {
    /** What the dashboard sends before a picture of its test chart, without the numbers of the lane. */
    private val real = """{"frame_time": 5120.25, "frame_age_ms": 31.07, "unavailable": false, "wait_ms": 48.9, "apriltags": {"size": [480, 360], "tags": [
        {"id": 194, "corners_px": [[131.52, 250.54], [195.48, 250.54], [195.48, 314.44], [131.52, 314.44]], "center_px": [163.5, 282.49], "axes_px": null, "name": null, "distance_m": null},
        {"id": 198, "corners_px": [[27.52, 120.55], [91.48, 120.55], [91.48, 184.46], [27.52, 184.46]], "center_px": [59.5, 152.51], "axes_px": [[123.45, 152.51], [59.5, 88.59], [31.92, 148.26]], "name": "Sock basket", "distance_m": 0.45}],
        "lens_corrected": true, "lane": null, "issue": "incomplete"}}"""
    private fun tag(id: Int, x: Double = 100.0, name: String? = null, tip: Double? = null) = AprilTag(
        id, listOf(TagPoint(x - 9, 91.0), TagPoint(x + 9, 91.0), TagPoint(x + 9, 109.0), TagPoint(x - 9, 109.0)), TagPoint(x, 100.0), tip?.let { t -> List(3) { TagPoint(x + t, 100.0) } }, name,
    )
    private fun reading(vararg tags: AprilTag, width: Int = 640) = TagReading(width, 480, tags.toList())

    // Reading

    @Test fun readsWhatTheDashboardSends() {
        val all = JSON.parse(real)!!["apriltags"].read(TagReading)!!
        assertEquals(480 to 360, all.width to all.height)
        val (plain, basket) = all.tags
        assertTrue("$plain", plain.id == 194 && plain.axes == null && plain.name == null && plain.distance == null)
        assertTrue("$basket", basket.name == "Sock basket" && basket.distance == 0.45 && basket.axes!![2] == TagPoint(31.92, 148.26) && basket.corners[1] == TagPoint(91.48, 120.55))
    }
    @Test fun missingFieldsAreNoTrouble() {
        for (text in listOf("null", "{}", """{"tags": []}""", """{"size": [4]}""")) assertNull(text, JSON.parse(text)!!.read(TagReading))
        val all = JSON.parse("""{"size": [64, 48], "tags": [{"id": 3}, {"corners_px": [[0, 0], [2, 0], [2, 2], [0, 2]]}, {"id": 5, "corners_px": [[0, 0], [2, 0], [2, 2], [0, 2]], "axes_px": [[1, 1]]}]}""")!!.read(TagReading)!!
        assertEquals(listOf(5), all.tags.map { it.id })
        assertTrue(all.tags[0].center == TagPoint(1.0, 1.0) && all.tags[0].axes == null)
    }
    /** The practice camera says the same things in the same way. */
    @Test fun theDemoAnswersLikeTheDashboard() {
        val demo = DemoTag.header(5120.25)
        val whole = JSON.parse(real)!!
        assertEquals(emptyList<String>(), DemoShape.differences(DemoShape.of(whole), DemoShape.of(demo)))
        assertEquals(listOf(12 to null, 198 to "Sock basket"), demo["apriltags"].read(TagReading)!!.tags.map { it.id to it.name })
    }

    @Test fun theNearestTagIsMeant() {
        val all = reading(tag(5, x = 100.0), tag(7, x = 130.0))
        fun at(x: Double, y: Double = 100.0) = all.near(TagPoint(x, y), 24.0)?.id
        assertEquals(listOf(5, 5, 7, 7, null), listOf(at(80.0), at(114.0), at(116.0), at(154.0), at(155.0)))
        assertNull(at(100.0, 125.0))
        // A tag that fills the picture is meant wherever it is touched.
        val large = AprilTag(9, listOf(TagPoint(0.0, 0.0), TagPoint(400.0, 0.0), TagPoint(400.0, 400.0), TagPoint(0.0, 400.0)), TagPoint(200.0, 200.0))
        assertEquals(9, reading(large).near(TagPoint(60.0, 200.0), 24.0)?.id)
    }

    // Steady

    @Test fun theHeadAimsAtTheMiddleOfATag() {
        val all = reading(tag(1, 319.5), tag(2, 639.5), tag(3, -0.5))
        assertEquals("The middle, the right edge and the left one", listOf(0.0, 1.0, -1.0), all.tags.map { all.aim(it).x })
        assertEquals(201.0 / 480 - 1, all.aim(all.tags[0]).y, 1e-9)
    }
    @Test fun aTagThatOnePictureMissesStaysAMoment() {
        val first = TagReading.steady(null, reading(tag(5), tag(7)), 10.0)!!
        val missed = TagReading.steady(first, reading(tag(7)), 10.1)!!
        assertEquals(listOf(5 to true, 7 to false), missed.tags.map { it.id to it.late })
        // It counts from when it was last measured, not from the last picture.
        assertEquals(listOf(5 to true, 7 to false), TagReading.steady(missed, reading(tag(7)), 10.39)!!.tags.map { it.id to it.late })
        assertEquals(listOf(7), TagReading.steady(missed, reading(tag(7)), 10.41)!!.tags.map { it.id })
        val back = TagReading.steady(missed, reading(tag(5), tag(7)), 10.2)!!
        assertTrue(back.tags.none { it.late })
    }
    @Test fun aPictureWithoutAReadingKeepsTheTagsAMomentToo() {
        val first = TagReading.steady(null, reading(tag(5)), 10.0)
        assertEquals(listOf(true), TagReading.steady(first, null, 10.2)!!.tags.map { it.late })
        assertNull(TagReading.steady(first, null, 10.5))
        assertNull(TagReading.steady(null, null, 10.0))
    }
    @Test fun arrowsTurnHalfTheWayAndMoveWithTheirTag() {
        val first = TagReading.steady(null, reading(tag(5, tip = 40.0)), 10.0)
        val next = TagReading.steady(first, reading(tag(5, x = 200.0, tip = 20.0)), 10.1)!!.tags[0]
        assertEquals(TagPoint(230.0, 100.0), next.axes!![0])
        assertNull(TagReading.steady(first, reading(tag(5)), 10.1)!!.tags[0].axes)
    }
    @Test fun twoOfTheSameNumberKeepTheirPlaces() {
        val first = TagReading.steady(null, reading(tag(5, x = 100.0, tip = 40.0), tag(5, x = 300.0, tip = 20.0)), 10.0)
        val next = TagReading.steady(first, reading(tag(5, x = 301.0, tip = 20.0)), 10.1)!!.tags
        assertEquals(listOf(301.0 to false, 100.0 to true), next.map { it.center.x to it.late })
        assertEquals(TagPoint(321.0, 100.0), next[0].axes!![0])
    }
    @Test fun anotherSizeStartsAnew() {
        val first = TagReading.steady(null, reading(tag(5)), 10.0)
        assertEquals(listOf(7), TagReading.steady(first, reading(tag(7), width = 320), 10.1)!!.tags.map { it.id })
    }

    // Mentions

    private val basket = tag(198, name = "Sock basket")
    private val point = tag(110, name = "Waypoint 1")
    private val plain = tag(12)
    private fun toggled(draft: String, vararg tags: AprilTag) = tags.fold(draft, TagMention::toggle)

    @Test fun pickingAddsAtTheEnd() {
        assertEquals("Sock basket (tag 198) ", toggled("", basket))
        assertEquals("tag 12 ", toggled("", plain))
        assertEquals("go to Sock basket (tag 198) ", toggled("go to", basket))
        assertEquals("go to Sock basket (tag 198) ", toggled("go to ", basket))
        assertEquals("Sock basket (tag 198), Waypoint 1 (tag 110) ", toggled("", basket, point))
        assertEquals("look at tag 12, Sock basket (tag 198) ", toggled("look at ", plain, basket))
        assertEquals("tag 12 and Sock basket (tag 198) ", toggled("tag 12 and", basket))
    }
    @Test fun takingAwayLeavesTheRestAlone() {
        val both = toggled("", basket, point)
        assertEquals("Waypoint 1 (tag 110) ", toggled(both, basket))
        assertEquals("Sock basket (tag 198) ", toggled(both, point))
        assertEquals("", toggled(both, point, basket))
        assertEquals("go to ", toggled("go to ", basket, basket))
        assertEquals("go to Waypoint 1 (tag 110) ", toggled("go to ", basket, point, basket))
        assertEquals("go to Sock basket (tag 198) ", toggled("go to ", basket, point, point))
        assertEquals("Sock basket (tag 198), Waypoint 1 (tag 110) ", toggled("", basket, plain, point, plain))
        // This comma was typed.
        assertEquals("chirp, ", toggled("chirp, ", basket, basket))
        assertEquals("go to and chirp", toggled("go to Sock basket (tag 198) and chirp", basket))
    }
    @Test fun whatIsTypedByHandCountsToo() {
        val typed = "Turn to Sock basket (tag 198)"
        assertTrue(TagMention.has(typed, basket))
        assertEquals("Turn to ", toggled(typed, basket))
        assertEquals("Look: .", toggled("Look: tag 12.", plain))
        assertEquals("then ", toggled("tag 12, tag 12 then tag 12", plain))
        assertFalse(TagMention.has(TagMention.toggle(typed, basket), basket))
    }
    @Test fun oneNumberIsNotAnother() {
        val one = tag(1)
        for (other in listOf("tag 12", "Foo (tag 1)", "stag 1", "tag 1st", "")) assertFalse(other, TagMention.has(other, one))
        for (same in listOf("tag 1", "tag 1, tag 12", "tag 12 tag 1", "to tag 1.")) assertTrue(same, TagMention.has(same, one))
        assertEquals("tag 12 ", toggled("tag 1, tag 12 ", one))
        assertEquals("Foo (tag 1), tag 1 ", toggled("Foo (tag 1) ", one))
        assertFalse(TagMention.has("tag 198", basket))
    }
    @Test fun allOfThemGoAtOnce() {
        val draft = toggled("go to ", point, basket, plain) + "and chirp"
        assertEquals(listOf(110, 198, 12), TagMention.picked(draft, listOf(plain, basket, point, tag(1), basket)).map { it.id })
        assertEquals("go to and chirp", TagMention.clear(draft, listOf(plain, basket, point)))
        assertEquals("go to ", TagMention.clear("go to ", listOf(plain)))
    }
}
