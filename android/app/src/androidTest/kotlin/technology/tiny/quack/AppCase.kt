package technology.tiny.quack

import android.content.Context
import android.content.Intent
import android.graphics.PointF
import android.widget.EditText
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.net.URL
import okhttp3.HttpUrl.Companion.toHttpUrl
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.flock.enable
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.Flock
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** The app as fingers feel it, started against a real dashboard. `scripts/taps.sh` names the dashboards. */
abstract class AppCase {
    protected val phone: UiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    protected val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    /** The real server with a simulated duck. */
    protected val sim by lazy { Server(given("sim")!!, given("key").orEmpty()) }
    /** The real server with a pretend real duck. */
    protected val robot by lazy { Server(given("robot")!!, "fake-robot-key") }

    @Before fun ready() { assumeTrue("Run it with scripts/taps.sh", given("sim") != null); wake(); sim.stop() }
    private val seen get() = File(context.filesDir, "seen.png")
    /** What TalkBack would be told about it. */
    private val heard get() = File(context.filesDir, "seen.xml")
    /** A picture of the screen a test failed on. scripts/taps.sh fetches them with SHOTS=<folder>. */
    @get:Rule val watcher = object : TestWatcher() {
        override fun failed(e: Throwable?, about: Description) {
            val kept = File(context.filesDir, "failed").apply { mkdirs() }
            seen.renameTo(File(kept, "${about.methodName}.png")); heard.renameTo(File(kept, "${about.methodName}.xml"))
        }
    }
    @After fun clean() {
        phone.takeScreenshot(seen); runCatching { phone.dumpWindowHierarchy(heard) }
        wake()
        // The next test must find the app in front, whatever this one has opened over it.
        phone.wakeUp(); shell("cmd statusbar collapse")
        phone.setOrientationNatural(); phone.unfreezeRotation()
        runCatching { sim.stop() }; runCatching { robot.stop(release = true) }
    }
    protected fun shell(line: String): String = phone.executeShellCommand(line)
    /** Takes the first dashboard away and gives it back. */
    protected fun pause() = hand("pause")
    protected fun wake() = hand("wake")
    /** Lets the phone ring, and ends that. */
    protected fun ring() = hand("ring")
    protected fun quiet() = hand("quiet")
    private fun hand(does: String) { given("hand")?.let { URL("$it/$does").readText() } }

    /** The app has the focus. A call, the shade, another app and a dark screen take it. */
    protected val inFront: Boolean get() {
        var yes = false
        main { yes = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).any { it.window.decorView.hasWindowFocus() } }
        return yes
    }
    protected fun main(job: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(job)
    /** The tests live in the app's own process, so they can bring it to a dashboard and a screen directly. */
    protected fun open(server: Server = sim, screen: Screen = Screen.drive) {
        main {
            // A new connection is another screen to the dashboard, and the controls would belong to the old one.
            if (AppModel.shared.flock?.api?.dashboard?.url?.toString()?.trimEnd('/') != server.url) AppModel.shared.connect(Dashboard(server.url.toHttpUrl(), server.key), save = false)
            AppModel.shared.hush(); AppModel.shared.go(screen)
        }
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        phone.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), 10_000)
        eventually("the duck answers") { server.state().bool("online") }
        eventually("the app is connected") { AppModel.shared.flock?.connection == Flock.Connection.open && phone.hasObject(By.pkg(context.packageName)) }
        // The pretend robots are two. Their first one is meant, and not all at once.
        main { AppModel.shared.show("duck") }
        // Every test begins with Stop, and that pauses a simulated duck until somebody says go on.
        if (server === sim && screen == Screen.drive && !sim.state().bool("control.armed")) {
            // On a busy computer the first try can come too late to be confirmed.
            eventually("motion is on", 20.0) { find(By.text("Switch motion on"))?.click(); phone.waitForIdle(300); Thread.sleep(700); sim.state().bool("control.armed") }
        }
        if (server === sim && screen == Screen.drive && sim.state().bool("seat")) { tap("Stand up"); eventually("it stands", 15.0) { !sim.state().bool("seat") } }
        phone.waitForIdle(500)
    }
    /** The button on the page and the one in the sheet have the same words. The sheet's is the lower one. */
    protected fun agree() {
        need(By.textStartsWith("Switch motion on for"))
        phone.findObjects(By.text("Switch motion on")).maxBy { it.visibleCenter.y }.click()
    }
    /** The pretend real duck asks before it may move. The sheet for that has a test of its own. */
    protected fun allow() {
        eventually("motion is on", 20.0) {
            if (!robot.state().bool("control.armed")) main { AppModel.shared.enable(AppModel.shared.flock!!.targets.map { it.id }) }
            Thread.sleep(1000); robot.state().bool("control.armed")
        }
    }

    // Finding things

    protected fun named(name: String): BySelector = By.desc(name)
    protected fun starts(name: String): BySelector = By.descStartsWith(name)
    protected fun need(what: BySelector, seconds: Double = 8.0): UiObject2 = phone.wait(Until.findObject(what), (seconds * 1000).toLong()) ?: throw AssertionError("Not on the screen: $what")
    protected fun has(what: BySelector) = phone.hasObject(what)
    private fun find(what: BySelector): UiObject2? = phone.findObject(what)
    /** Does something with a thing on the screen. One that was drawn anew in that moment is looked for again. */
    protected fun with(what: BySelector, act: (UiObject2) -> Unit) {
        repeat(3) { try { return act(need(what)) } catch (_: StaleObjectException) { } }
        act(need(what))
    }
    protected fun tap(what: BySelector) = with(what) { it.click() }
    protected fun press(what: BySelector) = with(what) { it.longClick() }
    protected fun type(text: String) = with(By.clazz(EditText::class.java)) { it.text = text }
    protected fun tap(text: String) = tap(By.text(text))
    private val dp get() = context.resources.displayMetrics.density
    protected fun middle(of: UiObject2, right: Int = 0, down: Int = 0) = of.visibleBounds.let { PointF(it.exactCenterX() + right * dp, it.exactCenterY() + down * dp) }
    protected val walk get() = need(named("Walk"))
    protected val turn get() = need(named("Turn"))

    /** Plays a gesture and tells what the duck did meanwhile. `also` runs while the fingers are down. */
    protected fun watch(vararg ways: Way, on: Server = sim, also: (Watcher) -> Unit = {}): List<Look> {
        val watcher = Watcher(on)
        val hands = thread { Fingers.play(*ways) }
        try { also(watcher) } finally { hands.join() }
        Thread.sleep(900)
        return watcher.stop()
    }
    protected fun still(looks: List<Look>) {
        assertFalse("It still drives after the finger is gone\n${looks.story}", looks.last().driving)
        assertFalse("It still walks after the finger is gone\n${looks.story}", looks.last().applied.any { kotlin.math.abs(it) > 0.02 })
    }
    protected fun drove(looks: List<Look>, least: Int = 6) = assertTrue("It hardly drove\n${looks.story}", looks.drove.size >= least)
}
