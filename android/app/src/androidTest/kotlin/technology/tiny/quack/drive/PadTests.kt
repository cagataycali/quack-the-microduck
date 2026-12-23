package technology.tiny.quack.drive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The pads alone, without a dashboard: what they say about fingers, and that they say "gone" for every way a finger can go. */
class PadTests {
    @get:Rule val screen = createAndroidComposeRule<ComponentActivity>()
    private var left: DrivePoint? = null
    private var right: DrivePoint? = null
    private var able by mutableStateOf(true)
    private var shown by mutableStateOf(true)
    private var covered by mutableStateOf("")
    private val told = mutableListOf<DrivePoint?>()

    private fun pads() = screen.setContent {
        Box(Modifier.fillMaxSize().testTag("all").verticalScroll(rememberScrollState())) {
            if (shown) Row(Modifier.padding(top = 200.dp)) {
                Box(Modifier.size(150.dp).testTag("left").drivePad(able) { left = it; told += it })
                Box(Modifier.size(150.dp).testTag("right").drivePad(able) { right = it })
            }
            Box(Modifier.size(2000.dp))
            if (covered == "dialog") AlertDialog({}, {}, text = { Text("Wait") })
            DropdownMenu(covered == "menu", {}) { Text("One") }
        }
    }
    private fun on(tag: String): Offset = screen.onNodeWithTag(tag).fetchSemanticsNode().let { Offset(it.positionInRoot.x + it.size.width / 2f, it.positionInRoot.y + it.size.height / 2f) }
    private val radius get() = screen.onNodeWithTag("left").fetchSemanticsNode().size.width / 2f

    @Test fun twoFingersOnTwoSticks() {
        pads()
        val (a, b, r) = Triple(on("left"), on("right"), radius)
        screen.onNodeWithTag("all").performTouchInput { down(0, a); down(1, b); updatePointerTo(0, a - Offset(0f, r)); updatePointerTo(1, b + Offset(r / 2, 0f)); move() }
        screen.runOnIdle { assertEquals(1.0, left!!.y, 0.02); assertEquals(0.0, left!!.x, 0.02); assertEquals(0.5, right!!.x, 0.02) }
        screen.onNodeWithTag("all").performTouchInput { up(1) }
        screen.runOnIdle { assertNull("The right thumb lifted", right); assertNotNull("The left one is still there", left) }
        screen.onNodeWithTag("all").performTouchInput { updatePointerTo(0, a + Offset(r, 0f)); move(); }
        screen.runOnIdle { assertEquals("And still counts", 1.0, left!!.x, 0.02) }
        screen.onNodeWithTag("all").performTouchInput { up(0) }
        screen.runOnIdle { assertNull(left) }
    }
    @Test fun aSecondFingerOnTheSamePadChangesNothing() {
        pads()
        val (a, r) = on("left") to radius
        screen.onNodeWithTag("all").performTouchInput { down(0, a); moveTo(0, a - Offset(0f, r)); down(1, a + Offset(r / 2, r / 2)) }
        screen.runOnIdle { assertEquals(1.0, left!!.y, 0.02) }
        screen.onNodeWithTag("all").performTouchInput { up(0) }
        screen.runOnIdle { assertNull("It ends with the finger that drove", left) }
        screen.onNodeWithTag("all").performTouchInput { moveBy(1, Offset(0f, -r)) }
        screen.runOnIdle { assertNull("The other one does not take over", left) }
        screen.onNodeWithTag("all").performTouchInput { up(1) }
    }
    @Test fun outsideThePadItIsStillThatFinger() {
        pads()
        val (a, r) = on("left") to radius
        screen.onNodeWithTag("all").performTouchInput { down(a); moveTo(a - Offset(0f, 3 * r)) }
        screen.runOnIdle { assertTrue(left!!.y > 2.5); assertEquals(1.0, left!!.within.length, 0.001) }
        screen.onNodeWithTag("all").performTouchInput { up() }
        screen.runOnIdle { assertNull(left) }
    }
    @Test fun aListAroundItDoesNotScroll() {
        pads()
        val before = on("left")
        screen.onNodeWithTag("all").performTouchInput { down(before); repeat(10) { moveBy(Offset(0f, -40f)) } }
        screen.runOnIdle { assertNotNull(left) }
        assertEquals(before, on("left"))
        screen.onNodeWithTag("all").performTouchInput { up() }
    }
    private fun ends(what: String, how: () -> Unit) {
        pads()
        val a = on("left")
        screen.onNodeWithTag("all").performTouchInput { down(a); moveBy(Offset(0f, -60f)) }
        screen.runOnIdle { assertNotNull(left) }
        how()
        screen.waitUntil(3000) { left == null }
        assertNull(what, told.last())
        val count = told.size
        // The finger is still on the glass. It must not count again until it comes back.
        runCatching { screen.onNodeWithTag("all").performTouchInput { moveBy(Offset(0f, -30f)) } }
        screen.waitForIdle()
        assertEquals("$what: nothing after that", count, told.size)
    }
    @Test fun theSystemTakesTheTouch() { pads(); val a = on("left"); screen.onNodeWithTag("all").performTouchInput { down(a); moveBy(Offset(0f, -60f)); cancel() }; screen.runOnIdle { assertNull(left); assertNull(told.last()) } }
    @Test fun switchedOff() = ends("switched off") { able = false; screen.waitForIdle(); able = true }
    @Test fun takenAway() = ends("taken away") { shown = false }
    @Test fun aDialogOpens() = ends("a dialog") { covered = "dialog" }
    @Test fun aMenuOpens() = ends("a menu") { covered = "menu" }
    @Test fun theAppIsNoLongerInFront() = ends("paused") { screen.activityRule.scenario.moveToState(Lifecycle.State.STARTED) }
}
