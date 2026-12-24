package technology.tiny.quack.wear

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.WristModel
import technology.tiny.quack.look.QuackColors

/**
 * Stops every duck the moment it opens: from the app list, by voice, from a watch face and from a watch's own button. It
 * goes away when the ducks have answered. When they have not, it stays and a tap sends it again.
 */
class StopActivity : ComponentActivity() {
    private var said by mutableStateOf<String?>(null)
    private var bad by mutableStateOf(false)
    private var job: Job? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Made again, for a new text size for example, it does not stop the ducks once more.
        if (saved == null) stop()
        setContent {
            WatchTheme {
                Column(
                    Modifier.fillMaxSize().background(QuackColors.dark.stop).clickable(onClickLabel = "Stop all ducks", onClick = ::stop).padding(horizontal = 24.dp)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
                    Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                ) {
                    if (said == null) WatchBusy(Modifier.size(44.dp)) else Spacer(Modifier.size(44.dp).background(Color.White, RoundedCornerShape(9.dp)))
                    Text(said ?: "Stopping", color = Color.White, textAlign = TextAlign.Center, style = WatchFont.title)
                }
            }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); stop() }

    private fun stop() {
        val link = PhoneLink.shared(this)
        said = null; bad = false
        // In the app's own scope: closing this screen must not call Stop back.
        val sent = link.scope.async { link.model.stop() }
        job?.cancel()
        job = lifecycleScope.launch {
            // Not the model's notice: that one goes away by itself, and no notice would look as if the ducks had stopped.
            val answer = sent.await()
            bad = answer.bad
            said = if (bad && link.model.route == WristModel.Route.unpaired) "Open Quack on your phone" else answer.text.ifEmpty { "Stopped" }
            if (!bad) { delay(1600); finish() }
        }
    }
}
