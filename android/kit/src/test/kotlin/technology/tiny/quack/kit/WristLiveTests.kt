package technology.tiny.quack.kit

import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import technology.tiny.quack.kit.TwoDevices.Companion.until

/** The watch and the phone against a real dashboard with a simulated duck. */
class WristLiveTests {
    /** The relay on the phone's link, and the watch in front of it. */
    private class Pair(val watch: WristModel, val pipe: WristFakePipe, val flock: Flock, val relay: WristRelay)
    private suspend fun CoroutineScope.pair(test: suspend (Pair) -> Unit) {
        val dashboard = localDashboard().copy(id = "local")
        val flock = Flock(API(dashboard), this, open = "duck")
        val drive = Drive(flock)
        val settings = flock.api.settings()
        val relay = WristRelay(WristRelay.Phone({ flock }, { drive }, { settings }, { flock.show(it) }), this)
        val pipe = WristFakePipe(relay)
        val watch = WristModel(this, WristModel.Store({ dashboard }, {}, MemoryDefaults()))
        watch.pipe = pipe
        Remote.shared = flock
        try {
            flock.start()
            until(6.0) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
            test(Pair(watch, pipe, flock, relay))
            // As it was found.
            flock.nextState()
            if (flock.duck("duck")?.canEnable == true) flock.enable(ids = listOf("duck"))
        } finally { watch.close(); flock.stop(); Glance.clear(); Remote.shared = null }
    }

    @Test fun wholeWay() = alone {
        pair { both ->
            val (watch, pipe, flock) = Triple(both.watch, both.pipe, both.flock)
            watch.refresh()
            assertEquals(WristModel.Route.phone, watch.route)
            if (watch.way == WristDuck.Way.resume) watch.enable(keep = false)
            until(6.0) { flock.duck("duck")?.canWalk == true }
            watch.refresh()
            until(6.0) { watch.canWalk && watch.actions.isNotEmpty() }
            // Walk with the finger, then let go.
            watch.hold.pad(Drive.Input(x = 1.0))
            until(6.0) { flock.duck("duck")?.live?.control?.driving == true }
            assertTrue(watch.hold.active)
            watch.hold.pad(null)
            until(6.0) { flock.duck("duck")?.live?.control?.driving == false }
            // The head follows the crown.
            until(6.0) { flock.duck("duck")?.canWalk == true }
            watch.look(yaw = 40.0)
            until(10.0) { abs(WristDuck(flock.duck("duck")!!).yaw - 40) < 3 }
            watch.lookAhead()
            // The agent moves the duck for the watch, with the phone and without it. The dashboard wants a moment between two commands.
            var said = ""
            for (i in 0..10) {
                delay(700)
                watch.tell("look left")
                until(15.0) { !watch.asking }
                said = watch.talk.last().run { "$trouble $text" }
                if ("Finished" in said) break
            }
            assertTrue(said, "Finished" in said && watch.talk.last().trouble == null)
            pipe.reachable = false
            watch.reachabilityChanged()
            // What the phone said last still counts for a moment.
            withTimeout(12_000) { while (watch.route != WristModel.Route.alone) { watch.refresh(); delay(100) } }
            assertTrue(watch.duck?.id == "duck" && watch.obstacle != null)
            watch.tell("look right")
            until(15.0) { !watch.asking }
            assertTrue(watch.talk.last().text, "Finished" in watch.talk.last().text)
            watch.stop()
            assertEquals(false, watch.notice?.bad)
        }
    }

    /** Every message the watch can send, answered by the phone from the real dashboard. */
    @Test fun everyMessage() = alone(240.0) {
        pair { both ->
            val (relay, flock) = both.relay to both.flock
            /** Two commands need a moment between them, and a duck that does something is busy until it is done. */
            suspend fun calm() { delay(700); until(12.0) { flock.duck("duck")?.ready == true } }
            suspend fun once(ask: WristAsk): String = when (val answer = relay.answer(ask)) {
                is WristAnswer.Done -> answer.text
                is WristAnswer.Errand -> if (answer.finished) answer.text else "unfinished: ${answer.text}"
                is WristAnswer.Failed -> "failed: ${answer.why}"
                else -> "other"
            }
            // "Wait for the current action to finish" also comes while a simulated duck settles, which its state does not
            // show. A person presses again, and so does this.
            suspend fun words(ask: WristAsk): String {
                var said = once(ask)
                for (i in 0 until 20) if ("Wait " in said) { delay(500); said = once(ask) } else break
                return said
            }
            suspend fun works(ask: WristAsk) { val said = words(ask); assertFalse("$ask: $said", said.startsWith("failed") || said.startsWith("unfinished")) }

            works(WristAsk.Enable("duck", null)); calm()
            val pairing = (relay.answer(WristAsk.Pairing) as WristAnswer.Pairing).pairing
            assertTrue(pairing.dashboard == flock.api.dashboard && pairing.chosen == "duck")
            val state = (relay.answer(WristAsk.Choose("duck")) as WristAnswer.State).state
            assertTrue(state.link == WristState.Link.open && state.chosen == "duck" && state.peer.isNotEmpty())
            val news = relay.answer(WristAsk.Actions("duck")) as WristAnswer.Actions
            assertTrue(news.reach.head("yaw").endInclusive > 0)
            // One of each kind, as the dashboard lists them.
            for (group in WristAction.Group.entries - WristAction.Group.game) {
                val action = news.all.firstOrNull { it.group == group } ?: continue
                works(WristAsk.Act("duck", action.action, action.params)); calm()
                // The body's action has a way back, such as Stand up after Sit down.
                if (group != WristAction.Group.body) continue
                val back = WristAction.all(flock.duck("duck")!!, null).firstOrNull { it.group == group && it.id != action.id } ?: continue
                works(WristAsk.Act("duck", back.action, back.params)); calm()
            }
            works(WristAsk.Aim("duck", 0.2, 0.0, 16.0 / 9)); calm()
            works(WristAsk.Look("duck", 0.0, 0.0)); calm()
            works(WristAsk.Perform("duck", listOf("look left"), null)); calm()
            works(WristAsk.Tell("look right", "duck"))
            works(WristAsk.Stop)
        }
    }

    /** What shortcuts and the watch do over HTTPS, with the phone only lending its name. */
    @Test fun shortcutsAndTheWatchAlone() = alone {
        pair { both ->
            val remote = WristRemote(both.pipe)
            val api = both.flock.api
            assertTrue(remote.act("head", mapOf("yaw" to 10, "pitch" to 0, "roll" to 0, "neck" to 0), "duck").isNotEmpty())
            delay(1000)
            assertTrue(remote.run(listOf("look left"), "duck", sure = false, within = 15.0).finished)
            both.watch.loadAgents()
            // Without a model nothing can think, and the watch says what to do.
            assertTrue(both.watch.agents?.model == false && both.watch.thinkerObstacle == "Choose a model provider on the dashboard first")
            assertTrue(Glance.load(api).birds.isNotEmpty())
            // A simulated duck has no camera, and only a real one can fall. Both must be said in words.
            try { api.snapshot("duck"); fail("A picture from a simulated duck?") } catch (e: QuackError) { assertTrue(e.words.isNotEmpty()) }
            assertTrue(api.stop(listOf("duck"), release = true).message.isNotEmpty())
        }
    }
}
