package technology.tiny.quack.twin

import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import technology.tiny.quack.kit.About
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.GameName
import technology.tiny.quack.kit.Live
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.look.QuackLook
import technology.tiny.quack.look.Theme

/**
 * Shows the 3D views without a dashboard.
 *
 *     adb shell am start -n technology.tiny.quack/.twin.TwinDebugActivity --es show one|walk|ball|dot|away|arena|list|still
 *         [--es shell sky] [--ez fps true] [--ez shake true] [--ei drag 80]
 */
class TwinDebugActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        StageMeter.on = intent.getBooleanExtra("fps", false)
        val show = intent.getStringExtra("show") ?: "one"
        val shell = Shell.entries.firstOrNull { it.name == intent.getStringExtra("shell") } ?: Shell.cream
        TwinEngine.of(this).drag = intent.getIntExtra("drag", 0).toLong()
        val shake = intent.getBooleanExtra("shake", false)
        setContent {
            QuackLook {
                if (shake) LaunchedEffect(Unit) { while (true) { delay(3000); Log.i("QUACK-FPS", "shaken"); TwinEngine.of(this@TwinDebugActivity).shake() } }
                Box(Modifier.fillMaxSize().background(Theme.base)) {
                    when (show) {
                        "arena" -> ArenaView(Shell.entries.mapIndexed { i, s -> duck(s, "duck$i", if (i == 1) "walk" else "one") }, setOf("duck0", "duck1"), Modifier.fillMaxSize(), 100.dp) { Log.i("QUACK-FPS", "open $it") }
                        "list" -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 48.dp), Arrangement.spacedBy(14.dp)) {
                            repeat(4) { row ->
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Theme.paper).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                    TwinView(duck(Shell.entries[row], "small$row", "walk"), Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)), interactive = false)
                                    Text("Duck ${row + 1}", color = Theme.ink)
                                }
                            }
                            TwinView(duck(Shell.sky, "large", "walk"), Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(20.dp)))
                            repeat(6) { Box(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(20.dp)).background(Theme.paper)) }
                        }
                        "still" -> Column(Modifier.padding(16.dp, 48.dp).verticalScroll(rememberScrollState())) {
                            for (one in Shell.entries) Row { Still(one, false); Still(one, true) }
                        }
                        else -> TwinView(duck(shell, "duck", show), Modifier.fillMaxWidth().height(440.dp), headroom = 96.dp)
                    }
                }
            }
        }
    }

    @Composable
    private fun Still(shell: Shell, away: Boolean) {
        val context = LocalContext.current
        val picture by produceState<Bitmap?>(null) { value = TwinSnapshot.image(context, shell, 450, 510, away = away) }
        Box(Modifier.size(150.dp, 170.dp)) { picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) } }
    }

    /** A pretend duck with fifteen updates a second, like those of the dashboard. */
    @Composable
    private fun duck(shell: Shell, id: String, does: String): Duck {
        val about = remember(shell, id) { About(id, id.replaceFirstChar(Char::uppercase), shell) }
        var live by remember { mutableStateOf(Live(online = does != "away", simPose = listOf(0.0, 0.0, 0.0), policy = "stand")) }
        if (does == "ball") live = live.copy(games = listOf(GameName.ball), simRoom = listOf(0.35, 0.12, 0.0, 0.0))
        if (does == "dot") live = live.copy(games = listOf(GameName.laser), simRoom = listOf(0.0, 0.0, 0.3, -0.1))
        if (does == "walk") {
            val rest by produceState<FloatArray?>(null) { value = DuckMeshes.load(this@TwinDebugActivity)?.rest }
            LaunchedEffect(rest != null) {
                val stand = rest ?: return@LaunchedEffect
                var t = 0.0
                while (true) {
                    val s = sin(t * 7)
                    val joints = stand.mapIndexed { i, v -> v + when (i) { 2, 12 -> 0.35 * s; 3 -> 0.3 * s; 13 -> -0.3 * s; 7 -> 0.4 * sin(t); else -> 0.0 } }
                    live = live.copy(joints = joints, simPose = listOf(0.12 * t * cos(0.0), 0.0, 0.3 * sin(t * 0.4)), policy = "walk")
                    t += 1 / 15.0
                    delay(66)
                }
            }
        }
        return Duck(about, live)
    }
}
