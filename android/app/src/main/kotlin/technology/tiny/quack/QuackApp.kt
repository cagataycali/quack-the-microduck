package technology.tiny.quack

import android.app.Application
import android.os.SystemClock
import technology.tiny.quack.app.AndroidNetwork
import technology.tiny.quack.app.KeystoreVault
import technology.tiny.quack.camera.PhoneDecoder
import technology.tiny.quack.demo.CanvasPainter
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.DemoTransport
import technology.tiny.quack.kit.PhoneNetwork
import technology.tiny.quack.kit.Still
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.kit.VideoDecoder
import technology.tiny.quack.system.SystemLink
import technology.tiny.quack.talk.prepareTalk
import technology.tiny.quack.twin.TwinSnapshot

/**
 * Tells the core what only Android knows. Widgets, tiles and notifications also start the app without a screen, so
 * nothing connects here.
 */
class QuackApp : Application() {
    override fun onCreate() {
        super.onCreate()
        shared = this
        Clock.nanos = SystemClock::elapsedRealtimeNanos
        Vault.phone = KeystoreVault(this)
        PhoneNetwork.phone = AndroidNetwork(this)
        VideoDecoder.phone = PhoneDecoder
        Still.folder = TwinSnapshot.folder(this)
        DemoTransport.painter = CanvasPainter
        prepareTalk(this)
        SystemLink.start(this)
    }
    companion object { lateinit var shared: QuackApp; private set }
}
