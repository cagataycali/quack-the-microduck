package technology.tiny.quack.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import technology.tiny.quack.kit.WristModel

class MainActivity : ComponentActivity() {
    private lateinit var model: WristModel
    private var network: WatchNetwork? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val stage = WatchStage.read(intent, MainScope())
        // A debug build beside a real phone still takes `screen` and `push`.
        model = stage?.model ?: PhoneLink.shared(this).model
        if (stage == null) network = WatchNetwork(this) { model.scope.launch { model.refresh() } }
        val wanted = WatchScreen.entries.firstOrNull { it.name == WatchStage.screen }
        setContent {
            WatchRoot(model, wanted)
            if (WatchStage.screen == "enable") WatchTheme { CompositionLocalProvider(LocalWatch provides model) { WatchEnable(true) {} } }
            // Asks for Wi-Fi or mobile data only while the phone cannot help.
            LaunchedEffect(model.near, model.route) { network?.want(!model.near && model.route != WristModel.Route.unpaired) }
            LaunchedEffect(Unit) {
                // Pictures are taken once the screen shows something true.
                withTimeoutOrNull(8000) { while (model.route != if (model.near) WristModel.Route.phone else WristModel.Route.alone) delay(50) }
                reportFullyDrawn()
            }
        }
    }
    override fun onResume() { super.onResume(); model.open() }
    override fun onPause() {
        super.onPause()
        // The wrist went down: nobody looks, so nothing walks.
        model.hold.letGo()
    }
    override fun onStop() {
        super.onStop()
        model.close(); network?.want(false)
        if (this::model.isInitialized) PhoneLink.shared(this).takeIf { it.model === model }?.showOnFace(now = true)
    }
}
