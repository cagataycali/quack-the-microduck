package technology.tiny.quack.system

import android.app.KeyguardManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.R
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.Answer
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.DuckActivity
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.News
import technology.tiny.quack.kit.Order
import technology.tiny.quack.kit.Steps
import technology.tiny.quack.kit.run
import technology.tiny.quack.kit.words

/** Carries out an order that came from outside the app's window, and says what came of it where the person will see it. */
internal object Doing {
    /** Below 100 are the notifications of this file, from 100 on those of [OngoingNote]. */
    private const val ANSWER = 91
    const val QUESTION = 92

    /** Tells what happened. Null when the person has to say yes first; that is asked in a notification. */
    suspend fun run(context: Context, order: Order, number: Long, sure: Boolean, asker: Asker? = null): Unit = withContext(Dispatchers.Main) {
        fun tell(state: Outcomes.State) { Outcomes.tell(context, Outcomes.Outcome(number, order, state)); asker?.answer(context, state) }
        // A widget on the locked screen, or a tile. Stop and what is harmless go on.
        if (!order.isFree && asker == null && context.getSystemService(KeyguardManager::class.java).isDeviceLocked) {
            tell(Outcomes.State.Failed("Unlock the phone first."))
            return@withContext
        }
        tell(Outcomes.State.Running)
        if (order.kind == Order.Kind.stop) {
            val why = Stopping.now(context, order.meant()?.id ?: order.duck)
            tell(if (why == null) Outcomes.State.Done(Answer("Stopped")) else Outcomes.State.Failed(why))
            return@withContext
        }
        val began = Clock.now()
        try {
            val answer = linked(number) { carded(context, order) { progress -> order.run(sure, progress = progress) } }
            answer.picture?.let { picture -> order.meant()?.let { Album.save(it.id, picture) } }
            tell(Outcomes.State.Done(answer))
            // Widgets and tiles say how it is now, not how it was before.
            if (order.stirs) launch { News.load(fresh = 0.0); Board.changed(context) }
            // Whoever waited that long has put the phone away.
            if (Outcomes.watched != number && asker == null && (order.answers || Clock.now() - began > 8) && !AppModel.shared.visible) said(context, order, answer.text, bad = !answer.finished)
        } catch (e: CancellationException) { tell(Outcomes.State.Failed("Stopped")); throw e } catch (e: Steps.Question) {
            tell(Outcomes.State.Asks(e))
            if (Outcomes.watched != number) ask(context, order, e, asker)
        } catch (e: Exception) {
            tell(Outcomes.State.Failed(e.words))
            if (Outcomes.watched != number && asker == null) said(context, order, e.words, bad = true)
        }
    }
    /**
     * A command that begins while Quack is on the screen uses the app's own link. That one closes when the person leaves,
     * and the dashboard then ends what was begun over it. So it stays open until the command is done.
     */
    private suspend fun <T> linked(number: Long, job: suspend () -> T): T {
        val model = AppModel.shared
        // Without an open one the command brings its own.
        if (model.flock?.connection != Flock.Connection.open) return job()
        val reason = "order $number"
        model.awake += reason
        try { return job() } finally { model.awake -= reason }
    }
    private val Order.answers: Boolean get() = kind == Order.Kind.tell || kind == Order.Kind.see || kind == Order.Kind.check

    /** What moves the duck is shown while it goes on, with its steps and Stop. */
    private suspend fun carded(context: Context, order: Order, job: suspend (((Int, Int) -> Unit)?) -> Answer): Answer {
        val duck = order.meant()
        if (!order.stirs || order.kind == Order.Kind.thinker) return job(null)
        val battery = Glance.saved()?.birds?.firstOrNull { it.id == duck?.id }?.battery
        val names = if (order.kind == Order.Kind.combo) Steps.split(order.what) else listOf(order.label())
        fun state(at: Int, of: Int) = DuckActivity.State(names.getOrNull(at) ?: names.last(), battery, step = at, steps = of)
        val first = DuckActivity(DuckActivity.Kind.errand, duck?.id.orEmpty(), duck?.name ?: "Quack", state(0, names.size))
        val steps = MutableStateFlow(0 to names.size)
        Ongoing.show(context, first)
        return coroutineScope {
            // The steps are told from the link's own thread.
            val shows = (this as CoroutineScope).launch { steps.collect { (at, of) -> Ongoing.show(context, first.copy(state = state(at, of))) } }
            try { job { at, of -> steps.value = at to of } } finally { shows.cancel(); Ongoing.end(first) }
        }
    }

    // Notifications

    private fun note(context: Context, title: String, text: String) = NotificationCompat.Builder(context, Channels.answers.name)
        .setSmallIcon(technology.tiny.quack.look.R.drawable.ic_note).setColor(context.getColor(R.color.green))
        .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true)

    private fun said(context: Context, order: Order, text: String, bad: Boolean) {
        val duck = order.meant()
        val note = note(context, if (bad) "Could not finish: ${order.label()}" else duck?.name ?: "Quack", text)
            .setContentIntent(OngoingNote.open(context, if (order.kind == Order.Kind.tell) "quack://open/talk" else "quack://open/duck"))
            .setCategory(if (bad) NotificationCompat.CATEGORY_ERROR else NotificationCompat.CATEGORY_STATUS)
        if (duck != null) note.setLargeIcon(Portrait.square(duck.id))
        post(context, ANSWER, note.build())
    }
    /** A trip that was begun in the app is over. */
    fun over(context: Context, trip: DuckActivity) = post(context, ANSWER, note(context, trip.name, trip.over).setLargeIcon(Portrait.square(trip.duck)).setContentIntent(OngoingNote.open(context, "quack://duck/${trip.duck}/duck")).build())
    /** "Is the floor clear?" Nothing moves until the person taps Go, and only with an unlocked phone. */
    private fun ask(context: Context, order: Order, question: Steps.Question, asker: Asker?) {
        val go = NotificationCompat.Action.Builder(0, "Go", QuackService.pending(context, order, sure = true, asker)).setAuthenticationRequired(true).build()
        post(context, QUESTION, note(context, question.title, question.text)
            .setContentIntent(OrderActivity.pending(context, order)).setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .addAction(go).addAction(0, "No", QuackService.no(context, asker)).setTimeoutAfter(10 * 60_000).build())
    }
    fun forget(context: Context) = NotificationManagerCompat.from(context).cancel(QUESTION)
}
