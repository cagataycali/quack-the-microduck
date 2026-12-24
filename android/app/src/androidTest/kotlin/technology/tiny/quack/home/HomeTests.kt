package technology.tiny.quack.home

import android.graphics.PointF
import androidx.test.uiautomator.By
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.DuckCase
import technology.tiny.quack.Server
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.eventually

/** The Duck tab: favourites, the two pictures, choosing ducks, and the ways out. */
class HomeTests : DuckCase() {
    private fun home(server: Server = sim) {
        main { HomePlace.side = HomeSide.twin; HomePlace.corner = HomeCorner.bottomTrailing }
        open(server, Screen.duck)
        need(named("Edit favourites"), 15.0)
    }

    /** The test's duck is called Duck too, and its name is further up. */
    private fun tab(name: String) { need(By.text(name)); phone.findObjects(By.text(name)).maxBy { it.visibleCenter.y }.click(); phone.waitForIdle(500) }
    /** Pushes the row of favourites until this one is in sight. */
    private fun swipe(name: String) {
        repeat(6) {
            if (has(By.text(name))) return
            val row = need(named("Favourites")).visibleBounds
            phone.swipe(row.right - 120, row.centerY(), row.left + 120, row.centerY(), 20)
            // A finger on a row that still rolls only stops it.
            Thread.sleep(1200)
        }
    }
    /** Favourites are shared with Drive, so the change must arrive there too. */
    @Test fun favourites() {
        alone(); home()
        val before = AppModel.shared.shelf.pins
        try {
            tap(named("Edit favourites"))
            find(By.text("Laugh")).click()
            tap("Done"); goOn()
            swipe("Laugh"); tap("Laugh")
            eventually("it laughs") { sim.state().text("control.effect") == "laugh" }
            tap(named("Stop all ducks"))
            tab("Drive"); swipe("Laugh"); need(By.text("Laugh"))
            tab("Duck"); tap(named("Edit favourites"))
            // The first one is only for its place in the row. The ticked one below takes it out.
            find(By.checked(true).hasDescendant(By.text("Laugh"))).click(); tap("Done")
            eventually("it is gone again") { AppModel.shared.shelf.pins?.none { it.name == "laugh" } == true }
        } finally { main { AppModel.shared.shelf.let { shelf -> before?.let(shelf::arrange) } } }
    }
    /** The handle carries a favourite below the next one, and the page shows them in that order. */
    @Test fun orderTheFavourites() {
        alone(); home()
        tap(named("Edit favourites"))
        val names = listOf("Angry", "Curious")
        // The handles are at the right end of the rows.
        val handle = phone.displayWidth - 42 * context.resources.displayMetrics.density
        need(By.text("Done"))
        val (first, second) = names.map { need(By.text(it)).visibleCenter.y.toFloat() }
        drag(PointF(handle, first), PointF(handle, second + 12))
        eventually("they changed places") { AppModel.shared.shelf.pins?.take(2)?.map { it.name } == listOf("curious", "angry") }
        tap("Done")
        val page = names.map { need(By.text(it)).visibleBounds }
        assertTrue("Curious comes first now", page[1].top < page[0].top || page[1].left < page[0].left)
    }
    /** The small picture goes where it is dragged, and stays there. */
    @Test fun dragTheSmallPicture() {
        alone(); home()
        val wide = phone.displayWidth
        val start = need(named("Camera")).visibleCenter
        val goals = listOf(HomeCorner.topLeading to PointF(wide * 0.16f, start.y * 0.4f), HomeCorner.bottomTrailing to PointF(start.x.toFloat(), start.y.toFloat()), HomeCorner.bottomLeading to PointF(wide * 0.16f, start.y.toFloat()))
        for ((corner, to) in goals) {
            drag(middle(need(named("Camera"))), to)
            eventually("it is at $corner") { HomePlace.corner == corner && (need(named("Camera")).visibleCenter.x < wide / 2) == corner.isLeft }
        }
        tab("Map"); tab("Duck")
        assertTrue("The corner is remembered", need(named("Camera")).visibleCenter.x < wide / 2)
    }
    /** A simulated duck has no camera, so a tap says so and swaps nothing. */
    @Test fun smallPictureWithoutACamera() {
        alone(); home()
        tap(named("Camera")); need(text("A simulated duck has no camera"))
        assertEquals(HomeSide.twin, HomePlace.side)
    }
    @Test fun swapCameraAndTwin() {
        home(robot)
        tap(named("Show the camera large"))
        need(By.descContains("in 3D large")).click()
        need(named("Show the camera large"))
    }
    @Test fun chooseADuckAndAllDucks() = withPuddle {
        home()
        tap(starts("Duck,")); tap("All ducks")
        tap(named("Duck takes part")); tap(named("Duck is left out")); need(named("Duck takes part"))
        tap(starts("All ducks")); tap("Puddle")
        need(named("Edit favourites"))
        eventually("Puddle is shown") { has(starts("Puddle,")) }
        assertNotEquals("duck", AppModel.shared.flock?.focus?.id)
    }
    /** Motion is switched on the picture itself, and a real duck asks before it may move. */
    @Test fun motionOnThePicture() {
        robot.stop(release = true); home(robot)
        tap("Switch motion on"); need(By.textStartsWith("Switch motion on for")); phone.pressBack()
        eventually("the sheet is gone") { !has(By.textStartsWith("Switch motion on for")) }
        assertTrue("Going back switches nothing on", !robot.state().bool("control.armed"))
        tap("Switch motion on"); agree()
        eventually("it may move", 20.0) { robot.state().bool("control.armed") }
        tap(starts("Duck: ")); tap("Switch motion off")
        eventually("it may not") { !robot.state().bool("control.armed") }
        need(By.text("Switch motion on"))
    }
    /** Picture, favourites and agents are above the suggestions, so nobody has to scroll. */
    @Test fun everythingFitsOnOneScreen() {
        alone(); home()
        val thinker = need(named("Thinker")).visibleBounds
        assertTrue("Thinker ends at ${thinker.bottom}", thinker.height() > 0 && thinker.bottom < need(By.text("Battery?")).visibleBounds.top)
    }
    @Test fun waysOut() {
        alone(); home()
        for (way in listOf("Telemetry", "Settings")) { tap(named(way)); tap(named("Back")); need(named("Edit favourites")) }
        find(By.text("All agents")).click(); need(named("Back"))
    }
}
