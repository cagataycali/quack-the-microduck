package technology.tiny.quack.map

import androidx.core.content.FileProvider
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.AppCase
import technology.tiny.quack.app.Screen
import technology.tiny.quack.eventually

/** The numbers, and a recording from its beginning to its end: record, finish, replay, share, delete. */
class TelemetryTests : AppCase() {
    private fun takes() = sim.call(path = "recordings").getJSONArray("takes").length()
    /** Scrolls until it is on the screen and above the Stop bar. */
    private fun reach(what: BySelector): UiObject2 {
        repeat(12) {
            phone.findObject(what)?.takeIf { it.visibleBounds.bottom < phone.displayHeight * 0.8 }?.let { return it }
            phone.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 0.4f)
        }
        return need(what)
    }
    /** Pulls the page down from its middle: at its upper edge the title bar would take the finger. */
    private fun top() = repeat(3) { phone.swipe(phone.displayWidth / 2, phone.displayHeight * 2 / 5, phone.displayWidth / 2, phone.displayHeight * 3 / 4, 12); phone.waitForIdle(500) }

    @Test fun chartsAndTopicsOpen() {
        open(sim, Screen.telemetry)
        tap(By.text("Control loop")); reach(By.textStartsWith("How often a second"))
        top(); tap(By.text("Control loop")); eventually("the chart is closed") { !has(By.textStartsWith("How often a second")) }
        for ((topic, inside) in listOf("Ready to move" to "Motor control", "Walking" to "Held back by", "Joints" to "The bar is measured")) {
            reach(By.text(topic)).click(); reach(By.textStartsWith(inside)); reach(By.text(topic))
            phone.findObject(By.text(topic)).click()
            eventually("$topic is closed") { !has(By.textStartsWith(inside)) }
        }
    }
    @Test fun recordReplayShareDelete() {
        open(sim, Screen.telemetry)
        val before = takes()
        reach(By.text("Record")).click()
        eventually("it records") { sim.state().at("recording") != null }
        reach(By.textStartsWith("Recording · "))
        eventually("two seconds of it") { (sim.state().number("recording") ?: 0.0) >= 2 }
        reach(By.text("Finish")).click()
        eventually("the recording is kept") { takes() == before + 1 }
        middle(reach(named("More")), right = -170).let { phone.click(it.x.toInt(), it.y.toInt()) }
        need(named("Time")); need(By.text("Walked")); tap(starts("Pause")); need(named("Play"))
        phone.pressBack()
        reach(named("More")).click(); tap("Share the file")
        val shelf = File(context.cacheDir, "shared")
        eventually("the file is on its shelf") { shelf.listFiles()?.size == 1 }
        val file = shelf.listFiles()!!.single()
        val address = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val inside = context.contentResolver.openInputStream(address)!!.bufferedReader().use { it.readText() }
        assertTrue("Another app reads the recording", JSONObject(inside).length() > 0)
        eventually("the phone asks where to") { phone.currentPackageName != context.packageName }
        phone.pressBack()
        reach(named("More")).click(); tap("Delete…"); need(By.text("Delete this recording?")); tap("Cancel"); Thread.sleep(400)
        assertTrue("Cancel keeps it", takes() == before + 1)
        reach(named("More")).click(); tap("Delete…"); need(By.text("Delete this recording?")); tap("Delete")
        eventually("it is gone") { takes() == before }
    }
}
