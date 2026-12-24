package technology.tiny.quack.moves

import android.widget.EditText
import androidx.test.uiautomator.By
import java.util.regex.Pattern
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.DuckCase
import technology.tiny.quack.app.Screen
import technology.tiny.quack.eventually

/** The library of moves. The gallery comes from Hugging Face through the private dashboard, so these need the Internet. */
class MovesTests : DuckCase() {
    /** The library keeps its search as long as the app is connected, and all tests share one app. */
    private fun library() {
        alone(); open(screen = Screen.moves)
        need(By.clazz(EditText::class.java))
        phone.findObject(named("Clear the search"))?.click()
        eventually("nothing is searched") { !has(named("Clear the search")) }
        // Every test begins with a Stop, which leaves motion on.
        need(starts("Run "), 12.0)
        eventually("it may move") { canRun() }
        // A cleared search moves the list once more, and a tap would miss.
        phone.waitForIdle(1000); Thread.sleep(800)
    }
    /** A button's description is a node of its own that knows nothing of the button being off; its parent does. */
    private fun canRun() = need(starts("Run ")).parent.isEnabled
    private fun effect() = sim.state().text("control.effect")
    /** What the dashboard says the duck knows, so no move is written down here. */
    private fun moves(): List<JSONObject> = (sim.state().at("moves") as? JSONArray)?.let { all -> List(all.length()) { all.getJSONObject(it) } }.orEmpty()
    private fun known(): List<String> = moves().map { it.getString("label") }
    private fun search(words: String) {
        need(By.clazz(EditText::class.java)).text = words
        need(starts(words), 30.0).click()
    }

    @Test fun runAMove() {
        library()
        need(starts("Run "), 12.0).click()
        eventually("a move runs") { effect().isNotEmpty() }
        eventually("it ends", 12.0) { effect().isEmpty() }
    }
    @Test fun stopEndsAMove() {
        library()
        val long = moves().maxBy { it.getDouble("seconds") }
        assertTrue("Long enough to be stopped", long.getDouble("seconds") > 2)
        tap(named("Run ${long.getString("label")}"))
        eventually("it runs") { effect().isNotEmpty() }
        tap(named("Stop all ducks"))
        eventually("it stopped at once", 1.0) { effect().isEmpty() }
        eventually("motion stays on, so the next one can run") { canRun() }
    }
    @Test fun searchFilterAndPage() {
        library()
        val official = By.text("Official")
        find(official).click(); eventually("the filter is on") { phone.findObject(official)?.let { it.isChecked || it.parent.isChecked || it.parent.isSelected } == true }
        tap(official)
        search("Flamingo")
        tap(named("Bookmark")); tap(named("Remove bookmark")); need(named("Bookmark"))
        tap(named("Back")); need(By.clazz(EditText::class.java))
    }
    @Test fun rehearse() {
        library()
        tap(By.text(known().first { has(By.text(it)) }))
        find(By.text("Rehearse")).click()
        eventually("the rehearsal can be watched", 60.0) { has(named("The rehearsal in 3D")) }
        // Its answer is below it, which may be further down than the screen shows.
        find(By.text(Pattern.compile("It stayed up|It fell over")))
        assertEquals("Only the rehearsal moved", "", effect())
    }
    /** Learning, running and forgetting a published move. */
    @Test fun teachRunAndForget() {
        library()
        search("Happy hop")
        find(By.text("Teach Duck")).click()
        // It rehearses first, and the replay above moves this card down.
        eventually("the dashboard has it", 90.0) { "Happy hop" in known() }
        find(By.text("Try it now"))
        find(named("Run Happy hop")).click()
        eventually("it hops") { effect().isNotEmpty() }
        eventually("it is done", 12.0) { effect().isEmpty() }
        find(named("More")).click(); tap("Forget it")
        assertTrue("It asks first", has(By.text("Forget Happy hop?")))
        tap("Cancel"); eventually("the question is gone") { !has(By.text("Forget Happy hop?")) }
        assertTrue("Cancel changes nothing", "Happy hop" in known())
        find(named("More")).click(); tap("Forget it"); need(By.text("Forget Happy hop?")); tap("Forget it")
        eventually("Duck forgot it", 30.0) { "Happy hop" !in known() }
        find(By.text("Teach Duck"))
        assertFalse(has(By.text("Try it now")))
    }
}
