package technology.tiny.quack.drive

import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.AppCase
import technology.tiny.quack.Fingers
import technology.tiny.quack.Way
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.drove
import technology.tiny.quack.eventually

/** Every drawer, by finger, with the dashboard as the witness. */
class TrayTests : AppCase() {
    private fun tray(name: String) { walk; tap(By.text(name)); need(named("Close")) }
    private fun effect() = sim.state().text("control.effect")
    private fun size(path: String) = (sim.state().at(path) as? JSONArray)?.length() ?: 0
    /** Puts a finger on a part of a slider. */
    private fun UiObject2.set(share: Double) { val at = visibleBounds; phone.click((at.left + at.width() * share).toInt(), at.centerY()) }

    /** Back closes what is open over the screen first. Only then it leaves. */
    @Test fun backClosesTheDrawerFirst() {
        open()
        for (name in listOf("Moves", "Combo")) {
            tray(name); phone.pressBack()
            eventually("$name is closed") { !has(named("Close")) }
            assertEquals("Still driving", Screen.drive, AppModel.shared.tab); walk
        }
        phone.pressBack()
        eventually("Back again leaves") { AppModel.shared.tab == Screen.duck && !has(named("Walk")) }
    }
    @Test fun backClosesMenusAndQuestions() {
        open()
        tap(named("What to show")); need(By.text("3D duck")); phone.pressBack()
        eventually("the menu is closed") { !has(By.text("3D duck")) }
        press(starts("Small picture")); need(By.text("Hide")); phone.pressBack()
        eventually("the menu of the small picture is closed") { !has(By.text("Hide")) }
        tray("Faces"); scrolled("Devastated").click(); need(By.text("Play it")); phone.pressBack()
        eventually("the question is closed") { !has(By.text("Play it")) }
        assertEquals("Nothing was played", "", effect())
        assertEquals("Still driving", Screen.drive, AppModel.shared.tab); need(named("Close"))
    }
    @Test fun moves() {
        open(); tray("Moves")
        tap("Kick right")
        eventually("the duck kicks") { effect() == "kick_right" }
        eventually("the kick ends", 12.0) { effect().isEmpty() }
        tap(named("Close")); walk
    }
    @Test fun facesAndFavourites() {
        open(); tray("Faces")
        tap("Laugh")
        eventually("it laughs") { effect() == "laugh" }
        eventually("it is done", 14.0) { effect().isEmpty() }
        press(By.text("Laugh"))
        val add = phone.hasObject(By.text("Add to favourites"))
        tap(if (add) "Add to favourites" else "Remove from favourites")
        tap(named("Close")); walk
        eventually("the row of favourites follows") { pinned("Laugh") == add }
        tray("Faces"); press(By.text("Laugh")); tap(if (add) "Remove from favourites" else "Add to favourites"); tap(named("Close")); walk
        eventually("and back again") { pinned("Laugh") != add }
    }
    /** The row is longer than the screen, and only what is on the screen can be found. */
    private fun pinned(text: String): Boolean {
        repeat(6) { if (has(By.text(text))) return true; need(named("Favourites")).scroll(Direction.RIGHT, 0.8f) }
        repeat(6) { if (has(By.text(text))) return true; need(named("Favourites")).scroll(Direction.LEFT, 0.8f) }
        return false
    }
    /** It also sits the duck down, so it asks. Cancel does nothing. */
    @Test fun aFaceThatSitsAsksFirst() {
        open(); tray("Faces")
        val sad = scrolled("Devastated"); sad.click()
        tap("Cancel"); Thread.sleep(500)
        assertEquals("", effect())
        scrolled("Devastated").click(); tap("Play it")
        eventually("it plays") { effect() == "devastated" }
        tap(named("Stop all ducks"))
        eventually("Stop ends it") { effect().isEmpty() }
    }
    private fun scrolled(text: String): UiObject2 {
        repeat(6) { phone.findObject(By.text(text))?.let { return it }; need(By.scrollable(true)).scroll(Direction.DOWN, 0.6f) }
        return need(By.text(text))
    }
    @Test fun sounds() {
        open(); tray("Sounds")
        tap("Chirp")
        with(named("Volume")) { it.set(0.3) }
        eventually("the volume went down") { (sim.state().number("volume") ?: 0.0) < 42 }
        val held = need(named("Wheee, hold"))
        Fingers.play(Way.hold(middle(held), seconds = 1.2))
        tap("Mute"); tap("Unmute")
        with(named("Volume")) { it.set(0.7) }
        eventually("and up again") { (sim.state().number("volume") ?: 0.0) > 55 }
    }
    @Test fun light() {
        open(); tray("Light")
        tap(named("Blue"))
        eventually("the light is blue") { sim.state().let { it.bool("light.on") && it.text("light.color") == "blue" } }
        with(named("Brightness")) { it.set(0.4) }
        eventually("it is dimmer") { (sim.state().number("light.level") ?: 1.0) < 0.65 }
        tap("On")
        eventually("the light is off") { !sim.state().bool("light.on") }
    }
    @Test fun body() {
        open(); tray("Body")
        with(named("Turn")) { it.set(0.75) }
        eventually("the head turns") { sim.state().looksAside > 5 }
        tap("Straighten")
        eventually("the head is straight") { sim.state().looksAside < 3 }
        scrolled("Sit down").click()
        eventually("it sits", 12.0) { sim.state().bool("seat") }
        eventually("it can stand up") { phone.findObject(By.text("Stand up")) != null && effect().isEmpty() }
        tap(named("Close")); need(By.textContains("It sits"))
        val sitting = watch(walk.let { Way.push(middle(it), middle(it, down = -60), seconds = 1.0) })
        assertTrue("A sitting duck does not walk", sitting.drove.isEmpty())
        tap("Stand up")
        eventually("it stands", 12.0) { !sim.state().bool("seat") }
        eventually("the hint is gone") { !has(By.textContains("It sits")) }
    }
    @Test fun combo() {
        open(); tray("Combo")
        tap("Add step"); tap("Sounds"); tap("Chirp"); phone.pressBack()
        tap("Add step"); tap("Write a step")
        type("wait 1"); tap("Add")
        tap("Play")
        eventually("the combo runs") { size("control.combo.steps") == 2 }
        eventually("it ends", 15.0) { size("control.combo.steps") == 0 }
        tap("More"); tap("Save")
        type("Hello there"); tap("Save")
        tap("More"); tap("Clear")
        tap(named("Play Hello there"))
        eventually("the kept combo runs") { size("control.combo.steps") > 0 }
        tap(named("Stop all ducks"))
        eventually("Stop ends it") { size("control.combo.steps") == 0 }
        press(By.text("Hello there")); tap("Delete")
        eventually("it is deleted") { !has(By.text("Hello there")) }
    }
    @Test fun games() {
        open(); tray("Games")
        tap("Theremin")
        eventually("the game runs") { size("games") == 1 }
        tap("End game")
        eventually("the game ended") { size("games") == 0 }
        tap("Theremin")
        eventually("it runs again") { size("games") == 1 }
        tap(named("Stop all ducks"))
        eventually("Stop ends the game") { size("games") == 0 }
    }
}
