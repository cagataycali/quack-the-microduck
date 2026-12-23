package technology.tiny.quack.home

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.AgentsInfo
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.Still
import technology.tiny.quack.system.Board
import technology.tiny.quack.twin.TwinSnapshot

/**
 * Keeps the small state that widgets show up to date while the app runs: when something changed, at most every 30 seconds,
 * and when the person leaves.
 */
class GlanceKeeper private constructor() {
    /** What the agents said last, from whoever asked. */
    var agents: AgentsInfo? = null
    private var saved: List<Glance.Bird>? = null
    private var shown: List<Glance.Bird>? = null
    private var reloaded = Double.NEGATIVE_INFINITY
    private var started = false

    /** Runs on while other tabs are open and until the app ends. */
    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext as Application
        app.registerActivityLifecycleCallbacks(Leaving { keep(app, leaving = true) })
        AppModel.shared.scope.launch {
            delay(4000)
            while (isActive) {
                val model = AppModel.shared
                val flock = model.flock
                keep(app)
                if (flock == null) {
                    Still.forget()
                    if (saved != null) Board.changed(app)
                    saved = null; shown = null
                }
                // Drawing uses the graphics chip, which is for what the person sees now.
                else if (flock.connection == Flock.Connection.open && model.visible && TwinSnapshot.keep(app, flock.ducks)) Board.changed(app)
                delay(30_000)
            }
        }
    }

    private fun keep(app: Context, leaving: Boolean = false) {
        val model = AppModel.shared
        val flock = model.flock ?: return
        val dashboard = model.dashboard ?: return
        if (flock.connection != Flock.Connection.open || flock.about.isEmpty()) return
        val birds = flock.ducks.map { duck ->
            Glance.Bird(
                duck, thinker = agents?.thinkers?.get(duck.id)?.on ?: false,
                call = model.voice.isOn && flock.focus?.id == duck.id || agents?.voice?.devices?.firstOrNull { it.slug == duck.id }?.active == true,
            )
        }
        if (birds != saved) { Glance(dashboard.dashboard, birds = birds).save(); saved = birds }
        // Drawing widgets costs battery, so only what a person would notice counts, and rarely.
        if (birds.map { it.rough } == shown?.map { it.rough } || !leaving && Clock.now() - reloaded <= 300) return
        shown = birds; reloaded = Clock.now()
        Board.changed(app)
    }

    /** The same duck without the small changes: a percent of battery or a step of a combination. */
    private val Glance.Bird.rough: Glance.Bird get() = copy(battery = battery?.let { it / 10 * 10 }, doing = if (doing.isEmpty()) "" else "busy")

    private class Leaving(val leave: () -> Unit) : Application.ActivityLifecycleCallbacks {
        // Before the link rests: afterwards nothing is known about the ducks.
        override fun onActivityPaused(activity: Activity) = leave()
        override fun onActivityCreated(activity: Activity, state: Bundle?) {}
        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }
    companion object { val shared by lazy { GlanceKeeper() } }
}
