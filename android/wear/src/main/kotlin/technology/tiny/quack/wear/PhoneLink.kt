package technology.tiny.quack.wear

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.Wearable
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.Remote
import technology.tiny.quack.kit.WristAnswer
import technology.tiny.quack.kit.WristAsk
import technology.tiny.quack.kit.WristModel
import technology.tiny.quack.kit.WristNote
import technology.tiny.quack.kit.WristPipe
import technology.tiny.quack.kit.WristRemote
import technology.tiny.quack.kit.WristWire
import technology.tiny.quack.kit.words
import technology.tiny.quack.wear.face.DuckTile
import technology.tiny.quack.wear.face.faces

/**
 * The way to the phone, over Google's Data Layer. A message wakes Quack there even when it is closed; the phone holds the
 * live link. One for the whole app, made when a screen, the tile or a message first needs it. Use it on the main thread.
 */
class PhoneLink private constructor(private val context: Context) : WristPipe, CapabilityClient.OnCapabilityChangedListener {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val model = WristModel(scope)
    private val messages = Wearable.getMessageClient(context)
    /** The phone that has Quack and is near, not one that Google's servers would have to be asked for. */
    private var phone: String? = null
    /** Whether a phone is there has been found out once. */
    private val looked = CompletableDeferred<Unit>()
    private var drawn = SystemClock.elapsedRealtime() - 60_000
    private var stale = false

    init {
        model.pipe = this
        model.onGlance = { stale = true; showOnFace() }
        Remote.phone = WristRemote(this)
        val capabilities = Wearable.getCapabilityClient(context)
        capabilities.addListener(this, WristWire.PHONE)
        scope.launch {
            // A watch without Google's services works alone.
            runCatching { onCapabilityChanged(capabilities.getCapability(WristWire.PHONE, CapabilityClient.FILTER_REACHABLE).await()) }
            looked.complete(Unit)
            runCatching { readNote() }
        }
    }
    override fun onCapabilityChanged(info: CapabilityInfo) {
        phone = info.nodes.firstOrNull { it.isNearby }?.id
        model.reachabilityChanged()
    }
    /** What the phone left while this app was not running. */
    private suspend fun readNote() {
        val found = Wearable.getDataClient(context).getDataItems(Uri.Builder().scheme("wear").authority("*").path(WristWire.NOTE).build()).await()
        try { found.mapNotNull { WristWire.open(WristNote, it.data) } } finally { found.release() }.maxByOrNull { it.date }?.let(model::noted)
    }

    /** The watch face may only be drawn again now and then, so quick changes wait until the app closes. */
    fun showOnFace(now: Boolean = false) {
        if (!stale || !now && SystemClock.elapsedRealtime() - drawn < 30_000) return
        stale = false; drawn = SystemClock.elapsedRealtime()
        for (face in faces) ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, face)).requestUpdateAll()
        TileService.getUpdater(context).requestUpdate(DuckTile::class.java)
    }
    /**
     * Stop from outside the app's screens. The app may have been started just for this and not know the phone yet. That way
     * then follows as soon as it does, and the other one never waits for it.
     */
    suspend fun stop() = coroutineScope {
        val late = !looked.isCompleted
        launch { model.stop() }
        if (late) launch { looked.await(); if (reachable) runCatching { words(WristAsk.Stop, within = 6.0) } }
        Unit
    }

    override val reachable: Boolean get() = phone != null

    override suspend fun ask(ask: WristAsk, within: Double): WristAnswer {
        withTimeoutOrNull(2000) { looked.await() }
        val phone = phone ?: throw QuackError.Refused("Your phone is out of reach.")
        // When the phone drops out, the system can take long to report it. Nobody waits that long.
        val data = withTimeoutOrNull((within * 1000).toLong()) {
            try { messages.sendRequest(phone, WristWire.ASK, WristWire.pack(ask)).await() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        } ?: throw QuackError.Refused("Your phone did not answer.")
        return WristWire.open(WristAnswer, data) ?: throw QuackError.Unreachable
    }
    override fun tell(ask: WristAsk, failed: () -> Unit) {
        val phone = phone ?: return failed()
        // On the main thread, like everything here.
        messages.sendMessage(phone, WristWire.WALK, WristWire.pack(ask)).addOnFailureListener { failed() }
    }

    companion object {
        private var made: PhoneLink? = null
        fun shared(context: Context): PhoneLink = made ?: PhoneLink(context.applicationContext).also { made = it }
    }
}

suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { out ->
    addOnCompleteListener(Runnable::run) { task ->
        val why = task.exception
        if (why != null) out.resumeWithException(why) else if (task.isCanceled) out.cancel() else out.resume(task.result)
    }
}
