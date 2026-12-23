package technology.tiny.quack.wear

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.core.graphics.get
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.time.Instant
import java.util.regex.Pattern
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.WristPairing

/** The tile as the watch itself draws it. The phone's demo is paired, as it is when somebody only looks around. */
class WatchTileTests {
    private val run = InstrumentationRegistry.getInstrumentation()
    private val watch = UiDevice.getInstance(run)
    private val context = run.targetContext
    private val tile = "${context.packageName}/${context.packageName}.wear.face.DuckTile"

    private fun paired(dashboard: Dashboard?) = run.runOnMainSync { PhoneLink.shared(context).model.paired(WristPairing(dashboard, date = Instant.now())) }
    private fun debug(kind: String, line: String) = watch.executeShellCommand("am broadcast -a com.google.android.wearable.app.DEBUG_$kind --es operation $line")
    private fun show() {
        watch.pressHome()
        debug("SURFACE", "remove-tile --ecn component $tile")
        val added = debug("SURFACE", "add-tile --ecn component $tile")
        val place = Regex("Index=\\[(\\d+)]").find(added)?.groupValues?.get(1) ?: throw AssertionError("The watch took no tile: $added")
        debug("SYSUI", "show-tile --ei index $place")
    }
    /** On the charger a watch covers everything with its battery. */
    @Before fun awake() { watch.executeShellCommand("dumpsys battery unplug"); watch.wakeUp() }
    @After fun forget() { debug("SURFACE", "remove-tile --ecn component $tile"); paired(null); watch.pressHome(); watch.executeShellCommand("dumpsys battery reset") }

    @Test fun theTileShowsTheDuckAndStopsAll() {
        paired(Dashboard.demo)
        show()
        val duck = watch.wait(Until.findObject(By.desc(Pattern.compile("Biscuit, .*battery.*"))), 20_000)
        assertNotNull("No duck on the tile", duck)
        assertTrue("The duck has no picture", sees(ORANGE, duck.visibleBounds))
        watch.executeShellCommand("screencap -p /data/local/tmp/quack-tile.png")
        watch.findObject(By.desc("Stop all ducks")).click()
        assertNotNull("Stop did not answer", watch.wait(Until.findObject(By.text(Pattern.compile("(?s).*stopped.*"))), 10_000))
    }
    @Test fun withoutADashboardItSaysWhatHelps() {
        paired(null)
        show()
        val words = watch.wait(Until.findObject(By.text("Open Quack on your phone")), 20_000)
        assertNotNull(watch.seen(), words)
        assertTrue("The duck has no picture", sees(ORANGE, Rect(0, 0, watch.displayWidth, watch.displayHeight)))
        watch.executeShellCommand("screencap -p /data/local/tmp/quack-tile-none.png")
    }
    /** The picture comes a moment after the words. */
    private fun sees(color: Int, where: Rect): Boolean {
        val limit = System.nanoTime() + 5_000_000_000
        while (System.nanoTime() < limit) {
            val screen: Bitmap = run.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
            for (y in where.top until where.bottom step 2) for (x in where.left until where.right step 2) if (near(screen[x, y], color)) return true
            Thread.sleep(100)
        }
        return false
    }
    private fun near(a: Int, b: Int) = listOf(16, 8, 0).all { kotlin.math.abs((a shr it and 255) - (b shr it and 255)) < 14 }
    /** The beak. */
    private companion object { const val ORANGE = 0xFF9A0F }
}
