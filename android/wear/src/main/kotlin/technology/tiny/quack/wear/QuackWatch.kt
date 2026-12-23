package technology.tiny.quack.wear

import android.app.Application
import android.os.SystemClock
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.DemoTransport
import technology.tiny.quack.kit.Vault

/** The tile, the watch face and a message from the phone also start the app without a screen, so nothing runs by itself here. */
class QuackWatch : Application() {
    override fun onCreate() {
        super.onCreate()
        Clock.nanos = SystemClock::elapsedRealtimeNanos
        Vault.phone = WatchVault(this)
        DemoTransport.painter = WatchPainter
    }
}
