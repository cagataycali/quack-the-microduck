package technology.tiny.quack.drive

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import technology.tiny.quack.drive.DriveFeel.Buzz.edge
import technology.tiny.quack.drive.DriveFeel.Buzz.end
import technology.tiny.quack.drive.DriveFeel.Buzz.start
import technology.tiny.quack.kit.About
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Live
import technology.tiny.quack.kit.Motion

class FeelTests {
    private fun feel(vararg way: Double?): List<DriveFeel.Buzz> = buildList { DriveFeel { add(it) }.run { way.forEach(::moved) } }

    @Test fun aPushStartsSoftlyEndsFirmlyAndLetsGoLightly() = assertEquals(listOf(start, edge, end), feel(0.0, 0.05, 0.3, 0.6, 1.0, null))
    @Test fun aTrembleAtTheEdgeKnocksOnce() = assertEquals(listOf(start, edge, end), feel(0.5, 0.99, 0.95, 1.0, 0.92, 0.99, null))
    @Test fun backFromTheEdgeAndThereAgainKnocksAgain() = assertEquals(listOf(start, edge, edge, end), feel(0.5, 1.0, 0.7, 1.0, null))
    @Test fun aTouchInTheMiddleIsNothing() = assertEquals(emptyList<DriveFeel.Buzz>(), feel(0.0, 0.1, null))

    @Test fun aPointOutsideStaysOnTheStick() {
        val far = DrivePoint(3.0, 4.0)
        assertEquals(DrivePoint(0.6, 0.8), far.within)
        assertEquals(DrivePoint(0.3, -0.2), DrivePoint(0.3, -0.2).within)
    }

    private fun duck(vararg applied: Double) = Duck(About("d", "D"), Live(move = Motion(applied.toList(), applied.toList(), emptyList())))
    /** The dashboard counts forward and left. A stick counts right and up. */
    @Test fun whatItDoesIsShownOnTheStickThatAsksForIt() {
        assertEquals(DrivePoint(-0.0, 0.5), duck(0.2, 0.0, 0.0).walks(0.4)!!.let { DrivePoint(-abs(it.x), it.y) })
        assertEquals("Left is left", -0.5, duck(0.0, 0.2, 0.0).walks(0.4)!!.x, 1e-9)
        assertEquals("Turning left is to the left", -0.7, duck(0.0, 0.0, 0.7).turns!!.x, 1e-9)
        assertNull("Standing shows nothing", duck(0.0, 0.001, 0.01).walks(0.4)); assertNull(duck(0.0, 0.001, 0.01).turns)
    }
}
