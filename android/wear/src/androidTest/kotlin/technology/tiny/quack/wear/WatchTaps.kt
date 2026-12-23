package technology.tiny.quack.wear

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.kit.WristModel

/** The watch app as fingers feel it, with the demo flock. Each test needs a process of its own: the first screen keeps the duck's controls. */
class WatchTaps {
    private val watch = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val stop = By.desc("Stop all ducks")
    private val model: WristModel get() = WatchStage.last!!.model

    private fun open(screen: String, vararg more: Pair<String, String>) {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("demo", true).putExtra("demoScene", "armed").putExtra("screen", screen)
        for ((key, value) in more) intent.putExtra(key, value)
        val before = WatchStage.last
        context.startActivity(intent)
        until("the watch follows the phone") { WatchStage.last !== before && model.route == if ("near" to "NO" in more) WristModel.Route.alone else WristModel.Route.phone }
        assertNotNull("No Stop on $screen. ${watch.seen()}", watch.wait(Until.findObject(stop), 5000))
    }
    private fun until(what: String, met: () -> Boolean) {
        // The first start on a busy computer takes long.
        val limit = System.nanoTime() + 40_000_000_000
        while (!met()) { if (System.nanoTime() > limit) throw AssertionError("Waited in vain until $what"); Thread.sleep(20) }
    }
    @After fun leave() { watch.executeShellCommand("settings put system font_scale 1.0"); watch.pressHome() }

    @Test fun stopIsOnEveryScreen() {
        for (size in listOf("1.0", "1.3")) {
            watch.executeShellCommand("settings put system font_scale $size")
            for (screen in listOf("home", "drive", "actions", "camera", "talk", "ducks", "enable")) {
                open(screen)
                val button = watch.findObject(stop).visibleBounds
                assertTrue("$screen: $button", button.width() > watch.displayWidth / 2 && button.height() > watch.displayHeight / 6)
            }
        }
    }
    @Test fun stopAnswersAlsoWithoutThePhone() {
        for (near in listOf("YES", "NO")) {
            open("actions", "near" to near)
            watch.findObject(stop).click()
            assertNotNull("near: $near. ${watch.seen()}", watch.wait(Until.findObject(By.text(Pattern.compile("(?s).*stopped.*"))), 5000))
        }
    }
    @Test fun aFingerOnThePadIsNoSwipeBack() {
        open("drive")
        val pad = watch.wait(Until.findObject(By.descStartsWith("Walking pad")), 5000)
        assertNotNull(watch.seen(), pad)
        val middle = pad.visibleBounds
        val finger = thread { watch.swipe(middle.centerX() - 60, middle.centerY(), middle.centerX() + 160, middle.centerY(), 100) }
        until("the duck walks") { model.hold.active && model.hold.input.y < -0.5 }
        finger.join()
        until("it stands again") { !model.hold.active }
        assertNotNull(watch.findObject(By.descStartsWith("Walking pad")))
    }
    @Test fun theBezelTurnsTheDuck() {
        open("drive")
        assertNotNull(watch.seen(), watch.wait(Until.findObject(By.descStartsWith("Walking pad")), 5000))
        // Against the clock, as a finger on a bezel moves for a turn to the left.
        for ((step, side) in listOf("1.0" to 1.0, "-1.0" to -1.0)) {
            val turning = thread { repeat(12) { watch.executeShellCommand("input rotaryencoder scroll --axis SCROLL,$step") } }
            until("it turns to side $side") { model.hold.input.turn * side > 0 }
            turning.join()
            until("it stops turning") { model.hold.input.turn == 0.0 }
        }
    }
    @Test fun aSwipeFromTheEdgeGoesBack() {
        open("drive")
        assertNotNull(watch.seen(), watch.wait(Until.findObject(By.descStartsWith("Walking pad")), 5000))
        watch.swipe(2, watch.displayHeight / 2, watch.displayWidth * 9 / 10, watch.displayHeight / 2, 20)
        assertTrue(watch.wait(Until.gone(By.descStartsWith("Walking pad")), 5000))
        assertEquals(context.packageName, watch.currentPackageName)
    }
}
