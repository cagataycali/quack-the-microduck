package technology.tiny.quack.camera

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.kit.AprilTag
import technology.tiny.quack.kit.Seen
import technology.tiny.quack.kit.TagPoint

/** The marks over the camera: where the words go, how boxes glide, and which tags are picked. */
class MarksTests {
    private val room = Size(400f, 300f)
    private fun words(vararg tags: Rect, wide: Float = 100f) = TagWords.places(tags.toList(), tags.map { Size(wide, 20f) }, room)
    private fun tag(x: Float, y: Float) = Rect(x - 20, y - 20, x + 20, y + 20)

    @Test fun wordsStandBelowTheirTag() = assertEquals(listOf(Rect(150f, 126f, 250f, 146f)), words(tag(200f, 100f)))
    @Test fun wordsStayInThePicture() {
        assertEquals(0f, words(tag(10f, 100f))[0].left)
        assertEquals(400f, words(tag(390f, 100f))[0].right)
        val low = words(tag(200f, 270f))[0]
        assertTrue("Above it: $low", low.bottom < 250)
        assertEquals("Even when they are wider than it", 0f, words(tag(200f, 100f), wide = 500f)[0].left)
    }
    @Test fun wordsNeverLieOnEachOther() {
        val all = words(tag(200f, 100f), tag(230f, 100f), tag(260f, 100f), tag(210f, 120f))
        for ((i, a) in all.withIndex()) for (b in all.drop(i + 1)) assertFalse("$a and $b", a.overlaps(b))
    }
    private val button = Size(60f, 48f)
    private val open = Rect(0f, 0f, 400f, 300f)
    private fun buttons(vararg marks: Rect, low: Float = 300f, others: List<Rect> = emptyList()) = TagWords.buttons(marks.map { it.deflate(10f) }, marks.toList(), marks.map { button }, open.copy(bottom = low), others)
    @Test fun aButtonGoesWhereNothingCoversIt() {
        val mark = Rect(150f, 80f, 250f, 146f)
        assertEquals(listOf(Rect(170f, 146f, 230f, 194f)), buttons(mark))
        assertEquals("Above, when the controls begin right below", listOf(Rect(170f, 32f, 230f, 80f)), buttons(mark, low = 180f))
        assertEquals("Beside it, when something lies there too", listOf(Rect(240f, 89f, 300f, 137f)), buttons(mark, low = 180f, others = listOf(Rect(0f, 0f, 240f, 60f))))
        assertEquals("Above the controls, when the tag is under them", 180f, buttons(Rect(150f, 200f, 250f, 266f), low = 180f)[0].bottom)
        assertEquals("Never past the edge", 400f, buttons(Rect(380f, 80f, 420f, 146f))[0].right)
        val two = buttons(mark, Rect(160f, 90f, 260f, 156f))
        assertFalse("$two", two[0].overlaps(two[1]))
    }

    // Letters of 10 pixels, so a number needs 38 of the width and 16 of the height.
    private fun numbers(spots: List<Offset>, taken: List<Rect> = emptyList(), free: Rect = open) = DepthWords.places(spots, 0, 10f, taken, free)
    @Test fun theNearestNumberAlwaysHasAPlace() {
        val at = Offset(200f, 100f)
        assertEquals(listOf(0 to at), numbers(listOf(at)))
        assertEquals("Just clear of a tag", Offset(200f, 82f), numbers(listOf(at), taken = listOf(Rect(190f, 90f, 210f, 110f))).single().second)
        assertEquals("Under the controls it stands above them", 170f, numbers(listOf(Offset(200f, 290f)), free = open.copy(bottom = 180f)).single().second.y)
        assertEquals("Clear of a wide thing right above them, straight up", Offset(200f, 164f), numbers(listOf(at.copy(y = 290f)), taken = listOf(Rect(0f, 180f, 400f, 300f))).single().second)
        assertEquals("Anywhere, before it is hidden", Offset(272f, 60f), numbers(listOf(at.copy(y = 60f)), taken = listOf(Rect(0f, 0f, 240f, 300f))).single().second)
        assertEquals("With no room at all it stays", at, numbers(listOf(at), taken = listOf(open.inflate(50f))).single().second)
    }
    @Test fun aNumberThatHadToGoFarPointsBack() =
        assertEquals(listOf("", "", " ↓", " ↑", " →", " ←"), listOf(Offset.Zero, Offset(30f, 30f), Offset(20f, 90f), Offset(0f, -90f), Offset(90f, 20f), Offset(-90f, 0f)).map { DepthWords.arrow(it, 10f) })
    @Test fun otherNumbersGiveWay() {
        val near = Offset(200f, 100f)
        assertEquals("On a tag, on the nearest one, under the controls", listOf(0, 4), numbers(listOf(near, Offset(60f, 60f), Offset(220f, 105f), Offset(100f, 280f), Offset(300f, 100f)), taken = listOf(Rect(50f, 50f, 70f, 70f)), free = open.copy(bottom = 250f)).map { it.first })
    }
    @Test fun wordsSayHowFar() {
        val basket = AprilTag(198, emptyList(), TagPoint(1.0, 1.0), name = "Sock basket", distance = 0.393)
        assertEquals(listOf("198 Sock basket", "198 Sock basket · 39 cm", "12"), listOf(TagWords.of(basket), TagWords.of(basket, far = true), TagWords.of(basket.copy(id = 12, name = null, distance = null), far = true)))
        assertEquals(listOf("59 cm", "1.2 m"), listOf(593.0, 1240.0).map(CameraDepth::words))
    }
    @Test fun whatWasMissedFades() {
        assertEquals(1f, TagWords.fade(0.0, 0.4))
        assertEquals(0.75f, TagWords.fade(0.2, 0.4))
        assertEquals(0f, TagWords.fade(0.5, 0.4))
    }

    private fun sock(x: Double) = Seen("sock", listOf(x, 0.2, x + 0.2, 0.4))
    @Test fun aBoxGlides() {
        val glide = SightGlide()
        glide.show(listOf(sock(0.2)), 10.0)
        assertFalse(glide.moves(glide.marks[0]))
        // The same box for a long time, and then somewhere else.
        for (i in 1..40) glide.show(listOf(sock(0.2)), 10.0 + i * 0.07)
        glide.show(listOf(sock(0.3)), 12.9)
        val mark = glide.marks.single()
        assertEquals(listOf(0.2, 0.25, 0.3), listOf(12.9, 13.025, 13.2).map { Math.round(mark.box(it)[0] * 1000) / 1000.0 })
        assertTrue(glide.moves(mark))
        // The next state says the same again, and it is still on its way.
        glide.show(listOf(sock(0.3)), 13.025)
        assertEquals(0.25, glide.marks.single().box(13.025)[0], 1e-6)
        glide.show(emptyList(), 13.3)
        assertTrue(glide.marks.single().last.late && glide.marks[0].alpha(13.3) > 0.9f)
        glide.show(emptyList(), 14.6)
        assertEquals(0, glide.marks.size)
    }

    @Test fun onlyTheDraftSaysWhatIsPicked() {
        var draft by mutableStateOf("go to ")
        val picks = TagPicks({ draft }) { draft = it(draft) }
        val basket = AprilTag(198, emptyList(), TagPoint(1.0, 1.0), name = "Sock basket", distance = 0.4)
        val plain = AprilTag(12, emptyList(), TagPoint(5.0, 1.0))
        picks.toggle(basket); picks.toggle(plain)
        assertEquals("go to Sock basket (tag 198), tag 12 ", draft)
        assertEquals(listOf("Sock basket", "Tag 12"), picks.picked.map { it.title })
        picks.clear()
        assertEquals("go to ", draft)
        assertTrue(picks.picked.isEmpty() && picks.taps == 3)
    }
}
