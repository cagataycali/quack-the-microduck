package technology.tiny.quack.kit

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.fold
import kotlinx.coroutines.withContext

/**
 * One command from outside the app's screens: a shortcut, a widget, a Quick Settings tile, another app or the watch.
 * It uses the app's open link when there is one, and otherwise opens its own for as long as the command runs.
 * Call it from any thread.
 */
object Remote {
    /** The app's own link. The app sets it when it connects, and to null when it forgets the dashboard. */
    @Volatile var shared: Flock? = null
    /** The way to the phone. Only the watch app sets it, because the watch holds no live link of its own. */
    @Volatile var phone: RemotePhone? = null

    /** The key lies encrypted, and opening it takes a moment. */
    private suspend fun paired(): Dashboard =
        withContext(Dispatchers.Default) { Vault.load() } ?: throw QuackError.Refused("Pair Quack with your dashboard first.")
    /** The paired dashboard, for things that need no live link. */
    suspend fun api(): API = shared?.api ?: API(paired())

    /** Runs `body` on a connected flock, on that flock's own thread. */
    suspend fun <T> with(body: suspend (Flock) -> T): T {
        shared?.takeIf { it.connection == Flock.Connection.open }?.let { return withContext(it.home) { body(it) } }
        if (phone != null) throw QuackError.Refused("Do this with Quack on your phone.")
        val api = API(paired())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
        val flock = Flock(api, scope)
        try {
            return withContext(flock.home) {
                try {
                    flock.start()
                    val limit = Clock.now() + 8
                    while (flock.connection != Flock.Connection.open || flock.about.isEmpty()) {
                        if (flock.connection == Flock.Connection.signedOut) throw QuackError.SignedOut
                        if (Clock.now() > limit) throw QuackError.Unreachable
                        delay(50)
                    }
                    body(flock)
                } finally { flock.stop() }
            }
        } finally { scope.cancel() }
    }

    /** The duck meant by a name or id; without one, the duck last shown in the app, else the first that is online. */
    fun pick(wanted: String?, flock: Flock): Duck {
        if (!wanted.isNullOrEmpty()) {
            return flock.ducks.firstOrNull { it.id == wanted || it.name.equals(wanted, ignoreCase = true) } ?: throw QuackError.Refused("There is no duck called $wanted.")
        }
        Vault.defaults["lastDuck"]?.let(flock::duck)?.let { return it }
        return flock.ducks.firstOrNull { it.live.online } ?: flock.ducks.firstOrNull() ?: throw QuackError.Refused("This dashboard has no ducks yet.")
    }
    internal fun mustBeOnline(duck: Duck) { if (!duck.live.online) throw QuackError.Refused(duck.live.error.ifEmpty { "${duck.name} is offline." }) }

    /**
     * Makes sure this connection may move the duck. It never switches a real duck's motion on: that is for everybody and for
     * good, so a person does it on the screen that asks them to look at the floor first. An older dashboard gives motion to
     * one screen at a time. There the owner asked, so it takes over from the owner's other screens, and the dashboard hands
     * kept controls back to them afterwards.
     */
    suspend fun takeControls(of: String, on: Flock): Unit = withContext(on.home) {
        repeat(3) {
            val duck = on.duck(of) ?: throw QuackError.Refused("That duck is gone.")
            val c = duck.live.control
            mustBeOnline(duck)
            if (!c.blocked.isNullOrEmpty()) throw QuackError.Refused("${duck.name}: ${c.blocked}")
            if (duck.ready) return@withContext
            if (c.armed && (c.effect != null || c.combo != null)) settle(of, on, 6.0)
            else if (duck.isReal && c.shared && !c.armed) throw QuackError.Refused("Motion is off for ${duck.name}. Switch motion on in Quack first.")
            else if (duck.canEnable) on.enable(ids = listOf(of))
            else { on.api.stop(listOf(of)); on.nextState() }
        }
        if (on.duck(of)?.ready != true) throw QuackError.Refused(on.duck(of)?.live?.control?.blocked ?: "The duck is busy. Try again in a moment.")
    }

    /**
     * Plays steps in the dashboard's own words, such as "walk forward 1", "look left", "curious" or "chirp",
     * and returns what happened once they are done.
     */
    suspend fun perform(steps: List<String>, duck: String? = null, wait: Double = 20.0): String = with { flock ->
        val one = pick(duck, flock)
        takeControls(one.id, flock)
        flock.send("combo", mapOf("steps" to steps), ids = listOf(one.id))
        // The link must stay open until the end: the duck stops when whoever moves it leaves.
        flock.nextState()
        settle(one.id, flock, wait)
        steps.joinToString(", ").titled
    }
    /** Sends one action, such as `act("play", mapOf("name" to "ball", "on" to true, "alone" to true))`. */
    suspend fun act(action: String, params: Map<String, Any?> = emptyMap(), duck: String? = null): String {
        phone?.let { return it.act(action, params, duck) }
        return with { flock ->
            val one = pick(duck, flock)
            takeControls(one.id, flock)
            flock.send(action, params, ids = listOf(one.id))
        }
    }
    /** Stops every duck, or one. It works without a live link, and uses the app's link as well when there is one. */
    suspend fun stop(duck: String? = null): String {
        val ids = listOfNotNull(duck)
        return shared?.brake(ids) ?: API(paired()).stop(ids).message
    }
    /** Says something to the agent, which may use every tool it has, and returns its answer. */
    suspend fun ask(message: String, picture: Boolean = false): String = with { said(it.api, message, it.peer, picture) }
    internal suspend fun said(api: API, message: String, peer: String, picture: Boolean): String =
        Part.said(api.ask(message, peer, picture).fold(emptyList()) { all, part -> Part.add(part, all) })

    internal suspend fun settle(id: String, on: Flock, within: Double) {
        val limit = Clock.now() + within
        while (Clock.now() <= limit) {
            // First of all: without a link nothing is known of the duck, and that looks as if it were done.
            if (on.connection != Flock.Connection.open) throw QuackError.Refused("The link to the duck broke. It stops by itself.")
            val c = on.duck(id)?.live?.control ?: return
            if (c.combo == null && c.effect == null) return
            delay(100)
        }
    }
}

/** What the watch asks the phone to do, with the same words and the same errors. */
interface RemotePhone {
    suspend fun run(steps: List<String>, duck: String?, sure: Boolean, within: Double): Errand
    suspend fun act(action: String, params: Map<String, Any?>, duck: String?): String
    suspend fun ask(message: String, duck: String?, picture: Boolean): String
    suspend fun see(question: String, duck: String?): Sight
}
