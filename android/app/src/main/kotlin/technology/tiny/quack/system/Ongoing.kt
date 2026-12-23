package technology.tiny.quack.system

import android.content.Context
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import technology.tiny.quack.QuackApp
import technology.tiny.quack.kit.DuckActivity

/**
 * Everything that runs now and has a notification: at most one card for each kind. [QuackService] shows them and keeps
 * the app alive meanwhile, also when notifications are switched off. Use it on the main thread.
 */
object Ongoing {
    data class Card(val activity: DuckActivity, val microphone: Boolean = false, /** The person swiped it away. */ val hidden: Boolean = false)

    val cards = sortedMapOf<DuckActivity.Kind, Card>()
    /** Set while the service runs. */
    internal var service: QuackService? = null

    fun show(context: Context, activity: DuckActivity, microphone: Boolean = false) {
        val old = cards[activity.kind]
        if (old != null && old.activity == activity && old.microphone == microphone) return
        cards[activity.kind] = Card(activity, microphone, old?.hidden == true && old.activity.started == activity.started)
        val service = service ?: return if (loose || !start(context)) alone(context, activity.kind) else Unit
        // Another type of service or another first card needs a new look at all of them.
        if (old == null || old.microphone != microphone) service.front() else service.draw(activity.kind)
    }
    /** With a `reason` the card says it for a moment longer. */
    fun end(activity: DuckActivity, reason: String = "") {
        // A newer one of the same kind is not the one that ended.
        val card = cards[activity.kind]?.takeIf { it.activity.started == activity.started } ?: return
        cards.remove(activity.kind)
        if (loose) { NotificationManagerCompat.from(QuackApp.shared).cancel(OngoingNote.id(activity.kind)); loose = cards.isNotEmpty() }
        service?.gone(card, reason)
    }
    /** The app stays alive and may use what it asked for, also behind a locked screen. */
    fun holds(kind: DuckActivity.Kind): Boolean = service?.holds(cards[kind] ?: return false) == true

    /** Android allows it while the app is on the screen, or right after a tap on a widget, a tile or a notification. */
    private fun start(context: Context): Boolean = try {
        ContextCompat.startForegroundService(context, QuackService.intent(context, QuackService.HOLD))
        true
    } catch (e: IllegalStateException) { refused(e); false } catch (e: SecurityException) { refused(e); false }
    /**
     * A command from another app came while Quack was closed, so a job carries it out and there is no service. The card
     * is a plain notification then, because Stop has to be within reach all the same.
     */
    private fun alone(context: Context, kind: DuckActivity.Kind) {
        val card = cards[kind]?.takeIf { !it.hidden } ?: return
        loose = true
        Channels.make(context)
        post(context, OngoingNote.id(kind), OngoingNote.of(context, card, held = false))
    }
    private var loose = false
    /** The service runs after all and shows every card itself. */
    internal fun taken() { loose = false }
    internal fun refused(why: Exception) { Log.w("Quack", "Android refused to keep the app running: ${why.message?.lines()?.firstOrNull()}") }
}
