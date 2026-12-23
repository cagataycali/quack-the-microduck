package technology.tiny.quack.system

import android.Manifest
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Permit
import technology.tiny.quack.kit.DuckActivity
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Order

/**
 * What Quack does without a screen: it shows the cards of [Ongoing] and keeps the app and its link alive for them, and
 * it carries out Stop and End from a notification, a widget or a tile, also when the app was not running.
 */
class QuackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e -> Log.e("Quack", "A command failed", e) })
    /** The card the service itself shows, and what Android allowed it to be. */
    private var held: DuckActivity.Kind? = null
    private var types = 0
    private var working = 0
    private var last = 0

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); Channels.make(this); Ongoing.service = this; Ongoing.taken() }
    override fun onDestroy() { if (Ongoing.service === this) Ongoing.service = null; scope.cancel(); super.onDestroy() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android ends an app that was started this way and does not show itself within seconds.
        last = startId
        front()
        val what = intent?.getStringExtra(WHAT)
        when (intent?.action) {
            STOP -> work { Doing.run(this, Order(Order.Kind.stop, what), Outcomes.number(), sure = true) }
            END -> work { end(DuckActivity.Kind.named(what) ?: return@work) }
            ORDER -> Order.read(intent.getStringExtra(ORDER))?.let { order ->
                val asker = JSON.parse(intent.getStringExtra(ASKER).orEmpty())?.let(Asker::read)
                Doing.forget(this)
                work { Doing.run(this, order, intent.getLongExtra(NUMBER, 0).takeIf { it > 0 } ?: Outcomes.number(), intent.getBooleanExtra(SURE, false), asker) }
            }
            NO -> { Doing.forget(this); JSON.parse(intent.getStringExtra(ASKER).orEmpty())?.let(Asker::read)?.answer(this, false, "The person said no.") }
            HIDE -> DuckActivity.Kind.named(what)?.let { kind -> Ongoing.cards[kind]?.let { Ongoing.cards[kind] = it.copy(hidden = true) } }
        }
        rest()
        // Nothing of this can be taken up again later: the call and the link are gone with the app.
        return START_NOT_STICKY
    }
    private fun work(job: suspend () -> Unit) {
        working += 1
        scope.launch { try { job() } finally { working -= 1; rest() } }
    }
    private fun rest() {
        if (working > 0 || Ongoing.cards.isNotEmpty()) return
        held = null; types = 0
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Not without the number: another command may be on its way, and Android would end the app for it.
        stopSelf(last)
    }

    private suspend fun end(kind: DuckActivity.Kind) {
        val card = Ongoing.cards[kind]
        if (card == null) { NotificationManagerCompat.from(this).cancel(OngoingNote.id(kind)); return }
        val model = AppModel.shared
        when (kind) {
            DuckActivity.Kind.call -> model.voice.stop()
            DuckActivity.Kind.live -> model.session.stop()
            DuckActivity.Kind.game -> {
                val playing = model.flock?.ducks.orEmpty().filter { it.live.games.isNotEmpty() }.map { it.id }
                try { if (playing.isNotEmpty()) model.flock?.send("play", mapOf("on" to false), to = { true }, ids = playing) } catch (e: Exception) { Stopping.failed(this, null, e) }
            }
            DuckActivity.Kind.drive -> { model.drive?.release(); Stopping.now(this, null) }
            DuckActivity.Kind.errand -> Stopping.now(this, card.activity.duck)
        }
    }

    // Showing

    /** Shows every card. The most important one is the one that Android keeps the app alive for. */
    internal fun front() {
        val main = Ongoing.cards.values.firstOrNull()
        val note = if (main != null) OngoingNote.of(this, main, held = true) else OngoingNote.quiet(this)
        val id = if (main != null) OngoingNote.id(main.activity.kind) else OngoingNote.QUIET
        val listens = Ongoing.cards.values.any { it.microphone } && Permit.has(this, Manifest.permission.RECORD_AUDIO)
        val plain = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        val all = if (listens && Build.VERSION.SDK_INT >= 30) plain or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else plain
        types = 0
        // Refused the microphone, the link can still be kept.
        for (type in setOf(all, plain)) {
            try { ServiceCompat.startForeground(this, id, note, type); types = type; break } catch (e: IllegalStateException) { Ongoing.refused(e) } catch (e: SecurityException) { Ongoing.refused(e) }
        }
        held = main?.activity?.kind
        for (card in Ongoing.cards.values) { if (card !== main) draw(card.activity.kind); portrait(card.activity) }
    }
    internal fun draw(kind: DuckActivity.Kind) {
        val card = Ongoing.cards[kind] ?: return
        if (card.hidden) return
        val note = OngoingNote.of(this, card, held = kind == held)
        if (kind == held && types != 0) try { ServiceCompat.startForeground(this, OngoingNote.id(kind), note, types) } catch (e: RuntimeException) { Ongoing.refused(e) }
        else post(this, OngoingNote.id(kind), note)
    }
    /** A card ended. */
    internal fun gone(card: Ongoing.Card, reason: String) {
        val id = OngoingNote.id(card.activity.kind)
        if (Ongoing.cards.isNotEmpty()) front() else rest()
        NotificationManagerCompat.from(this).cancel(id)
        if (reason.isNotEmpty() && !card.hidden) post(this, id, OngoingNote.last(this, card.activity, reason))
    }
    internal fun holds(card: Ongoing.Card): Boolean =
        types != 0 && (!card.microphone || Build.VERSION.SDK_INT < 30 || types and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0)
    private fun portrait(of: DuckActivity) { scope.launch { if (Portrait.load(of.duck)) draw(of.kind) } }

    companion object {
        const val HOLD = "technology.tiny.quack.service.HOLD"
        const val STOP = "technology.tiny.quack.service.STOP"
        const val END = "technology.tiny.quack.service.END"
        const val HIDE = "technology.tiny.quack.service.HIDE"
        const val ORDER = "technology.tiny.quack.service.ORDER"
        const val NO = "technology.tiny.quack.service.NO"
        private const val WHAT = "what"
        private const val SURE = "sure"
        private const val NUMBER = "number"
        private const val ASKER = "asker"

        fun intent(context: Context, action: String, what: String? = null): Intent =
            // The address makes two intents different, so that one does not replace the other's extras.
            Intent(action, android.net.Uri.fromParts("quack-service", action + " " + what.orEmpty(), null), context, QuackService::class.java).putExtra(WHAT, what)
        fun intent(context: Context, order: Order, sure: Boolean = false, number: Long = 0, asker: Asker? = null): Intent =
            intent(context, ORDER, order.json.line + " " + sure + " " + asker?.json?.line.orEmpty()).putExtra(ORDER, order.json.line).putExtra(SURE, sure).putExtra(NUMBER, number).putExtra(ASKER, asker?.json?.line)

        fun pending(context: Context, action: String, what: String? = null): PendingIntent = pending(context, intent(context, action, what))
        fun pending(context: Context, order: Order, sure: Boolean, asker: Asker?): PendingIntent = pending(context, intent(context, order, sure, asker = asker))
        fun no(context: Context, asker: Asker?): PendingIntent = pending(context, intent(context, NO, asker?.json?.line).putExtra(ASKER, asker?.json?.line))
        private fun pending(context: Context, intent: Intent) = PendingIntent.getForegroundService(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        /** Carries it out now, wherever this is called from. Returns the number under which [Outcomes] tells about it. */
        fun order(context: Context, order: Order, sure: Boolean = false, asker: Asker? = null): Long {
            val number = Outcomes.number()
            try { ContextCompat.startForegroundService(context, intent(context, order, sure, number, asker)) } catch (e: IllegalStateException) {
                // From the background Android allows no service that keeps the app alive, but a short urgent job.
                Ongoing.refused(e)
                OrderWork.start(context, order, sure, number, asker)
            }
            return number
        }
    }
}
