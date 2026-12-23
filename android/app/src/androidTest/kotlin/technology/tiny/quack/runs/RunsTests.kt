package technology.tiny.quack.runs

import android.graphics.PointF
import androidx.test.uiautomator.By
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.DuckCase
import technology.tiny.quack.app.Screen
import technology.tiny.quack.eventually

/** The recorded runs of the pretend robot, which has pictures too. */
class RunsTests : DuckCase() {
    private fun runs(): List<JSONObject> = robot.call(path = "runs").getJSONArray("runs").let { all -> List(all.length()) { all.getJSONObject(it) } }
    private fun row() = need(By.textContains(" · Person"), 15.0)

    @Test fun openScrubAndRateARun() {
        open(robot, Screen.runs)
        row().click()
        val bar = need(named("Position"), 15.0)
        bar.visibleBounds.let { phone.click(it.left + it.width() * 6 / 10, it.centerY()) }
        need(named("Play")).click(); need(named("Pause")).click()
        find(By.text("Success")).click()
        find(By.text("Save")).click(); need(By.text("Saved"))
        eventually("the dashboard has the rating") { runs().any { it.optString("outcome") == "success" } }
    }
    @Test fun aSwipeDeletesOnlyAfterAYes() {
        open(robot, Screen.runs)
        val before = runs().size
        val at = row().visibleCenter
        drag(PointF(phone.displayWidth * 0.85f, at.y.toFloat()), PointF(phone.displayWidth * 0.1f, at.y.toFloat()))
        need(By.text("Delete this run?")); tap("Cancel")
        eventually("the question is gone") { !has(By.text("Delete this run?")) }
        assertEquals("Cancel deletes nothing", before, runs().size)
    }
    @Test fun makeAndShareAFile() {
        open(robot, Screen.runs)
        row().click(); need(named("Position"), 15.0)
        tap(named("More")); tap("Export this run"); tap("Make the file")
        need(text("ready to share"), 30.0)
        tap("Share")
        eventually("the phone asks where to") { phone.currentPackageName != context.packageName }
        phone.pressBack()
        need(By.text("Save to this phone")).click()
        eventually("the phone's own files open") { phone.currentPackageName?.contains("documentsui") == true }
        phone.pressBack()
        assertTrue(phone.wait(androidx.test.uiautomator.Until.hasObject(By.text("Save to this phone")), 8000))
    }
}
