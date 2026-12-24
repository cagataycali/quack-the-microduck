package technology.tiny.quack.camera

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.blue
import androidx.core.graphics.green
import androidx.core.graphics.red
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Until
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.AppCase
import technology.tiny.quack.MainActivity
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.eventually
import technology.tiny.quack.home.HomePlace
import technology.tiny.quack.home.HomeSide
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.look.QuackColors
import technology.tiny.quack.settings.AppPreferences

/** AprilTags, picking them for the agent, and looking for things by name. The practice flock has two tags in its picture. */
class MarkTests : AppCase() {
    private val chat get() = AppModel.shared.chat
    private val duck get() = AppModel.shared.flock!!.duck("biscuit")!!
    private fun feed(id: String) = VideoFeed.shared(id, AppModel.shared.flock!!)
    private fun practice(screen: Screen) {
        main {
            AppPreferences.aprilTags = true; AppPreferences.cameraObjects = true; AppPreferences.cameraDepth = false; HomePlace.side = HomeSide.camera
            AppModel.shared.connect(Dashboard.demo, save = false)
            chat.refresh(); AppModel.shared.show("biscuit"); AppModel.shared.go(screen)
        }
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        // The test before may have left the app, and then it takes a while to come back.
        phone.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), 10_000)
        eventually("the practice flock is there", 20.0) { AppModel.shared.flock?.connection == Flock.Connection.open }
        eventually("its tags are read", 15.0) { feed("biscuit").frame?.tags?.tags?.size == 2 }
    }
    @After fun home() = main { chat.draft = ""; HomePlace.side = HomeSide.twin; AppPreferences.aprilTags = true; AppPreferences.cameraObjects = true; AppPreferences.cameraDepth = false; AppModel.shared.go(Screen.duck) }

    private val basket = starts("Sock basket, tag 198")
    private val plain = starts("Tag 12")
    private fun draft(what: String) = eventually("the draft is “$what”, and not “${chat.draft}”") { chat.draft == what }
    /** A finger on the glass, not a helper's click on the button. */
    private fun touch(what: BySelector, right: Int = 0) { val at = middle(need(what), right); phone.click(at.x.toInt(), at.y.toInt()) }

    @Test fun pickedTagsGoToTheAgent() {
        practice(Screen.drive)
        val before = duck.live.head
        touch(basket, right = 14); draft("Sock basket (tag 198) ")
        assertTrue("TalkBack hears that it is picked", need(basket).isChecked)
        touch(plain); draft("Sock basket (tag 198), tag 12 ")
        need(By.desc("Picked: Sock basket, Tag 12"))
        touch(plain); draft("Sock basket (tag 198) ")
        assertEquals("A tap on a tag aims nothing", before!!.last(), duck.live.head!!.last(), 0.02)
        val ask = need(By.text("Ask Biscuit")).visibleBounds
        val stop = need(named("Stop all ducks")).visibleBounds
        val stick = need(named("Walk")).visibleBounds
        assertTrue("The bar covers neither Stop nor the stick", !Rect.intersects(ask, stop) && !Rect.intersects(ask, stick))
        tap("Ask Biscuit")
        eventually("Talk opens") { AppModel.shared.tab == Screen.talk }
        eventually("the keyboard is up") { "mInputShown=true" in shell("dumpsys input_method") }
        assertEquals("Sock basket (tag 198) ", chat.draft)
        main { chat.draft = "" }
        phone.pressBack()
        main { AppModel.shared.go(Screen.drive) }
        need(basket)
        assertTrue("Nothing is picked any more", !has(starts("Picked:")) && !need(basket).isChecked)
    }
    private fun enable() = eventually("the controls are on", 15.0) {
        if (!duck.free) main { AppModel.shared.attempt(quiet = true) { AppModel.shared.flock!!.enable(true, listOf("biscuit")); "" } }
        Thread.sleep(500); duck.free
    }
    @Test fun lookTurnsTheHeadToAPickedTag() {
        practice(Screen.drive); enable()
        val look = named("Look at 198 Sock basket")
        assertTrue("Only a picked tag has it", !has(look))
        touch(basket, right = 14); draft("Sock basket (tag 198) ")
        val before = duck.live.head!![2]
        touch(look)
        eventually("the head turns to the tag, which is a little to the left") { duck.live.head!![2] - before in 0.05..0.3 }
        draft("Sock basket (tag 198) ")
        main { AppModel.shared.attempt(quiet = true) { AppModel.shared.flock!!.halt(listOf("biscuit"), release = true) } }
        eventually("a duck that may not move has none") { !has(look) }
    }
    private fun aims(screen: Screen, right: Double, down: Double) {
        practice(screen); enable()
        val picture = need(starts("Live view from")).visibleBounds
        phone.click(picture.left + (picture.width() * right).toInt(), picture.top + (picture.height() * down).toInt())
        eventually("the head turns there") { abs(duck.live.head!![2]) > 0.05 }
        assertEquals("", chat.draft)
    }
    @Test fun aTapBesideATagStillAims() = aims(Screen.drive, 0.9, 0.9)
    @Test fun aTapOnTheDuckPageAimsToo() = aims(Screen.duck, 0.1, 0.62)
    @Test fun theBarTakesAllOfThemAway() {
        practice(Screen.duck)
        main { chat.draft = "go to " }
        touch(basket); draft("go to Sock basket (tag 198) ")
        tap(named("Take all tags away")); draft("go to ")
        eventually("the bar is gone") { !has(starts("Picked:")) }
    }
    @Test fun theSwitchTakesTheMarksAway() {
        practice(Screen.duck)
        tap("AprilTags")
        eventually("nobody asks for tags") { feed("biscuit").frame.let { it != null && it.tags == null } }
        tap("AprilTags")
        eventually("they are back") { feed("biscuit").frame?.tags != null }
    }
    private val amber = QuackColors.dark.amber.toArgb()
    /** How much of the picture has exactly the amber of the frames: what is painted there has other colours. */
    private fun amber(): Int {
        val place = need(starts("Live view from")).visibleBounds
        val screen = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
        var found = 0
        for (y in place.top until minOf(place.bottom, screen.height) step 3) for (x in place.left until minOf(place.right, screen.width) step 3)
            screen.getPixel(x, y).let { if (abs(it.red - amber.red) + abs(it.green - amber.green) + abs(it.blue - amber.blue) < 12) found++ }
        return found
    }
    @Test fun objectsCanBeSwitchedOff() {
        practice(Screen.duck)
        need(By.descContains("It sees "))
        eventually("things have frames") { amber() > 100 }
        val framed = amber()
        tap("Objects")
        eventually("the frames are gone") { amber() < framed / 3 }
        assertTrue("The tags stay, and the duck goes on recognising", has(basket) && has(By.descContains("It sees ")))
        tap(named("Look for something"))
        type("chair"); tap("Look")
        eventually("a search nobody sees would be useless") { AppPreferences.cameraObjects }
        tap("Clear")
        eventually("it looks for everything") { duck.found?.words == emptyList<String>() }
        phone.pressBack()
        eventually("the frames are back") { amber() > framed / 2 }
    }
    @Test fun depthIsMeasuredOnlyWhileItIsOn() {
        practice(Screen.duck)
        assertTrue("It is off at first", duck.live.depth == null)
        tap("Depth")
        eventually("the duck sends distances with their places") { duck.live.depth?.seen?.at?.any { it != null } == true }
        need(By.descContains("The nearest thing in the picture is "))
        tap("Depth")
        eventually("and stops when nobody looks") { duck.live.depth == null }
    }
    @Test fun looksForWhatIsTyped() {
        practice(Screen.duck)
        tap(named("Look for something"))
        type("unicorn"); tap("Look")
        eventually("the duck looks for that") { duck.found?.words == listOf("unicorn") }
        need(By.text("Not in the picture"))
        type("a, b, c, d, e, f, g"); tap("Look")
        need(By.text("Look for at most 6 things at once"))
        tap("Look"); type("unicorn"); tap("Clear")
        eventually("it looks for everything") { duck.found?.words == emptyList<String>() }
    }
    /** The real server reads the tags of a pretend real duck's picture, which has none. */
    @Test fun theRealServerAnswers() {
        open(robot)
        need(starts("Live view from"))
        eventually("a reading comes with the picture", 15.0) { feed("duck").frame?.tags?.width == feed("duck").frame?.image?.width && feed("duck").frame != null }
        main { AppPreferences.aprilTags = false }
        eventually("and none without the marks") { feed("duck").frame.let { it != null && it.tags == null } }
    }
}
