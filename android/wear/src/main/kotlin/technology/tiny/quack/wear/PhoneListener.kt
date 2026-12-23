package technology.tiny.quack.wear

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import technology.tiny.quack.kit.WristAnswer
import technology.tiny.quack.kit.WristNote
import technology.tiny.quack.kit.WristWire

/** Hears what the phone says by itself. The system starts it when something comes, also while the app is closed. */
class PhoneListener : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        // A note that was taken away says nothing: only one that names no dashboard means "forget the key".
        val notes = events.filter { it.type == DataEvent.TYPE_CHANGED && it.dataItem.uri.path == WristWire.NOTE }.mapNotNull { WristWire.open(WristNote, it.dataItem.data) }
        for (note in notes) onMain { model.noted(note); showOnFace(now = true) }
    }
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WristWire.NEWS) return
        val news = WristWire.open(WristAnswer, event.data) ?: return
        onMain { model.heard(news) }
    }
    private fun onMain(job: PhoneLink.() -> Unit) {
        val app = applicationContext
        mainExecutor.execute { PhoneLink.shared(app).job() }
    }
}
