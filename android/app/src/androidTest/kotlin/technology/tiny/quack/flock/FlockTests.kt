package technology.tiny.quack.flock

import android.widget.EditText
import androidx.test.uiautomator.By
import org.junit.Assert.assertEquals
import org.junit.Test
import technology.tiny.quack.DuckCase
import technology.tiny.quack.app.Screen
import technology.tiny.quack.eventually

/** Many ducks, their forms, commands for several, and the search. */
class FlockTests : DuckCase() {
    @Test fun addChangeAndRemoveADuck() {
        alone(); open(screen = Screen.flock)
        tap(named("Add a duck"))
        val add = By.text("Simulated duck")
        eventually("it can be added") { need(add).parent.isEnabled }
        tap(add)
        need(text("joined the flock"))
        eventually("the dashboard has two") { ducks().size == 2 }
        val new = ducks().values.last()
        find(named("More for $new")).click(); tap("Duck settings")
        need(By.clazz(EditText::class.java)).text = "Pebble"
        tap("Lavender"); tap("Save")
        eventually("it is called Pebble") { "Pebble" in ducks().values }
        eventually("the form closed") { !has(By.text("Duck settings")) }
        find(named("More for Pebble")).click(); tap("Duck settings")
        find(By.text("Remove Pebble")).click(); tap("Remove")
        eventually("it left") { ducks().values.toList() == listOf("Duck") }
        need(text("left the flock"))
    }
    @Test fun commandsForSeveral() = withPuddle { id ->
        open(screen = Screen.flock)
        fun seats() = listOf("duck", id).map { sim.state(it).bool("seat") }
        // Opening the app chose only the first one.
        need(text("Commands go to Duck"), 15.0); tap("Choose"); tap("Every duck")
        need(text("Commands go to all 2 ducks")); goOn()
        tap("Sit"); eventually("both sit", 15.0) { seats() == listOf(true, true) }
        tap("Stand"); eventually("both stand", 15.0) { seats() == listOf(false, false) }
        find(named("Commands go to Puddle")).click()
        need(text("Commands go to Duck"))
        // Puddle's card may be so far down that the commands are under the title bar now.
        phone.swipe(phone.displayWidth / 2, phone.displayHeight * 35 / 100, phone.displayWidth / 2, phone.displayHeight * 75 / 100, 20); Thread.sleep(1000)
        tap("Expression"); find(By.text("Laugh")).click()
        eventually("only Duck laughs") { sim.state("duck").text("control.effect") == "laugh" }
        assertEquals("Puddle was left out", "", sim.state(id).text("control.effect"))
        tap("Choose"); tap("Every duck")
        need(text("Commands go to all 2 ducks"))
        tap(named("Stop all ducks"))
    }
    @Test fun searchAndOpen() {
        alone(); open(screen = Screen.flock); goOn()
        val field = By.clazz(EditText::class.java)
        tap("Ducks, moves, places, settings"); need(field).text = "battery"
        tap("Care"); tap(named("Back"))
        need(field).text = "laugh"
        tap("Laugh"); tap("Play now")
        eventually("it laughs") { sim.state().text("control.effect") == "laugh" }
    }
}
