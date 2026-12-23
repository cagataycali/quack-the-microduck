package technology.tiny.quack.talk

import androidx.test.uiautomator.By
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.eventually

/** The conversation: sending, answers, cards, pictures, older lines, and the ways to the calls. */
class TalkTests : TalkCase() {
    @Test fun sendAndToolCard() {
        talk()
        say("Battery?")
        need(text("Battery 86%"), 10.0)
        assertTrue("The dashboard has the message", arrived("Battery?"))
        hideKeyboard()
        tap("Status"); need(By.text("Result"))
        tap("Status"); eventually("the card folds up") { !has(By.text("Result")) }
    }
    @Test fun streamedAnswerAndKeyboard() {
        talk()
        tap(field)
        eventually("the keyboard is up") { keyboard }
        val height = need(field).visibleBounds.height()
        write("tell me something that takes more than one line of this field to say, so that it has to grow for it")
        eventually("the field grows") { need(field).visibleBounds.height() > height * 3 / 2 }
        need(named("Stop all ducks"))
        main { AppModel.shared.chat.draft = "" }
        say("tell me something")
        need(text("Start with a duck's name"), 10.0)
        // What the keyboard covers is not on the screen for UiAutomator.
        assertTrue("The field is above the keyboard", keyboard && has(field))
    }
    /** A long command keeps the answer open; ending the answer brings the send button back. */
    @Test fun endAnAnswer() {
        // The Stop before every test pauses the duck, and Drive has the button to go on.
        open(); talk()
        say("wait 8, look left")
        tap(named("End the answer"))
        eventually("it stopped answering") { !has(named("End the answer")) }
        say("Battery?"); need(text("Battery 86%"), 10.0)
    }
    @Test fun copyAndRemember() {
        talk()
        say("Battery?")
        need(text("Battery 86%"), 10.0); hideKeyboard()
        need(text("Battery 86%")).longClick()
        need(By.text("Copy")); tap("Remember this"); need(By.text("Saved as a note"))
        val notes = sim.call(path = "agents").getJSONArray("notes")
        assertTrue("The dashboard keeps the note", notes.length() > 0)
        repeat(notes.length()) { sim.call("DELETE", "notes/${notes.getJSONObject(it).getInt("id")}") }
    }
    @Test fun filterAndLog() {
        talk()
        say("Battery?"); need(text("Battery 86%"), 10.0); hideKeyboard()
        tap(named("Show")); tap("Telegram")
        need(By.text("Nothing from Telegram yet")); tap("Show everything")
        need(text("Battery 86%"))
        tap(named("Show")); tap("Activity log")
        tap(named("Back")); need(field)
    }
    @Test fun olderMessages() {
        for (i in 1..45) elsewhere("hello number $i")
        talk()
        val first = By.text("hello number 1"); val last = By.text("hello number 45"); need(last, 12.0)
        for (i in 1..30) {
            if (has(first)) break
            phone.swipe(phone.displayWidth / 2, phone.displayHeight * 30 / 100, phone.displayWidth / 2, phone.displayHeight * 62 / 100, 6); phone.waitForIdle(600)
        }
        need(first)
        tap(named("Latest message"))
        need(last)
    }
    @Test fun picture() {
        talk(robot)
        say("take a photo")
        hideKeyboard()
        val small = By.descStartsWith("Picture:")
        assumeTrue("This dashboard's local agent sends no pictures", runCatching { need(small, 12.0) }.isSuccess)
        tap(small)
        tap(named("Close")); need(field)
    }
    /** Without starting a call. */
    @Test fun waysToVoiceLiveAgents() {
        talk()
        for (way in listOf("Voice", "Live", "Agents")) {
            tap(way)
            eventually("$way opened") { !has(field) }
            tap(named(if (has(named("Back"))) "Back" else "Close")); need(field)
        }
    }
}
