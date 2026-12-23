package technology.tiny.quack.wear

import android.content.Intent
import android.os.Bundle
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import technology.tiny.quack.kit.API
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.Defaults
import technology.tiny.quack.kit.DemoTransport
import technology.tiny.quack.kit.Drive
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Settings
import technology.tiny.quack.kit.WristAnswer
import technology.tiny.quack.kit.WristAsk
import technology.tiny.quack.kit.WristModel
import technology.tiny.quack.kit.WristPipe
import technology.tiny.quack.kit.WristRelay

/**
 * What a debug build was started with, for pictures and checks in an emulator, which has no phone beside it. See
 * `scripts/shot.sh`.
 *   --ez demo true                      the demo flock, with this app also playing the phone's part, so walking and actions work
 *   --es dashboard <address> --es token the same with a local dashboard
 *   --es demoScene armed                puts the demo's ducks into states that are hard to reach by hand, see `DemoScene`
 *   --es near NO                        without a phone in reach
 *   --es screen <name>                  a `WatchScreen`, or enable
 *   --es ask <words>                    asks the agent
 *   --es push 0.2,0.9                   holds the pad there: left and forward, each −1…1
 * The real key and the real phone stay untouched. A release never looks at any of this, because any app can start it.
 */
class WatchStage private constructor(dashboard: Dashboard, scope: CoroutineScope) : WristPipe {
    private val kept = mutableMapOf<String, String>()
    val model = WristModel(
        scope,
        WristModel.Store(load = { dashboard }, save = {}, defaults = object : Defaults {
            override fun get(key: String): String? = kept[key]
            override fun set(key: String, value: String?) { if (value == null) kept.remove(key) else kept[key] = value }
        }),
    )
    override val reachable = args.getString("near")?.uppercase() != "NO"
    private val flock = Flock(API(dashboard), scope)
    private val drive = Drive(flock)
    private var settings: Settings? = null
    private val relay = WristRelay(WristRelay.Phone(flock = { flock }, drive = { drive }, settings = { settings }, choose = { flock.show(it) }), scope)

    init {
        last = this
        model.pipe = this
        if (reachable) {
            flock.start()
            scope.launch { settings = runCatching { flock.api.settings() }.getOrNull() }
        }
        args.getString("ask")?.let { words -> scope.launch { while (model.route != WristModel.Route.phone && model.route != WristModel.Route.alone) delay(100); model.tell(words) } }
    }
    override suspend fun ask(ask: WristAsk, within: Double): WristAnswer = relay.answer(ask)
    override fun tell(ask: WristAsk, failed: () -> Unit) { if (ask is WristAsk.Walk) relay.drive(ask.drive) }

    companion object {
        private var args: Bundle = Bundle.EMPTY
        /** The one that is shown, for tests. */
        var last: WatchStage? = null; private set
        val screen: String? get() = args.getString("screen")
        /** Where the pad is held, as parts of its radius from the middle. */
        val push: Offset?
            get() = args.getString("push")?.split(",")?.mapNotNull(String::toFloatOrNull)?.takeIf { it.size == 2 }?.let { Offset(-it[0], -it[1]) }

        fun read(intent: Intent, scope: CoroutineScope): WatchStage? {
            if (!BuildConfig.DEBUG) return null
            args = intent.extras ?: Bundle.EMPTY
            args.getString("demoScene")?.let { DemoTransport.scenes = it.split(",") }
            if (args.getBoolean("demo") || args.getString("demo")?.uppercase() == "YES") return WatchStage(Dashboard.demo, scope)
            return args.getString("dashboard")?.toHttpUrlOrNull()?.let { WatchStage(Dashboard(it, args.getString("token").orEmpty()), scope) }
        }
    }
}
