package technology.tiny.quack

import android.graphics.PointF
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiObject2
import org.json.JSONObject

/** Tests with more than one duck, and with pages longer than the screen. */
abstract class DuckCase : AppCase() {
    /** The ids and names on the dashboard. */
    protected fun ducks(): Map<String, String> = sim.call(path = "ducks").getJSONArray("ducks").let { all -> List(all.length()) { all.getJSONObject(it) }.associate { it.getString("id") to it.getString("name") } }
    protected fun remove(id: String) { sim.call("DELETE", "ducks/$id") }
    /** Only the first duck is left. */
    protected fun alone() { for (id in ducks().keys.drop(1)) remove(id) }
    /** Runs a test with a second simulated duck, Puddle, and takes it away again. */
    protected fun withPuddle(test: (String) -> Unit) {
        alone()
        val answer: JSONObject = sim.call("POST", "ducks", mapOf("name" to "Puddle", "color" to "sky", "mode" to "sim", "host" to "", "setup" to "", "allow_motion" to true))
        val id = answer.getString("id")
        try {
            eventually("Puddle is there", 20.0) { sim.state(id).bool("online") }
            test(id)
        } finally { runCatching { remove(id) } }
    }

    /** Every test begins with Stop, and that pauses simulated ducks until somebody says go on. */
    protected fun goOn() {
        fun paused() = ducks().keys.any { !sim.state(it).bool("control.armed") }
        // One button may be for all ducks, or for one of them.
        repeat(ducks().size) { if (paused()) { tap("Switch motion on"); phone.waitForIdle(1000) } }
        eventually("the controls are on") { !paused() }
    }

    /** Scrolls until it is on the screen. */
    protected fun find(what: BySelector): UiObject2 {
        repeat(8) {
            phone.findObject(what)?.let { return it }
            phone.swipe(phone.displayWidth / 2, phone.displayHeight * 60 / 100, phone.displayWidth / 2, phone.displayHeight * 32 / 100, 20)
            // A finger on a list that still rolls only stops it.
            Thread.sleep(1000)
        }
        return need(what)
    }
    protected fun text(part: String): BySelector = By.textContains(part)
    protected fun drag(from: PointF, to: PointF) { Fingers.play(Way.push(from, to, seconds = 0.6)); phone.waitForIdle(600) }
}
