package technology.tiny.quack.care

import android.graphics.Rect
import android.provider.MediaStore
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import technology.tiny.quack.AppCase
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.eventually

/** Looking after a robot, with the pretend one: every page answers, and what makes a duck fall asks first. */
class CareTests : AppCase() {
    private fun care() {
        open(robot, Screen.care)
        main { AppModel.shared.show("duck") }
        need(By.text("Body"), 12.0)
    }
    /** What the robot itself says, through the dashboard. */
    private fun ask(call: String) = robot.call("POST", "firmware/duck", mapOf("call" to call, "params" to JSONObject())).getJSONObject("result")
    /** Where something is. Null when the page changed in the meantime. */
    private val UiObject2.place: Rect? get() = try { visibleBounds } catch (_: StaleObjectException) { null }
    private fun titled(name: String) = phone.findObjects(By.text(name)).any { (it.place ?: return@any false).bottom < phone.displayHeight / 6 }

    /** Brings something out from under the bars, the way a thumb does. */
    private fun reach(what: BySelector): UiObject2 {
        val high = phone.displayHeight; val middle = phone.displayWidth / 2
        repeat(14) {
            phone.findObjects(what).firstOrNull { val at = it.place; at != null && at.top > high / 7 && at.bottom < high * 4 / 5 }?.let { return it }
            phone.swipe(middle, high * 3 / 5, middle, high * 2 / 5, 25); phone.waitForIdle(400)
        }
        throw AssertionError("Not on the page: $what")
    }
    private fun page(name: String) {
        reach(By.text(name)).click()
        eventually("$name opens") { titled(name) }
    }

    @Test fun everyCareTopicOpens() {
        care()
        val topics = listOf(
            "Health", "Power", "Lifetime", "Diagnostics", "Policies", "Recognition", "Gamepad", "Tags", "Photos", "Name and looks", "Wi-Fi", "Account and privacy",
            "Software updates", "Operating system", "Services and logs", "Support report",
        )
        for (name in topics) {
            page(name)
            eventually("$name has its answer") { !has(By.textStartsWith("Asking ")) }
            assertFalse("$name has its answer", has(By.text("Try again")))
            phone.pressBack(); eventually("Care is back") { titled("Care") }
        }
    }
    /** What makes a robot fall waits until somebody says that they hold it, and Cancel sends nothing. */
    @Test fun dangerousThingsAskFirst() {
        care(); page("Power")
        for (name in listOf("Motors off now", "Shut down")) {
            reach(By.text(name)).click()
            need(By.text("$name?"))
            assertFalse("$name waits for the switch", need(By.clickable(true).hasDescendant(By.text(name))).isEnabled)
            tap("Cancel"); eventually("the question is gone") { !has(By.text("$name?")) }
        }
        assertFalse("Nothing was sent", robot.state().bool("safety.limp"))
    }
    @Test fun aPhotoGoesToTheGalleryAndLeavesTheRobot() {
        fun shots() = ask("photo.list").getJSONArray("photos").length()
        care(); page("Photos")
        val before = shots(); assumeTrue(before > 0)
        need(starts("Photo from"), 12.0).click()
        tap(named("Save to your gallery")); need(By.text("Saved to your gallery"))
        context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null, "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?", arrayOf("%Quack%"), null)!!
            .use { assertTrue("The gallery has it", it.count > 0) }
        tap(named("Delete")); need(By.text("Delete this photo?")); tap("Delete")
        eventually("the robot has one less") { shots() == before - 1 }
    }
    @Test fun aNetworkIsJoined() {
        care(); page("Wi-Fi")
        reach(By.text("Find networks")).click()
        need(By.text("Garden"), 15.0)
        // An open network asks for no password.
        val row = need(By.text("Garden")).visibleCenter.y
        phone.findObjects(By.text("Join")).minBy { kotlin.math.abs(it.visibleCenter.y - row) }.click()
        eventually("the sheet can join") { phone.findObjects(By.text("Join")).size > 1 || has(By.text("Cancel")) }
        phone.findObjects(By.clickable(true).hasDescendant(By.text("Join"))).last().click()
        need(By.text("Joined Garden"), 15.0)
        assertEquals("Garden", ask("net.status").getString("ssid"))
    }
}
