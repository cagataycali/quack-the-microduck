package technology.tiny.quack.talk

import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import technology.tiny.quack.DuckCase
import technology.tiny.quack.Server
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.eventually

/** What Talk's tests share: the field, and what the dashboard has heard. */
abstract class TalkCase : DuckCase() {
    /** Compose hangs the name of a field below it, as a part of its own. */
    protected val field: BySelector = By.clazz("android.widget.EditText").hasChild(By.descStartsWith("Ask "))
    protected fun talk(server: Server = sim, screen: Screen = Screen.talk) {
        main { AppModel.shared.chat.let { it.cancel(); it.only = null; it.draft = "" } }
        open(server, screen); need(field, 15.0)
    }
    /** Puts all of it there at once, as Voice Access does. Typed on the phone's keyboard it would be "corrected". */
    protected fun write(words: String) {
        tap(field)
        eventually("the keyboard is up") { keyboard }
        need(field).text = words
        eventually("“$words” is in the field") { AppModel.shared.chat.draft == words }
    }
    protected fun say(words: String) { write(words); tap(named("Send")) }
    /** Says it to the dashboard from somewhere else. */
    protected fun elsewhere(words: String, server: Server = sim) { server.call("POST", "chat", mapOf("message" to words, "peer" to "", "picture" to false)) }
    protected fun arrived(words: String, server: Server = sim) = words in server.call(path = "chat/history").toString()
    protected val keyboard get() = "mInputShown=true" in shell("dumpsys input_method")
    protected fun hideKeyboard() { if (keyboard) phone.pressBack(); eventually("the keyboard is gone") { !keyboard } }
}
