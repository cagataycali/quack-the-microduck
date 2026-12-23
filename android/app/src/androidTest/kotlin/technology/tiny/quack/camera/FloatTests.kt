package technology.tiny.quack.camera

import android.provider.MediaStore
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.AppCase
import technology.tiny.quack.Way
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.eventually

/** The camera of the pretend real duck: over other apps with Stop in it, and in the gallery. */
class FloatTests : AppCase() {
    private fun watching() { open(robot); need(starts("Live view from")); eventually("a fresh picture", 12.0) { CameraFloat.possible } }
    private val floating get() = CameraFloat.duck != null
    /**
     * The small window shows its actions after a touch, and they belong to the system. A second touch while they are
     * there makes the window large again, so the next try waits until they have gone by themselves.
     */
    private fun action(name: String): UiObject2 {
        repeat(3) {
            val at = need(By.pkg(context.packageName).depth(0)).visibleBounds
            phone.click(at.centerX(), at.centerY())
            phone.wait(Until.findObject(By.desc(name).pkg("com.android.systemui")), 6000)?.let { return it }
        }
        throw AssertionError("The small window has no $name")
    }

    /** The page lies over the whole screen, and must leave the picture to the finger. */
    @Test fun aTapOnThePictureLooksThere() {
        watching(); allow()
        val picture = need(starts("Live view from")).visibleBounds
        val before = robot.state().looksAside
        phone.click(picture.left + picture.width() / 6, picture.centerY() + picture.height() / 5)
        eventually("the head turns there") { abs(robot.state().looksAside - before) > 5 }
    }
    @Test fun theButtonOnThePictureFloatsIt() {
        watching(); assertTrue("It does not float yet", !floating)
        tap(named("Picture in Picture"))
        eventually("it floats") { floating }
        context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName))
        eventually("the app is whole again") { !floating }
    }
    @Test fun stopInTheSmallWindowStopsTheDuck() {
        watching()
        tap(named("Picture in Picture"))
        eventually("it floats") { floating }
        allow()
        // Something that would go on for long, started from the app.
        main { AppModel.shared.send("combo", mapOf("steps" to listOf("wait 30", "chirp"))) }
        eventually("it runs") { robot.state().at("control.combo") != null }
        val stop = action("Stop all ducks")
        assertTrue("It still floats, and the duck is still busy", floating && robot.state().at("control.combo") != null)
        stop.click()
        eventually("Stop ended it") { robot.state().at("control.combo") == null }
        context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName))
        eventually("the app is whole again") { !floating }
        need(named("Walk"))
    }
    /** Driving never goes on in the small window. */
    @Test fun floatingEndsTheWalk() {
        watching(); allow()
        val stick = walk
        val looks = watch(Way.push(middle(stick), middle(stick, down = -60), seconds = 4.0), on = robot) { now ->
            eventually("it drives") { now.drives }
            main { CameraFloat.start() }
            eventually("it floats") { floating }
            eventually("the walk ended", 1.5) { !now.drives }
        }
        still(looks)
        context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName))
    }
    @Test fun leavingTheAppFloatsTheCameraIfWished() {
        watching()
        main { CameraFloat.automatic = true }
        try {
            phone.pressHome(); eventually("it floats") { floating }
            context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName)); eventually("and is back") { !floating }
            main { CameraFloat.automatic = false }
            phone.pressHome(); Thread.sleep(1500); assertTrue("Only if wished", !floating)
        } finally { main { CameraFloat.automatic = false } }
    }

    private fun count(video: Boolean) = context.contentResolver.query(if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns.SIZE), null, null, "${MediaStore.MediaColumns._ID} DESC")!!.use { if (it.moveToFirst() && it.getLong(0) > 1000) it.count else 0 }
    @Test fun aPictureAndAClipGoToTheGallery() {
        watching()
        val pictures = count(false); val clips = count(true)
        tap(named("What to show")); tap("Save picture")
        eventually("the picture is in the gallery") { count(false) == pictures + 1 }
        tap(named("What to show")); tap("Record a clip")
        Thread.sleep(3000)
        tap(named("End the clip and save it"))
        eventually("the clip is in the gallery", 12.0) { count(true) == clips + 1 }
    }
}
