package technology.tiny.quack.talk

import android.graphics.PointF
import androidx.test.uiautomator.By
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import technology.tiny.quack.Fingers
import technology.tiny.quack.Way
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.eventually

/** What the agents suggest above the field. The local agent sets it with the word "suggest". */
class ChipTests : TalkCase() {
    private val offered get() = AppModel.shared.flock?.chips?.suggested("duck").orEmpty().map { it.label }
    private fun suggested(words: String, vararg labels: String, screen: Screen = Screen.talk) {
        alone(); talk(screen = screen)
        assumeTrue("This dashboard has no chips", runCatching { sim.call("DELETE", "chips?duck=duck") }.isSuccess)
        elsewhere("suggest $words")
        for (label in labels) need(By.text(label))
    }

    @Test fun nothingChangesUnderAFinger() {
        suggested("First one", "First one")
        // Beside the chip: a finger that rests on it would open its menu.
        val row = need(By.text("First one")).visibleCenter
        val finger = thread { Fingers.play(Way.hold(PointF(8f, row.y.toFloat()), seconds = 4.0)) }
        Thread.sleep(300)
        elsewhere("suggest Second one")
        eventually("the app has heard", 3.0) { offered == listOf("Second one") }
        Thread.sleep(500)
        assertTrue("It waits for the finger", has(By.text("First one")) && !has(By.text("Second one")))
        finger.join()
        need(By.text("Second one")); assertFalse(has(By.text("First one")))
    }
    /** On the Duck tab nobody sees the conversation, so the whole words stand above the answer. */
    @Test fun aTapSendsAllTheWords() {
        suggested("How are you now? = battery | Hello there", "How are you now?", "Hello there", screen = Screen.duck)
        Thread.sleep(600)
        tap("How are you now?")
        need(By.text("“battery”")); need(text("Battery 86%"), 10.0)
        assertTrue(arrived("\"battery\"") && !arrived("How are you now?\""))
        eventually("what was taken is gone") { offered == listOf("Hello there") && has(By.text("Hello there")) && !has(By.text("How are you now?")) }
        elsewhere("suggest")
    }
    @Test fun menuShowsAllTheWordsAndClears() {
        suggested("Go home = Walk back to your charger | Hello there", "Go home")
        need(By.text("Go home")).longClick()
        need(By.text("“Walk back to your charger”"))
        tap("Edit first")
        eventually("the words are in the field") { AppModel.shared.chat.draft == "Walk back to your charger" }
        eventually("the keyboard is up") { keyboard }
        main { AppModel.shared.chat.draft = "" }
        hideKeyboard()
        need(By.text("Hello there")).longClick(); tap("Clear suggestions")
        need(By.text("Battery?"))
        assertEquals(emptyList<String>(), offered)
    }
}
