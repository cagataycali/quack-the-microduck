package technology.tiny.quack.twin

import android.util.Log
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.TreeMap
import kotlinx.coroutines.delay
import technology.tiny.quack.BuildConfig

/** Counts what the 3D views really draw. For debugging: `am start … --ez fps true` shows it over them and in the log. */
object StageMeter {
    var on = false
    private var frames = 0
    private var teller: Any? = null
    private val bodies = TreeMap<String, Int>()

    internal fun frame() { if (BuildConfig.DEBUG) frames++ }
    /** How often Compose worked out a part of the screen again: `StageMeter.count("now")` in it. */
    fun count(name: String) { if (BuildConfig.DEBUG && on) bodies[name] = (bodies[name] ?: 0) + 1 }

    @Composable
    internal fun Label() {
        if (!BuildConfig.DEBUG || !on) return
        val engine = TwinEngine.of(LocalContext.current)
        val me = remember { Any() }
        var text by remember { mutableStateOf("") }
        LaunchedEffect(Unit) {
            // Several views share one count, and the first of them tells it.
            if (teller == null) teller = me else return@LaunchedEffect
            try {
                while (true) {
                    frames = 0; bodies.clear()
                    delay(2000)
                    text = "${frames / 2} fps, ${engine.cost.toInt()} ms"
                    Log.i("QUACK-FPS", "${frames / 2} cost ${"%.1f".format(engine.cost)} ms bodies/s ${bodies.entries.joinToString(" ") { "${it.key} ${it.value / 2}" }}")
                }
            } finally { teller = null }
        }
        BasicText(text, Modifier.padding(start = 12.dp, top = 120.dp), TextStyle(Color(0xFFFF2D55), 11.sp, FontWeight.Bold))
    }
}
