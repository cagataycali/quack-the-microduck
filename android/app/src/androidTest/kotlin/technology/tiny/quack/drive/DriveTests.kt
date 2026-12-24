package technology.tiny.quack.drive

import android.graphics.PointF
import android.media.AudioManager
import android.view.View
import android.view.ViewGroup
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.AppCase
import technology.tiny.quack.Way
import technology.tiny.quack.drove
import technology.tiny.quack.ended
import technology.tiny.quack.eventually
import technology.tiny.quack.story
import technology.tiny.quack.twin.StageSurface

/** The sticks move a robot, so what counts is what the dashboard saw: it walked while a finger was there, and not a moment longer. */
class DriveTests : AppCase() {
    /** The dashboard ends a drive by itself 0.45 s after the last packet, and looking takes a moment. */
    private val soon = 0.45

    private fun forward(seconds: Double) = walk.let { Way.push(middle(it), middle(it, down = -60), seconds = seconds) }

    @Test fun walkForwardAndLetGo() {
        open()
        val looks = watch(forward(2.0))
        drove(looks, 8)
        assertTrue("Up is forward\n${looks.story}", looks.drove.maxOf { it.applied[0] } > 0.1)
        still(looks)
    }
    @Test fun walkSidewaysAndBack() {
        open()
        val stick = walk
        val right = watch(Way.push(middle(stick), middle(stick, right = 60), seconds = 1.4))
        assertTrue("Right is to the right\n${right.story}", right.drove.minOf { it.applied[1] } < -0.05); still(right)
        val back = watch(Way.push(middle(stick), middle(stick, down = 60), seconds = 1.4))
        assertTrue("Down is back\n${back.story}", back.drove.minOf { it.applied[0] } < -0.05); still(back)
    }
    @Test fun turnLeft() {
        open()
        val looks = watch(turn.let { Way.push(middle(it), middle(it, right = -60), seconds = 1.6) })
        assertTrue("Left turns to the left\n${looks.story}", looks.drove.maxOf { it.applied[2] } > 0.1); still(looks)
    }
    /** The finger wanders far off the pad. It is still that finger, so it drives on, and ends with it. */
    @Test fun slideOutOfTheStick() {
        open()
        val from = middle(walk)
        val far = PointF(from.x + 160, from.y - 850)
        val looks = watch(Way.push(from, PointF(from.x, from.y - 130), seconds = 1.0).then(far, 1.4).then(far, 2.4))
        assertTrue("It goes on while the finger is down\n${looks.story}", looks.any { it.after > 1.6 && it.driving }); still(looks)
    }
    @Test fun twoThumbs() {
        open()
        val looks = watch(forward(2.6), turn.let { Way.push(middle(it), middle(it, right = 60), start = 0.5, seconds = 1.0) })
        assertTrue("It walks and turns at once\n${looks.story}", looks.drove.any { it.applied[0] > 0.05 && it.applied[2] < -0.05 })
        assertTrue("One thumb lifts, the other walks on\n${looks.story}", looks.any { it.after > 1.9 && it.driving && kotlin.math.abs(it.applied[2]) < 0.05 }); still(looks)
    }
    /** A second finger on the same pad changes nothing, and the pad lets go with the first one. */
    @Test fun secondFingerOnTheSameStick() {
        open()
        val looks = watch(forward(1.2), Way.hold(middle(walk, right = 40, down = 40), 0.5, 2.0))
        assertFalse("The finger that drove is gone\n${looks.story}", looks.any { it.after > 1.2 + soon + 0.4 && it.driving }); still(looks)
    }
    /** Something ends the walk while the finger stays down. It does not begin again by itself. */
    private fun ends(what: String, seconds: Double = 8.0, vararg more: Way, also: () -> Unit = {}) {
        var when_ = more.maxOfOrNull { it.from } ?: 0.0
        val looks = watch(forward(seconds), *more, also = { watcher ->
            if (more.isEmpty()) { eventually("it drives") { watcher.drove > 4 }; also(); when_ = watcher.now }
        })
        // Otherwise lifting the finger would have ended it, and that proves nothing here.
        assertTrue("$what came too late, after $when_ s: the finger was already up", when_ < seconds - 0.5)
        assertTrue("$what: it drove before\n${looks.story}", looks.any { it.driving && it.after < when_ })
        assertTrue("$what ends the drive at once\n${looks.story}", looks.ended < when_ + soon + 0.6); still(looks)
    }
    /** A busy emulator takes its time. What counts is how soon the walk ends once Android has told the app. */
    private fun told() = eventually("Android takes the focus from the app", 12.0) { !inFront }
    @Test fun leaveTheAppWhileHolding() {
        open()
        ends("Leaving the app") { phone.pressHome(); told() }
        open(); walk
        Thread.sleep(800)
        assertFalse("Coming back does not drive on", sim.state().driving)
    }
    @Test fun notificationsOverIt() { open(); ends("The notification shade") { phone.openNotification(); told() }; phone.pressBack() }
    @Test fun recentApps() { open(); ends("Recent apps") { phone.pressRecentApps(); told() }; phone.pressHome() }
    @Test fun screenOff() { open(); ends("Switching the screen off") { phone.sleep(); told() }; phone.wakeUp() }
    @Test fun menuWhileHolding() {
        open()
        ends("A menu", more = arrayOf(Way.tap(middle(need(named("What to show"))), 1.0)))
        need(By.text("3D duck"))
        phone.pressBack()
    }
    @Test fun anotherTabWhileHolding() { open(); ends("Another tab", more = arrayOf(Way.tap(middle(need(By.text("Map"))), 1.0))) }
    @Test fun trayWhileHolding() { open(); ends("A drawer", more = arrayOf(Way.tap(middle(need(By.text("Faces"))), 1.0))) }
    @Test fun stopWhileHolding() {
        open()
        ends("Stop", more = arrayOf(Way.tap(middle(need(named("Stop all ducks"))), 1.2)))
        // Stop ends what goes on, and motion stays on: only a person switches that off.
        assertTrue("Motion is still on", sim.state().bool("control.armed"))
        drove(watch(forward(1.4)), 4)
    }
    @Test fun turnThePhoneWhileHolding() { open(); ends("Turning the phone") { phone.setOrientationLeft() } }
    @Test fun theLinkBreaksWhileHolding() {
        open()
        ends("A lost link", 6.0) { pause(); Thread.sleep(2500); wake() }
    }
    /**
     * Only a card at the top of the screen, so nothing else would end the walk. Android tells an app of it while the phone
     * rings aloud. On vibrate and on silent it says nothing without the permission to read the phone's state, so there the
     * walk goes on as long as the finger is there.
     */
    @Test fun aCallThatRingsEndsTheWalk() {
        open()
        val sound = context.getSystemService(AudioManager::class.java)
        try {
            shell("cmd audio set-ringer-mode NORMAL")
            ends("A ringing call", 8.0) { ring(); eventually("it rings aloud", 6.0) { sound.mode == AudioManager.MODE_RINGTONE } }
        } finally { quiet() }
    }
    /** On any phone: answering it opens the call over the app. */
    @Test fun anAnsweredCallEndsTheWalk() {
        open()
        try {
            ends("An answered call", 10.0) {
                ring(); eventually("it rings", 6.0) { has(By.textContains("Incoming call")) }
                shell("input keyevent KEYCODE_CALL")
            }
        } finally { quiet() }
    }
    @Test fun liftingTheFingerWhileItRings() {
        open()
        val sound = context.getSystemService(AudioManager::class.java)
        try {
            shell("cmd audio set-ringer-mode NORMAL")
            ring(); eventually("it rings aloud", 6.0) { sound.mode == AudioManager.MODE_RINGTONE }
            val looks = watch(forward(1.6)); drove(looks); still(looks)
        } finally { quiet() }
    }
    /** The picture lies in the page, which must leave the finger to it. */
    @Test fun aFingerTurnsThe3DDuck() {
        open()
        val duck = need(By.descEndsWith("in 3D")).visibleBounds
        val before = azimuth
        phone.swipe(duck.centerX(), duck.centerY() - duck.height() / 6, duck.centerX() - duck.width() / 4, duck.centerY() - duck.height() / 6, 20)
        eventually("the duck is seen from another side than $before") { abs(azimuth - before) > 0.1f }
    }
    private val azimuth: Float get() {
        fun stages(of: View): List<StageSurface> = if (of is StageSurface) listOf(of) else if (of is ViewGroup) (0 until of.childCount).flatMap { stages(of.getChildAt(it)) } else emptyList()
        var angle = 0f
        main { angle = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).flatMap { stages(it.window.decorView) }.maxBy { it.width * it.height }.view.azimuth }
        return angle
    }
    @Test fun lookWithTheRightStick() {
        open()
        tap(named("Look around with the right stick"))
        val looks = watch(need(named("Look")).let { Way.push(middle(it), middle(it, right = -60), seconds = 1.2) })
        assertTrue("Looking does not walk\n${looks.story}", looks.drove.isEmpty())
        assertTrue("The head turned", sim.state().looksAside > 5)
        tap(named("Look around with the right stick")); turn
    }
    @Test fun speed() {
        open()
        fun top(pace: String): Double {
            tap(starts(pace)); eventually("$pace is chosen") { phone.hasObject(By.checked(true).hasDescendant(starts(pace))) }
            return watch(walk.let { Way.push(middle(it), middle(it, down = -70), seconds = 1.8) }).drove.maxOf { it.applied[0] }
        }
        val (slow, fast) = top("Gentle") to top("Fast")
        assertTrue("Fast ($fast) is faster than gentle ($slow)", fast > slow * 1.4)
        tap(starts("Normal"))
    }
    @Test fun swapPictures() {
        open()
        assertEquals("Small picture: Map", need(starts("Small picture")).contentDescription)
        tap(starts("Small picture"))
        need(named("Small picture: 3D duck"))
        tap(named("What to show")); tap("3D duck")
        press(named("Small picture: Map")); tap("Hide")
        eventually("the small picture is gone") { !has(starts("Small picture")) }
        tap(named("What to show")); tap("Show the small picture"); need(starts("Small picture"))
    }
    @Test fun sideways() {
        open()
        phone.setOrientationLeft()
        eventually("it lies on its side") { phone.displayWidth > phone.displayHeight }
        Thread.sleep(800)
        val looks = watch(walk.let { Way.push(middle(it), middle(it, down = -50), seconds = 1.5) })
        assertTrue("Up is forward\n${looks.story}", looks.drove.maxOf { it.applied[0] } > 0.1); still(looks)
        tap(named("Faces")); tap(named("Close")); turn
        val held = watch(walk.let { Way.push(middle(it), middle(it, down = -50), seconds = 2.5) }, Way.tap(middle(need(named("Stop all ducks"))), 1.0))
        assertTrue("Stop works sideways too\n${held.story}", held.ended < 1 + soon + 0.6)
    }
    @Test fun motionOnAndOff() {
        robot.stop(release = true)
        open(robot)
        val early = watch(forward(1.0), on = robot)
        assertTrue("Without a yes it does not move\n${early.story}", early.drove.isEmpty())
        tap("Switch motion on"); need(By.textStartsWith("Switch motion on for")); phone.pressBack()
        eventually("the sheet is gone") { !has(By.textStartsWith("Switch motion on for")) }
        assertFalse("Going back switches nothing on", robot.state().bool("control.armed"))
        // The other way to the same question, at the top right.
        tap(named("Motion")); need(By.text("For everybody who is signed in")).parent.click()
        need(By.textStartsWith("Switch motion on for")); phone.pressBack()
        eventually("the sheet is gone again") { !has(By.textStartsWith("Switch motion on for")) }
        eventually("motion is on", 25.0) {
            if (has(By.text("Switch motion on"))) { tap("Switch motion on"); agree() }
            phone.waitForIdle(300); Thread.sleep(1200); robot.state().bool("control.armed")
        }
        eventually("the notice is gone") { !has(By.text("Switch motion on")) }
        val now = watch(forward(1.6), on = robot)
        drove(now, 5); still(now)
        tap(named("Stop all ducks")); Thread.sleep(600)
        assertTrue("Stop leaves motion on", robot.state().bool("control.armed"))
        eventually("motion is off", 25.0) {
            // The answer to Stop lies over the button for a moment.
            try { phone.findObject(named("Motion"))?.click(); phone.wait(Until.findObject(By.text("Switch motion off")), 2000)?.click() } catch (_: StaleObjectException) { }
            Thread.sleep(800); !robot.state().bool("control.armed")
        }
        need(By.text("Switch motion on"))
    }
}
