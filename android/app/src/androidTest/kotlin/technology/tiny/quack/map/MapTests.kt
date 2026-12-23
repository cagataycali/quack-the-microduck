package technology.tiny.quack.map

import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import kotlin.math.abs
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.AppCase
import technology.tiny.quack.Fingers
import technology.tiny.quack.Server
import technology.tiny.quack.Way
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.eventually

/** The map under a finger, and what it lets the duck do. A tapped spot must arrive on the dashboard as the trip it says. */
class MapTests : AppCase() {
    private val map: UiObject2 get() = need(starts("Map of Duck"))
    private fun steps(on: Server = sim) = (on.state().at("control.combo.steps") as? JSONArray)?.let { all -> List(all.length()) { all.getString(it) } }
    private fun walks() = sim.state().numbers("move.applied").any { abs(it) > 0.02 }
    private fun play(vararg ways: Way) = Fingers.play(*ways)
    private fun open() {
        open(sim, Screen.map); map
        // A stopped duck waits for a person. It then looks around first, so that there is a floor to tap.
        goOn()
        eventually("there is a map", 20.0) { has(starts("Duck at ")) }
        Thread.sleep(800)
    }
    private fun goOn() {
        eventually("it can walk or offers to go on") { can("Wander") || has(By.text("Resume")) }
        phone.findObject(By.text("Resume"))?.click()
        try { eventually("it can walk", 12.0) { can("Wander") } } catch (e: AssertionError) { throw AssertionError("${e.message}. ${beliefs()}") }
    }
    /** What each side takes for true, to tell a lost command from a slow screen. */
    private fun beliefs(): String {
        val app = AppModel.shared.flock?.let { flock -> "${flock.connection}, ${flock.about.firstOrNull()?.let { flock.duck(it.id) }?.live?.control}" }
        return "The dashboard: ${sim.state().at("control")}. The app: $app"
    }
    /** A button's words lie inside the button, which is what can be off. */
    private fun can(name: String) = phone.findObject(By.text(name))?.let { it.isEnabled && it.parent.isEnabled } == true
    private fun on(name: String) = need(named(name)).let { it.isSelected || it.isChecked }
    /** Where a mark is on the glass. TalkBack finds it at the same place. */
    private fun duck() = middle(need(starts("Duck at ")))
    private fun tapBeside(right: Int, down: Int) = middle(map, right, down).let { phone.click(it.x.toInt(), it.y.toInt()) }

    @Test fun dragPinchAndDoubleTap() {
        open()
        // The map stays as it was left, also by the test before.
        tap(named("Show the whole map")); eventually("it shows the whole map") { on("Show the whole map") }; Thread.sleep(700)
        val from = duck()
        // Slowly at the end, so that it is not thrown.
        play(Way.hold(middle(map), seconds = 0.05).then(middle(map, 90, 60), 0.5).then(middle(map, 90, 60), 0.8))
        val dp = context.resources.displayMetrics.density
        eventually("the map came along with the finger") { duck().let { abs(it.x - from.x - 90 * dp) < 14 * dp && abs(it.y - from.y - 60 * dp) < 14 * dp } }
        assertFalse("A moved map is not the whole map any more", on("Show the whole map"))
        fun spread() = duck().let { d -> middle(map).let { m -> abs(d.x - m.x) + abs(d.y - m.y) } }
        val before = spread()
        val centre = middle(map)
        play(
            Way.hold(middle(map, -40), seconds = 0.05).then(middle(map, -90), 0.5).then(middle(map, -90), 0.8),
            Way.hold(middle(map, 40), seconds = 0.05).then(middle(map, 90), 0.5).then(middle(map, 90), 0.8),
        )
        eventually("two fingers bring it closer: $before, now ${spread()}") { spread() > before * 1.6 }
        val near = spread()
        play(Way.tap(centre, 0.0), Way.tap(centre, 0.18))
        eventually("two taps bring it closer again") { spread() > near * 1.6 }
        assertFalse("Two taps choose nothing", has(named("Name this place")))
        tap(named("Show the whole map"))
        eventually("the whole map is back") { on("Show the whole map") && duck().let { abs(it.x - from.x) < 6 * dp && abs(it.y - from.y) < 6 * dp } }
        tap(named("Follow the duck")); eventually("it follows") { on("Follow the duck") }
    }
    @Test fun tapASpotAndSendTheDuck() {
        open()
        tapBeside(60, 40)
        tap("Send Duck here")
        eventually("the trip runs") { steps()?.any { it.startsWith("go to") } == true }
        eventually("it walks", 10.0) { walks() }
        tap(named("Stop all ducks"))
        eventually("Stop ends the trip") { steps() == null }
        eventually("it stands") { !walks() }
        need(By.text("Resume"))
    }
    /** The preview's agent cannot name places, and the page says so instead of doing nothing. */
    @Test fun nameAPlace() {
        open()
        tapBeside(50, 50); tap(named("Name this place"))
        need(By.text("Name this place")); need(By.textContains("no agent model yet")); need(By.text("Ask the agent to name it"))
        assertFalse(can("Ask the agent to name it"))
        phone.pressBack(); need(By.text("Send Duck here")); tap(named("Close"))
        need(By.text("Wander"))
    }
    @Test fun wander() {
        open()
        fun games() = sim.state().at("games").toString()
        tap("Wander"); need(By.text("Let Duck wander?")); tap("Cancel"); Thread.sleep(600)
        assertEquals("Cancel starts nothing", "[]", games())
        tap("Wander"); need(By.text("Let Duck wander?")); need(By.text("Cancel")); phone.findObjects(By.text("Wander")).last().click()
        eventually("it wanders") { "solo" in games() }
        tap("Stop wandering")
        eventually("it stopped") { games() == "[]" }
        need(By.text("Wander"))
    }
    @Test fun lookAroundAndExplore() {
        open()
        for (one in listOf("Look around", "Explore")) {
            tap(one)
            eventually("$one: it does") { steps() != null }
            tap(named("Stop all ducks"))
            eventually("Stop ends it") { steps() == null }
            goOn(); Thread.sleep(500)
        }
    }
    @Test fun forgettingAsksFirst() {
        open()
        tap(named("More")); tap("Forget the map…"); need(By.text("Forget the map?")); tap("Cancel"); Thread.sleep(400)
        tap(named("More")); tap("Forget the map…"); tap("Forget the map")
        need(By.text("The map starts again"))
    }
    @Test fun listLegendAndDistances() {
        open()
        tap(named("What the marks mean")); need(By.text("Walls and furniture")); tap(named("What the marks mean"))
        tap(named("What is on the map")); need(By.text("On the map")); phone.pressBack()
        tap("Distances"); need(By.textStartsWith("Nearest thing")); tap("Map"); map
    }
    @Test fun sideways() {
        open()
        phone.setOrientationLeft()
        eventually("it lies on its side") { phone.displayWidth > phone.displayHeight }
        need(starts("Duck at ")); Thread.sleep(800)
        duck().let { phone.click(it.x.toInt(), it.y.toInt()) }
        need(By.textStartsWith("At ")); tap(named("Close")); need(By.text("Wander"))
    }
    /** Somebody lives with that one, so nothing of it walks by itself without a yes. */
    @Test fun aRealDuckAsksFirst() {
        robot.stop(release = true)
        open(robot, Screen.map)
        need(By.text("One map at a time")); tap("Duck"); need(starts("Map of "))
        assertFalse("Without its controls it cannot", can("Explore"))
        tap("Enable"); tap("Enable controls")
        // Only the screen that has the controls is told that they are its own. For others the duck is busy.
        eventually("the controls are taken") { robot.state().bool("control.busy") }
        for ((name, asks) in listOf("Look around" to "Look all around?", "Explore" to "Explore?")) {
            eventually("$name is possible") { can(name) }; Thread.sleep(400)
            tap(name); need(By.text(asks)); need(By.textContains("Is the floor clear, with no stairs or edges?")); tap("Cancel"); Thread.sleep(500)
            assertNull("Cancel starts nothing", steps(robot))
        }
        robot.stop(release = true)
    }
}
