package technology.tiny.quack.talk

import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Test
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.eventually

/**
 * Nothing goes to an AI service before the person allowed it. The model is at an address that does not exist, so
 * nothing leaves this computer after a yes either.
 */
class ConsentTests : TalkCase() {
    private fun choose(vararg agent: Pair<String, Any>) {
        val now = robot.call(path = "config")
        robot.call("PUT", "config", mapOf("personality" to now.optString("personality"), "agent_gestures" to now.optBoolean("agent_gestures", true), "agent" to JSONObject(agent.toMap())))
    }
    @After fun local() { choose("provider" to "local") }
    /** It is far down in a list that grows. */
    private fun privacy() {
        open(robot, Screen.settings)
        val row = By.text("Privacy")
        repeat(3) { if (!has(row)) runCatching { find(row) } }
        // While the list still moves, a tap only stops it.
        eventually("the list stands still") { val before = need(row).visibleBounds; Thread.sleep(300); before == need(row).visibleBounds }
        need(row).click(); need(By.text("AI services"))
    }
    /** They are at the top, once the dashboard has said where things go. */
    private fun switch(row: String): UiObject2 = need(By.checkable(true).hasDescendant(By.text(row)), 20.0)

    /** Every question names everybody who gets something. Nothing is allowed here, and nothing is sent. */
    @Test fun everyQuestion() {
        choose("provider" to "openai", "model" to "gpt-6-sol", "api_key" to "not-a-real-key")
        choose("provider" to "anthropic", "model" to "claude-sonnet-5-6", "api_key" to "not-a-real-key")
        robot.call("PUT", "agents/voice", mapOf("provider" to "gemini", "model" to "", "voice" to "", "api_key" to "not-a-real-key"))
        privacy()
        val all = listOf(
            "Messages and notes" to "Send your messages to Anthropic?", "Voice calls" to "Send your voice to Google?",
            "Live sessions" to "Send your camera and voice to OpenAI?", "The Thinker" to "Send what your duck sees to Anthropic?",
        )
        for ((row, title) in all) {
            switch(row).click()
            need(By.text(title), 10.0); need(By.text("Allow"))
            tap("Not now")
            eventually("$row stays off") { !has(By.text(title)) && !switch(row).isChecked }
        }
    }
    @Test fun notNowThenAllow() {
        // An address of its own each time, because the app remembers a yes.
        val n = (1000..9999).random()
        val words = "Hello $n"
        val question = By.text("Send your messages to m$n.invalid?")
        choose("provider" to "compatible", "model" to "tiny", "url" to "https://m$n.invalid/v1", "api_key" to "not-a-real-key")
        talk(robot)
        say(words)
        need(question, 10.0)
        tap("Not now")
        eventually("the words are back where they were typed") { AppModel.shared.chat.draft == words }
        assertFalse("Not now sends nothing", arrived(words, robot))

        tap(named("Send"))
        need(question, 10.0)
        tap("Allow")
        eventually("the message arrives after a yes", 15.0) { arrived(words, robot) }

        // Taken back in Settings, it asks once more.
        privacy()
        eventually("it is on") { switch("Messages and notes").isChecked }
        switch("Messages and notes").click()
        eventually("it is off") { !switch("Messages and notes").isChecked }
    }
}
