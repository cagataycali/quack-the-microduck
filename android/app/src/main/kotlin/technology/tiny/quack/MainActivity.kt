package technology.tiny.quack

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.Permit
import technology.tiny.quack.app.RootView
import technology.tiny.quack.camera.CameraFloats
import technology.tiny.quack.kit.DemoTransport
import technology.tiny.quack.talk.start
import technology.tiny.quack.twin.StageMeter
import technology.tiny.quack.watch.WatchLink

/** The one window. It is not made again when the phone turns or goes dark: a call, a drive and the 3D duck go on. */
class MainActivity : ComponentActivity() {
    private val model: AppModel get() = AppModel.shared

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Args.take(intent)
        StageMeter.on = Args.bool("fps")
        Args.string("demoScene")?.let { DemoTransport.scenes = it.split(',') }
        current?.clear(); current = this
        Permit.enter(this)
        enableEdgeToEdge()
        // The splash screen was the window's background. Everything from here on draws its own.
        window.setBackgroundDrawableResource(R.color.stage)
        model.feel = { window.decorView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
        if (savedInstanceState != null) model.restore(savedInstanceState) else intent.data?.let { model.open(it.toString()) }
        setContent { CompositionLocalProvider(LocalUriHandler provides pages) { CameraFloats { RootView() } } }
        WatchLink.start(this)
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let { model.open(it.toString()) }
    }
    override fun onStart() { super.onStart(); model.active(AppModel.Phase.active) }
    override fun onPause() { model.active(AppModel.Phase.inactive); super.onPause() }
    override fun onStop() { if (current === this) model.active(AppModel.Phase.background); super.onStop() }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); model.keep(outState) }
    override fun onDestroy() { if (current === this) { current = null; model.feel = null }; Permit.leave(this); super.onDestroy() }

    /** Web pages. Compose's own way ends the app on a phone without a browser. */
    private val pages = object : UriHandler { override fun openUri(uri: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }

    /** What its screens asked for, such as the map, they give back now and not after the next window has asked for it too. */
    private fun clear() = setContentView(View(this))

    private companion object {
        /** A shortcut or an update can put a new window in the place of the old one, and the old one stops only after the new one has started. */
        var current: MainActivity? = null
    }
}
