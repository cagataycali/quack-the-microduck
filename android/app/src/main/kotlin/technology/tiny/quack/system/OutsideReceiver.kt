package technology.tiny.quack.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import technology.tiny.quack.kit.Order
import technology.tiny.quack.kit.Outside
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.words

/**
 * Commands from other apps on this phone, such as Tasker or MacroDroid. What they may do, and the names of everything
 * they send, is in the kit's `Outside`. The page "Shortcuts and widgets" explains it to the person.
 */
class OutsideReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action.orEmpty()
        // Tasker sends numbers and switches as whatever type it likes.
        @Suppress("DEPRECATION") fun text(name: String): String? = try { intent.extras?.get(name)?.toString() } catch (_: RuntimeException) { null }
        val asker = Asker(text(Outside.REPLY).orEmpty(), action.removePrefix(Outside.PREFIX), text(Outside.ID).orEmpty())
        val order = try {
            val order = Outside.order(action, ::text)
            Outside.saved().refusal(order, text(Outside.SECRET), order.meant())?.let { throw QuackError.Refused(it) }
            order
        } catch (e: QuackError.Refused) {
            Log.w("Quack", "Refused ${asker.action} from another app: ${e.words}")
            return asker.answer(context, false, e.words)
        }
        if (order.kind != Order.Kind.stop) { QuackService.order(context, order, asker = asker); return }
        // Stop waits for no service and no job. A receiver may take ten seconds, and the dashboard has six.
        val later = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            val number = Outcomes.number()
            try {
                // A dashboard that takes even longer has not said that the duck stands, so the person has to know.
                if (withTimeoutOrNull(9_000) { Doing.run(context, order, number, sure = true, asker) } == null) {
                    val why = Stopping.failed(context, order.duck, QuackError.Unreachable)
                    Outcomes.tell(context, Outcomes.Outcome(number, order, Outcomes.State.Failed(why)))
                    asker.answer(context, false, why)
                }
            } finally { later.finish() }
        }
    }
}
