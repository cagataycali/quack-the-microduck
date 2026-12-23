package technology.tiny.quack.watch

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.snapshotFlow
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.KeystoreVault
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.kit.WristAnswer
import technology.tiny.quack.kit.WristAsk
import technology.tiny.quack.kit.WristNote
import technology.tiny.quack.kit.WristPairing
import technology.tiny.quack.kit.WristRelay
import technology.tiny.quack.kit.WristState
import technology.tiny.quack.kit.WristWire

/**
 * The phone's side of the watch app. It gives the watch the dashboard's key, does what the watch asks through this app's
 * live link, and tells it how the ducks are. A message from the watch starts this app in the background.
 *
 * It needs Google's services for the way to the watch. On a phone without them it finds that out once and stays off; nothing
 * else in the app asks for them. Use it on the main thread.
 */
class WatchLink private constructor(private val context: Context) {
    private val model = AppModel.shared
    private val relay = WristRelay(WristRelay.Phone({ model.flock }, { model.drive }, { model.settings }, choose = model::show), model.scope)
    private val messages = Wearable.getMessageClient(context)
    /** The watches with Quack on them, and those of them that are here and not somewhere behind Google's servers. */
    private var watches = emptySet<String>()
    private var near = emptySet<String>()

    /** When a watch last said something, and which one. */
    private var heard = Clock.now() - SILENCE
    private var asker: String? = null
    /** Answers that are still being worked on. */
    private var working = 0
    private var pump: Job? = null
    private var pushed: WristState? = null

    /** What the watch was given last. */
    private var given: WristPairing? = null
    private var noted: WristNote? = null
    private var notedAt = Clock.now() - CALM

    init {
        relay.onTrouble = ::push
        model.scope.launch {
            // Google's services can be there and still know nothing of watches.
            try { find(); noted = lastNote() } catch (e: CancellationException) { throw e } catch (_: Exception) { return@launch }
            Wearable.getCapabilityClient(context).addListener({ model.scope.launch { attempt { find() }; if (near.isEmpty()) relay.letGo() } }, WristWire.WATCH)
            // Pairing and forgetting reach the watch at once.
            launch { snapshotFlow { model.dashboard }.collect { share() } }
            while (isActive) { delay(15_000); share() }
        }
    }
    private suspend fun find() {
        val client = Wearable.getCapabilityClient(context)
        val before = near
        watches = client.getCapability(WristWire.WATCH, CapabilityClient.FILTER_ALL).await().nodes.mapTo(mutableSetOf()) { it.id }
        near = client.getCapability(WristWire.WATCH, CapabilityClient.FILTER_REACHABLE).await().nodes.filter { it.isNearby }.mapTo(mutableSetOf()) { it.id }
        // Another watch was put on, or this one came back.
        if ((near - before).isNotEmpty()) { given = null; share() }
    }
    private suspend fun lastNote(): WristNote? {
        val found = Wearable.getDataClient(context).getDataItems(Uri.Builder().scheme("wear").authority("*").path(WristWire.NOTE).build()).await()
        return try { found.firstNotNullOfOrNull { WristWire.open(WristNote, it.data) } } finally { found.release() }
    }

    // What the watch has without asking

    private suspend fun share() {
        if (watches.isEmpty()) return
        val now = relay.pairing.copy(glance = glance())
        // None means "forget it" to the watch. A key that only cannot be read now says nothing.
        if (now.dashboard == null && (Vault.phone as? KeystoreVault)?.holds == true) return
        note(now)
        val before = given
        if (near.isEmpty() || before != null && before.dashboard == now.dashboard && before.catalog == now.catalog && before.grants == now.grants) return
        given = now
        // The key itself goes in a message, from hand to hand. Google keeps no copy of those.
        for (watch in near) attempt { messages.sendMessage(watch, WristWire.NEWS, WristWire.pack(WristAnswer.Pairing(now))).await() }
    }
    /**
     * Every note wakes the watch, so it hears of what matters: another dashboard, and for its face a duck that comes, goes
     * or needs help, and a battery that moved by a good step.
     */
    private suspend fun note(now: WristPairing) {
        val new = WristNote(now)
        val before = noted
        val same = before != null && before.board == new.board && before.grants == new.grants
        if (same && (gist(before.glance) == gist(new.glance) || Clock.now() - notedAt < CALM)) return
        attempt {
            Wearable.getDataClient(context).putDataItem(PutDataRequest.create(WristWire.NOTE).setData(WristWire.pack(new)).setUrgent()).await()
            noted = new; notedAt = Clock.now()
        }
    }
    private fun gist(glance: Glance?) = glance?.birds.orEmpty().map { "${it.id} ${it.name} ${it.online} ${it.warn} ${(it.battery ?: -10) / 10}" }
    /** The live flock, with what only the agents page knows taken from the last glance. */
    private fun glance(): Glance? {
        val saved = Glance.saved()
        val flock = model.flock?.takeIf { it.connection == Flock.Connection.open && it.ducks.isNotEmpty() } ?: return saved
        return Glance(flock.api.dashboard.dashboard, birds = flock.ducks.map { duck ->
            val known = saved?.birds?.firstOrNull { it.id == duck.id }
            Glance.Bird(duck, thinker = known?.thinker ?: false, call = known?.call ?: false)
        })
    }

    // While the watch app is open

    /** Something the watch says without waiting for an answer. */
    fun hear(ask: WristAsk, from: String) {
        heard = Clock.now(); asker = from
        // Written once: screens follow this set, and walking sends ten messages a second.
        if (AWAKE !in model.awake) model.awake += AWAKE
        if (pump == null) pump = model.scope.launch { run() }
        if (ask is WristAsk.Walk) relay.drive(ask.drive)
    }
    suspend fun answer(ask: WristAsk, from: String): WristAnswer {
        hear(ask, from)
        working += 1
        val answer = try { relay.answer(ask) } finally { working -= 1; heard = Clock.now() }
        if (answer is WristAnswer.State) pushed = answer.state
        // The key never takes the way over Google's servers.
        if (answer is WristAnswer.Pairing && !isNear(from)) return WristAnswer.Failed("Your phone is out of reach.")
        return answer
    }
    private suspend fun isNear(watch: String): Boolean = watch in near || try {
        Wearable.getNodeClient(context).connectedNodes.await().any { it.id == watch && it.isNearby }
    } catch (e: CancellationException) { throw e } catch (_: Exception) { false }

    private suspend fun run() {
        while (working > 0 || Clock.now() - heard < SILENCE) { delay(300); push() }
        pump = null; pushed = null
        relay.letGo()
        // The phone may sleep again.
        model.awake -= AWAKE
    }
    /** Only what changed, and only to a watch that looks. */
    private fun push() {
        val watch = asker ?: return
        if (Clock.now() - heard > 6) return
        val now = relay.state
        if (now == pushed) return
        pushed = now
        messages.sendMessage(watch, WristWire.NEWS, WristWire.pack(WristAnswer.State(now))).addOnFailureListener { pushed = null }
    }

    companion object {
        /** Without a word from the watch for this long, in seconds, the phone may sleep again. */
        private const val SILENCE = 20.0
        private const val CALM = 300.0
        private const val AWAKE = "watch"
        private var made: WatchLink? = null
        private var asked = false

        /** Null on a phone without Google's services. */
        fun start(context: Context): WatchLink? {
            if (asked) return made
            asked = true
            val there = runCatching { GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context) }.getOrNull() == ConnectionResult.SUCCESS
            if (there) made = WatchLink(context.applicationContext)
            return made
        }
    }
}

/** What the way to the watch cannot do now is tried again at the next change. */
private suspend fun attempt(job: suspend () -> Unit) { try { job() } catch (e: CancellationException) { throw e } catch (_: Exception) {} }

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { out ->
    addOnCompleteListener(Runnable::run) { task ->
        val why = task.exception
        if (why != null) out.resumeWithException(why) else if (task.isCanceled) out.cancel() else out.resume(task.result)
    }
}
