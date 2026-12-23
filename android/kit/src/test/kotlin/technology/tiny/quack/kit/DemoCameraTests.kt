package technology.tiny.quack.kit

import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoCameraTests {
    private class View(val name: String, val x: Double, val y: Double, val yaw: Double, val down: Double)
    /** Views of the flat, for looking at: set DEMO_PICTURES to a folder. */
    private val views = listOf(
        View("start", 0.0, 0.0, 0.0, 0.0), View("sofa", -0.2, -0.1, 3.3, -0.1), View("tv", 0.0, -0.3, -1.5, -0.1), View("books", 0.45, -0.35, 1.35, -0.15), View("cat", -0.1, -1.05, -0.15, 0.05),
        View("kitchen", 1.8, -0.95, -0.35, -0.25), View("person", 1.75, -0.4, -1.0, -0.45), View("hall", 1.7, 0.65, 0.0, -0.1), View("bed", 0.2, 1.4, 0.6, -0.1), View("study", -0.8, 1.4, 2.0, -0.1),
        View("ball", 0.3, -0.72, 0.0, 0.25),
    )
    @Test fun drawsTheFlat() {
        for (view in views) {
            val shot = DemoShot(DemoEye(view.x, view.y, view.yaw, view.down), DemoRoom.flat, DemoSpot(0.62, -0.72), if (view.name == "start") DemoSpot(0.7, 0.2) else null)
            val data = shot.jpeg(AwtPainter)
            val image = ImageIO.read(ByteArrayInputStream(data))
            assertEquals(640 to 480, image.width to image.height)
            System.getenv("DEMO_PICTURES")?.let { folder ->
                File(folder, view.name + ".jpg").writeBytes(data)
                File(folder, view.name + ".txt").writeText(shot.things(0.0).joinToString("\n") { "${it.seen.label} ${it.seen.score} ${it.seen.box}" })
            }
        }
    }
    @Test fun recognisesOnlyWhatIsInView() {
        fun labels(x: Double, y: Double, yaw: Double) = DemoShot(DemoEye(x, y, yaw), DemoRoom.flat).things(0.0).map { it.seen.label }
        assertTrue("cat" in labels(-0.1, -1.05, -0.15))
        // Behind it, and behind a wall.
        assertFalse("cat" in labels(-0.1, -1.05, 3.0))
        assertFalse("bed" in labels(0.6, 0.5, 1.57))
    }
    /** A picture has to be ready in time for ten of them a second, with plenty to spare. */
    @Test fun drawsQuickly() {
        val shot = DemoShot(DemoEye(0.0, 0.0, 0.0), DemoRoom.flat)
        val best = (0..<20).minOf { val began = System.nanoTime(); shot.jpeg(AwtPainter); System.nanoTime() - began } / 1e6
        assertTrue("One picture in $best ms", best < 60)
    }
}
