package technology.tiny.quack.kit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList

/**
 * The phone's side: does what the watch asks through the app's own live link, so both show and move the same duck.
 * It knows nothing about the Data Layer; the app passes messages in and answers out. Use it on the dispatcher of [scope],
 * which is also the flock's.
 */
class WristRelay(private val phone: Phone, private val scope: CoroutineScope) {
    /** What the app lends to the watch. */
    class Phone(
        val flock: () -> Flock?,
        val drive: () -> Drive?,
        val settings: () -> Settings?,
        /** Shows one duck in the app too. */
        val choose: (String) -> Unit,
    )
    /** Called when the watch should hear at once that a walk ended by itself. */
    var onTrouble: (() -> Unit)? = null
    private val gate = WristGate()
    private var patience: Job? = null
    private var trouble: String? = null
    /** The press being followed, and whether it ended before the finger lifted. */
    private var hold: Int? = null
    private var over = false
    /** The head's last wanted place. Its measured place sags a little, and following that would let it sink. */
    private var gaze: Gaze? = null
    private class Gaze(val duck: String, val look: DriveLook, val at: Double)

    // State

    val state: WristState
        get() {
            val flock = phone.flock() ?: return WristState()
            val link = when (flock.connection) {
                Flock.Connection.open -> if (flock.about.isEmpty()) WristState.Link.connecting else WristState.Link.open
                Flock.Connection.signedOut -> WristState.Link.signedOut
                else -> WristState.Link.connecting
            }
            val last = Vault.defaults["lastDuck"]
            return WristState(
                link, flock.peer, chosen = flock.focus?.id ?: flock.about.firstOrNull { it.id == last }?.id ?: flock.about.firstOrNull()?.id,
                ducks = if (link == WristState.Link.open) flock.ducks.map { WristDuck(it) } else emptyList(),
                walking = hold != null && !over && phone.drive()?.active == true, trouble = trouble, board = flock.api.dashboard.id,
            )
        }

    /** The key, and what the watch needs without asking. */
    val pairing: WristPairing
        get() {
            val catalog = Catalog.saved()
            val api = phone.flock()?.api
            return WristPairing(
                api?.dashboard, state.chosen, Glance.saved(), catalog = if (catalog.ducks.isEmpty()) null else catalog.light,
                grants = api?.let { it.consent.grants(at = it.dashboard) },
            )
        }

    // Walking

    /** Walks while these keep coming. Lets go by itself when they stop. */
    fun drive(m: WristDrive, now: Double = Clock.now()) {
        if (!gate.admits(m, now)) return
        if (m.input.isZero) return letGo()
        val flock = phone.flock()
        val drive = phone.drive()
        if (flock == null || drive == null) { trouble = "Open Quack on your phone."; onTrouble?.invoke(); return }
        if (m.hold != hold) {
            letGo()
            if (flock.targets.map { it.id } != listOf(m.duck)) phone.choose(m.duck)
            hold = m.hold; over = false; trouble = null
            // Stop, another duck or a broken link also ends a walk whose messages are late at that moment.
            flock.onHalt[SOURCE] = { fail("Lift your finger and try again.") }
        }
        if (over) return
        // `Drive` ended it since the last message.
        if (patience != null && !drive.active) return fail(drive.trouble ?: "Lift your finger and try again.")
        drive.set(m.input, from = SOURCE)
        patience?.cancel()
        scope.begin({ patience = it }) {
            delay((WristDrive.PATIENCE * 1000).toLong())
            patience = null
            // The same press may go on: the messages were only held up.
            phone.drive()?.set(Drive.Input.zero, from = SOURCE)
        }
    }
    /** The watch let go, left or went out of reach. */
    fun letGo() {
        patience?.cancel(); patience = null
        if (hold == null) return
        hold = null
        phone.drive()?.set(Drive.Input.zero, from = SOURCE)
    }
    private fun fail(why: String) {
        if (hold == null || over) return
        over = true; trouble = why
        patience?.cancel(); patience = null
        phone.drive()?.set(Drive.Input.zero, from = SOURCE)
        onTrouble?.invoke()
    }

    // Questions

    suspend fun answer(ask: WristAsk): WristAnswer = try { reply(ask) } catch (e: CancellationException) { throw e }
        catch (e: QuackError.AskFirst) { WristAnswer.Failed(e.sharing.refusal(open = "Quack on your phone")) }
        catch (e: Exception) { WristAnswer.Failed(e.words) }

    private suspend fun reply(ask: WristAsk): WristAnswer = when (ask) {
        WristAsk.State -> WristAnswer.State(state)
        WristAsk.Pairing -> WristAnswer.Pairing(pairing)
        is WristAsk.AskFirst -> { phone.flock()?.api?.consent?.want(ask.kind); WristAnswer.Pairing(pairing) }
        is WristAsk.Walk -> { drive(ask.drive); WristAnswer.State(state) }
        WristAsk.Stop -> { letGo(); WristAnswer.Done(phone.flock()?.halt() ?: Remote.stop()) }
        is WristAsk.Choose -> { letGo(); phone.choose(ask.duck); WristAnswer.State(state) }
        is WristAsk.Actions -> {
            val duck = find(ask.duck, connected())
            val settings = phone.settings()
            WristAnswer.Actions(WristAction.all(duck, settings), ask.duck, settings?.reach ?: Reach.usual)
        }
        is WristAsk.Enable -> {
            val flock = connected()
            val duck = find(ask.duck, flock)
            if (ask.keep != null && duck.canEnable) WristAnswer.Done(flock.enable(ask.keep, listOf(ask.duck)))
            else { Remote.takeControls(of = ask.duck, on = flock); WristAnswer.Done("Controls enabled") }
        }
        is WristAsk.Look -> WristAnswer.Done(look(ask))
        is WristAsk.Aim -> { gaze = null; WristAnswer.Done(send(ask.duck, "aim", mapOf("x" to ask.x, "y" to ask.y, "aspect" to ask.aspect))) }
        is WristAsk.Act -> WristAnswer.Done(send(ask.duck, ask.action, ask.params))
        is WristAsk.Perform -> {
            connected()
            try { Remote.run(ask.steps, ask.duck, sure = ask.sure == true).let { WristAnswer.Errand(it.duck, it.text, it.finished) } }
            catch (e: Steps.Question) { WristAnswer.Question(e.title, e.text) }
        }
        is WristAsk.Tell -> { connected(); WristAnswer.Done(Remote.ask(ask.text, ask.duck, moving = true)) }
        is WristAsk.Demo -> demo(ask)
    }
    private suspend fun demo(ask: WristAsk.Demo): WristAnswer {
        val api = connected().api
        if (!api.dashboard.isDemo) throw QuackError.Refused("This is not the demo flock.")
        val request = api.request(ask.path, ask.query, ask.method, ask.body, timeout = 90.0)
        if (!ask.path.endsWith("/stream")) return api.transport.data(request).let { WristAnswer.Demo(it.status, it.data) }
        return WristAnswer.Demo(200, api.transport.lines(request).toList().joinToString("\n").encodeToByteArray())
    }
    /** The app's link. In the background it may need a moment to open again. */
    private suspend fun connected(within: Double = 6.0): Flock {
        val flock = phone.flock() ?: throw QuackError.Refused("Open Quack on your phone and pair it first.")
        flock.start()
        val limit = Clock.now() + within
        while (flock.connection != Flock.Connection.open || flock.about.isEmpty()) {
            if (flock.connection == Flock.Connection.signedOut) throw QuackError.SignedOut
            if (Clock.now() > limit) throw QuackError.Unreachable
            delay(50)
        }
        return flock
    }
    private fun find(id: String, flock: Flock): Duck = flock.duck(id) ?: throw QuackError.Refused("That duck is gone.")
    private suspend fun send(id: String, action: String, params: Map<String, Any?>): String {
        val flock = connected()
        val duck = WristDuck(find(id, flock))
        val ending = action == "play" && JSON.of(params["on"]).bool == false
        // The dashboard's words for what is in the way, not a general refusal.
        if (!ending && !duck.ready) throw QuackError.Refused(duck.why.ifEmpty { "${duck.name} is busy." })
        return flock.send(action, params, ids = listOf(id)) { true }
    }
    private suspend fun look(ask: WristAsk.Look): String {
        val duck = find(ask.duck, connected())
        val reach = phone.settings()?.reach ?: Reach.usual
        val before = gaze?.takeIf { it.duck == ask.duck && Clock.now() - it.at < 3 }?.look ?: DriveLook(duck.live.head, within = reach)
        val look = before.copy(yaw = ask.yaw?.coerceIn(reach.head("yaw")) ?: before.yaw, pitch = ask.pitch?.coerceIn(reach.head("pitch")) ?: before.pitch)
        gaze = Gaze(ask.duck, look, Clock.now())
        return send(ask.duck, "head", look.params())
    }
    private companion object { const val SOURCE = "watch" }
}
