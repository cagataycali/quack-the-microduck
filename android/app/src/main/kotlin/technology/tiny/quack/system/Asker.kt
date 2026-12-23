package technology.tiny.quack.system

import android.content.Context
import android.content.Intent
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Outside
import technology.tiny.quack.kit.Reads
import technology.tiny.quack.kit.Writes
import technology.tiny.quack.kit.sparse

/** Another app that waits for an answer: its package, the name of the command, and what it sent to know its question again. */
data class Asker(val app: String, val action: String, val id: String) : Writes {
    override val json: JSON get() = sparse("app" to app, "action" to action, "id" to id)

    internal fun answer(context: Context, state: Outcomes.State) = when (state) {
        Outcomes.State.Running -> {}
        is Outcomes.State.Asks -> answer(context, false, "${state.question.text} ${state.question.title} Quack asks in a notification.")
        is Outcomes.State.Done -> answer(context, true, state.answer.text)
        is Outcomes.State.Failed -> answer(context, false, state.why)
    }
    /** Only to the app that asked. Without a package nobody hears it. */
    fun answer(context: Context, ok: Boolean, text: String) {
        if (app.isEmpty()) return
        context.sendBroadcast(Intent(Outside.ANSWER).setPackage(app).putExtra("ok", ok).putExtra("text", text).putExtra("action", action).putExtra(Outside.ID, id))
    }
    companion object : Reads<Asker> {
        override fun read(json: JSON): Asker? = Asker(json["app"].string ?: return null, json["action"].string ?: "", json["id"].string ?: "")
    }
}
