package technology.tiny.quack.watch

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.WristAnswer
import technology.tiny.quack.kit.WristAsk
import technology.tiny.quack.kit.WristWire

/**
 * Hears the watch. Google's services start it when a message comes, also while the app is closed, and only for an app
 * with the same name and signature. They call it on a thread of their own; the main thread keeps the order, which walking
 * needs.
 */
class WatchService : WearableListenerService() {
    override fun onRequest(from: String, path: String, data: ByteArray): Task<ByteArray>? {
        if (path != WristWire.ASK) return null
        val reply = TaskCompletionSource<ByteArray>()
        val ask = WristWire.open(WristAsk, data)
        if (ask == null) { reply.setResult(WristWire.pack(WristAnswer.Failed("Update Quack on your phone."))); return reply.task }
        mainExecutor.execute {
            val link = WatchLink.start(this)
            AppModel.shared.scope.launch { reply.trySetResult(WristWire.pack(link?.answer(ask, from) ?: WristAnswer.Failed("Open Quack on your phone."))) }
        }
        return reply.task
    }
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WristWire.WALK) return
        val ask = WristWire.open(WristAsk, event.data) ?: return
        val from = event.sourceNodeId
        mainExecutor.execute { WatchLink.start(this)?.hear(ask, from) }
    }
}
