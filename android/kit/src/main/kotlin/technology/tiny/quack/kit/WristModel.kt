package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Everything the watch app shows and does. It prefers the phone's live link and falls back to plain HTTPS.
 * Use it on the dispatcher of [scope], which is the main thread in the app.
 */
class WristModel(val scope: CoroutineScope, internal val store: Store = Store(), private val transport: Transport? = null) {
    enum class Route {
        /** No dashboard yet: open Quack on the phone. */
        unpaired,
        connecting,
        /** Everything works. */
        phone,
        /** Stop, state, camera and questions work. Walking and actions need the phone. */
        alone,
        offline,
        signedOut,
    }
    data class Notice(val text: String, val bad: Boolean = false, val id: Int = 0)
    data class Exchange(val id: Int, val question: String, val parts: List<Part> = emptyList(), val trouble: String? = null, val done: Boolean = false) {
        val text: String get() = Part.said(parts)
        /** The tool that runs now. */
        val working: String? get() = (parts.lastOrNull() as? Part.Tool)?.takeIf { !done && it.ok == null }?.name?.titled
    }
    /** Where the watch keeps the key and small things. */
    class Store(
        val load: () -> Dashboard? = Vault::load,
        val save: (Dashboard?) -> Unit = { Vault.save(it) },
        val defaults: Defaults = Vault.defaults,
    )

    var route by mutableStateOf(Route.unpaired); private set
    /** The phone can be woken, though its own link may still be opening. */
    var near by mutableStateOf(false); private set
    var ducks by mutableStateOf<List<WristDuck>>(emptyList()); private set
    var chosen by mutableStateOf(store.defaults[LAST]); private set
    var actions by mutableStateOf<List<WristAction>>(emptyList()); private set
    var reach by mutableStateOf(Reach.usual); private set
    /** Ids of the actions used last, newest first. */
    var recent by mutableStateOf(store.defaults.json(RECENT).strings ?: emptyList()); private set
    var agents by mutableStateOf<AgentsInfo?>(null); private set
    var talk by mutableStateOf<List<Exchange>>(emptyList()); private set
    var notice by mutableStateOf<Notice?>(null); private set
    /** The action, or "stop", that is under way. */
    var busy by mutableStateOf<Set<String>>(emptySet()); private set
    private var dashboard by mutableStateOf<Dashboard?>(null)
    val hold = WristHold(scope)
    /** The dashboard's own name. */
    val dashboardName: String get() = dashboard?.dashboard ?: "Quack"
    /** Where the dashboard is, or null for none and for the demo, which is nowhere. */
    val host: String? get() = dashboard?.takeIf { !it.isDemo }?.url?.host
    val duck: WristDuck? get() = ducks.firstOrNull { it.id == chosen } ?: ducks.firstOrNull()
    val asking: Boolean get() = talk.lastOrNull()?.done == false

    var pipe: WristPipe? = null
    /** Called when the watch face and the tile should show something new. */
    var onGlance: ((Glance) -> Unit)? = null
    private var api: API? = null
    private var peer = ""
    private var link = WristState.Link.off
    private var heard = Clock.now() - 60
    private var runner: Job? = null
    private var answer: Job? = null
    private var listed: String? = null
    private var wanted: Double? = null
    private var looking = false
    private var stops = 0
    private var shown: Glance? = null
    private var serial = 0

    init {
        hold.duck = { if (canWalk) duck?.id else null }
        hold.send = { m ->
            val pipe = pipe
            if (pipe == null || !pipe.reachable) lost() else pipe.tell(WristAsk.Walk(m), failed = ::lost)
        }
        store.load()?.let { use(it); shown = Glance.saved() }
    }
    private fun use(new: Dashboard?) {
        dashboard = new
        val home = scope.coroutineContext[ContinuationInterceptor] ?: EmptyCoroutineContext
        val demo = if (new?.isDemo == true) WristDemo(home) { pipe } else null
        api = new?.let { API(it, transport ?: demo, Consent(store.defaults)) }
        route = if (new == null) Route.unpaired else Route.connecting
        ducks = emptyList(); actions = emptyList(); agents = null; listed = null; peer = ""; link = WristState.Link.off
    }

    // The key

    /** The phone's word on which dashboard this is. None means: forget it here too. */
    fun paired(news: WristPairing) {
        // The system hands over what the phone left again at every start, and an answer may have been newer.
        val date = news.date.seconds
        if (date < (store.defaults[PAIRED]?.toDoubleOrNull() ?: 0.0)) return
        store.defaults[PAIRED] = date.toString()
        Consent(store.defaults).set(news.grants ?: emptyMap(), at = news.dashboard)
        if (news.dashboard == null) { if (dashboard != null) forget(); return }
        if (news.dashboard != dashboard) {
            change(news.dashboard)
            // Otherwise only the next start of the app would ask how the agents are.
            if (runner != null) scope.launch { loadAgents() }
        }
        news.catalog?.let { if (it != Catalog.saved()) it.save() }
        if (chosen == null) news.chosen?.let(::remember)
        news.glance?.let(::seen)
    }
    /**
     * What the phone left while this watch was away. When it names another dashboard, the key here is for the wrong one:
     * Stop would go to ducks that nobody means. It is forgotten at once, and the phone is asked for the right one.
     */
    fun noted(note: WristNote) {
        if (note.board == dashboard?.id) {
            note.grants?.let { if (note.date.seconds >= (store.defaults[PAIRED]?.toDoubleOrNull() ?: 0.0)) Consent(store.defaults).set(it, at = dashboard) }
            note.glance?.let(::seen)
            return
        }
        paired(WristPairing(null, date = note.date))
        if (note.board != null && dashboard == null) scope.launch { refresh() }
    }
    private fun change(new: Dashboard?) {
        hold.letGo(); answer?.cancel(); talk = emptyList()
        store.save(new)
        use(new)
        shown = null
    }
    private fun forget() {
        change(null)
        Glance.clear(); Catalog.clear()
        store.defaults[LAST] = null; store.defaults[RECENT] = null
        chosen = null; recent = emptyList()
        onGlance?.invoke(Glance("", birds = emptyList()))
    }
    /** How the ducks are, sent by the phone for the watch face alone. */
    fun seen(glance: Glance) {
        if (dashboard != null && shown.let { it == null || glance.date > it.date }) show(glance)
    }

    // How the ducks are

    /** Runs while the app is on the screen. */
    fun open() {
        if (runner != null) return
        scope.begin({ runner = it }) {
            while (isActive) {
                refresh()
                // A phone that is near only needs a moment to open its link.
                delay(when (route) { Route.phone -> 1500; Route.alone -> if (near) 1000 else 5000; else -> 2000 })
            }
        }
        scope.launch { loadAgents() }
    }
    fun close() {
        hold.letGo()
        runner?.cancel(); runner = null
    }
    fun reachabilityChanged() {
        near = pipe?.reachable == true
        if (!near) lost()
        if (runner != null) scope.launch { refresh() }
    }
    private fun lost() = hold.letGo("Your phone is out of reach.")

    suspend fun refresh() {
        near = pipe?.reachable == true
        if (dashboard == null) askForKey()
        for (i in 0..1) {
            val pipe = pipe?.takeIf { dashboard != null && it.reachable } ?: break
            heard(maybe { pipe.ask(WristAsk.State, within = 4.0) } ?: break)
            if (dashboard != null) break
            askForKey()
        }
        if (dashboard == null) { route = Route.unpaired; return }
        if (Clock.now() - heard < 5 && (link == WristState.Link.open || link == WristState.Link.signedOut)) return
        refreshAlone()
    }
    /** The phone hands its key over by itself, but the message may have been lost. */
    private suspend fun askForKey() {
        val pipe = pipe?.takeIf { it.reachable } ?: return
        (maybe { pipe.ask(WristAsk.Pairing, within = 6.0) } as? WristAnswer.Pairing)?.let { paired(it.pairing) }
    }
    /** What the phone says, asked or by itself. */
    fun heard(news: WristAnswer) {
        when (news) {
            is WristAnswer.Pairing -> paired(news.pairing)
            is WristAnswer.State -> heard(news.state)
            is WristAnswer.Actions -> { listed = news.duck; reach = news.reach; actions = news.all }
            else -> {}
        }
    }
    private fun heard(s: WristState) {
        val dashboard = dashboard ?: return
        // Showing them would hide that Stop, sent from here, goes to another dashboard. The next refresh asks for the right key.
        if (s.board != null && s.board != dashboard.id) { forget(); route = Route.connecting; return }
        link = s.link; peer = s.peer; heard = Clock.now()
        if (s.link != WristState.Link.open) {
            if (s.link == WristState.Link.signedOut) { route = Route.signedOut; ducks = emptyList() }
            hold.letGo("The dashboard cannot be reached.")
            return
        }
        route = Route.phone
        take(s.ducks)
        if (s.chosen != null && s.chosen != chosen && "choose" !in busy) remember(s.chosen)
        if (s.trouble != null && !s.walking) hold.letGo(s.trouble)
        if (listed != duck?.id) scope.launch { loadActions() }
    }
    private suspend fun refreshAlone() {
        val api = api ?: return
        try {
            val found = api.duckRecords().mapNotNull { record ->
                try { WristDuck(api.state(record.id)) } catch (e: CancellationException) { throw e } catch (e: Exception) { if (e == QuackError.SignedOut) throw e else null }
            }
            // The phone may have answered in the meantime, and it knows more.
            if (this.api !== api || link == WristState.Link.open && Clock.now() - heard < 5) return
            route = Route.alone; peer = ""
            take(found)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            if (this.api !== api) return
            if (e == QuackError.SignedOut) { route = Route.signedOut; ducks = emptyList() } else route = Route.offline
        }
    }
    private fun take(now: List<WristDuck>) {
        val known = agents
        ducks = now.map { duck ->
            duck.copy(bird = duck.bird.copy(
                thinker = known?.thinkers?.get(duck.id)?.on ?: duck.bird.thinker,
                call = known?.voice?.devices?.firstOrNull { it.slug == duck.id }?.active ?: duck.bird.call,
            ))
        }
        if (ducks.isNotEmpty()) show(Glance(dashboardName, birds = ducks.map { it.bird }))
    }
    private fun show(glance: Glance) {
        // The watch face needs no write for every step the duck takes, only a fresh time now and then.
        val before = shown
        if (before != null && before.birds == glance.birds && glance.date.seconds - before.date.seconds < 300) return
        shown = glance
        glance.save()
        if (before?.birds != glance.birds) onGlance?.invoke(glance)
    }
    private fun remember(id: String) {
        chosen = id
        store.defaults[LAST] = id
    }

    // What works now

    /** Why walking and actions are not possible, or null. Says what helps. */
    val obstacle: String?
        get() = when (route) {
            Route.unpaired -> "Open Quack on your phone."
            Route.connecting -> "Connecting…"
            Route.alone -> if (near) "Your phone is connecting…" else "To walk and act, keep your phone near."
            Route.offline -> "Dashboard out of reach. Trying again…"
            Route.signedOut -> "No longer paired. Scan a new code on your phone."
            Route.phone -> duck.let { if (it == null) "No ducks yet." else it.why.ifEmpty { null } }
        }
    val way: WristDuck.Way? get() = if (route == Route.phone) duck?.way else null
    val canWalk: Boolean get() = route == Route.phone && duck?.canWalk == true
    fun can(action: WristAction): Boolean = route == Route.phone && duck?.let(action::fits) == true && busy.isEmpty()

    // Doing things

    /**
     * Stops every duck: through the phone and alone at the same time, because the first one to arrive counts. Returns what
     * came of it. The [notice] says the same, but only for a moment.
     */
    suspend fun stop(): Notice {
        hold.letGo()
        // Pressed again means sent again, whatever became of the first one.
        stops += 1; busy += "stop"
        try {
            val said = stopped()
            return Notice(said ?: "Stop unconfirmed. Try again, or pick up the duck.", bad = said == null).also { say(it.text, it.bad) }
        } finally { stops -= 1; if (stops == 0) busy -= "stop" }
    }
    private suspend fun stopped(): String? = coroutineScope {
        // The app may have been started just for this and not know the phone yet. The way alone never waits for that.
        val ways = listOfNotNull<suspend () -> String>(
            pipe?.let { { if (it.found(within = 6.0)) it.words(WristAsk.Stop, within = 6.0) else throw QuackError.Unreachable } },
            api?.let { { it.stop().message } },
        )
        val answers = Channel<String?>(Channel.UNLIMITED)
        for (way in ways) launch { answers.send(maybe(way)) }
        repeat(ways.size) {
            val answer = answers.receive()
            if (answer != null && !answer.startsWith("Stop unconfirmed")) { coroutineContext.cancelChildren(); return@coroutineScope answer }
        }
        null
    }
    suspend fun run(action: WristAction) {
        val id = duck?.id ?: return
        recent = (listOf(action.id) + (recent - action.id)).take(12)
        store.defaults[RECENT] = JSON.of(recent).line
        attempt(action.id) { ask(WristAsk.Act(id, action.action, action.params)) }
        loadActions()
    }
    /** Actions used last, in that order, as far as this duck knows them. */
    val favourites: List<WristAction> get() = recent.mapNotNull { id -> actions.firstOrNull { it.id == id && it.params["on"]?.bool != false } }.take(4)
    suspend fun loadActions() {
        val id = duck?.id ?: return
        val pipe = pipe?.takeIf { route == Route.phone } ?: return
        maybe { pipe.ask(WristAsk.Actions(id), within = 6.0) }?.let(::heard)
    }
    suspend fun choose(id: String) {
        hold.letGo()
        remember(id); actions = emptyList(); listed = null
        val pipe = pipe?.takeIf { route == Route.phone } ?: return
        busy += "choose"
        val news = try { maybe { pipe.ask(WristAsk.Choose(id), within = 6.0) } } finally { busy -= "choose" }
        news?.let(::heard)
    }
    suspend fun enable(keep: Boolean?) {
        val id = duck?.id ?: return
        attempt("enable") { ask(WristAsk.Enable(id, keep)) }
    }
    suspend fun endGame() {
        val id = duck?.id ?: return
        attempt("game") { ask(WristAsk.Act(id, "play", mapOf("on" to JSON.of(false)))) }
    }
    /** Switches motion off, for everybody. That also stops the duck. */
    suspend fun release() {
        val id = duck?.id ?: return
        val api = api ?: return
        attempt("release") { api.stop(listOf(id), release = true).message }
    }
    /** Stands a real duck back up, or starts one. Over HTTPS, in the name of the phone's link. */
    suspend fun getUp() {
        val id = duck?.id ?: return
        val api = api ?: return
        val peer = peer.ifEmpty { return }
        attempt("up") { api.getUp(id, peer) }
    }
    private suspend fun ask(ask: WristAsk): String = (pipe?.takeIf { it.reachable } ?: throw QuackError.Refused("Your phone is out of reach.")).words(ask)
    private suspend fun attempt(name: String, job: suspend () -> String) {
        if (name in busy) return
        busy += name
        try { say(job()) } catch (e: CancellationException) { throw e } catch (e: Exception) { say(e.words, bad = true) } finally { busy -= name }
        refresh()
    }
    fun say(text: String, bad: Boolean = false) {
        if (text.isEmpty()) return
        serial += 1
        val new = Notice(text, bad, serial)
        notice = new
        scope.launch { delay(if (bad) 5000 else 2500); if (notice == new) notice = null }
    }

    // Looking

    /** Turns the head. Only the newest wish travels: older ones would make it lag behind the crown. */
    fun look(yaw: Double) {
        wanted = yaw
        val id = duck?.id
        if (looking || id == null) return
        looking = true
        scope.launch {
            try {
                while (true) {
                    val yaw = wanted ?: break
                    wanted = null
                    try { ask(WristAsk.Look(id, yaw, null)) } catch (e: CancellationException) { throw e } catch (e: Exception) { say(e.words, bad = true); wanted = null }
                }
            } finally { looking = false }
        }
    }
    /** Looks at a point of the picture, −1…1 from its middle. */
    suspend fun aim(x: Double, y: Double, aspect: Double) {
        val id = duck?.id
        if (id == null || looking) return
        looking = true
        try { ask(WristAsk.Aim(id, x, y, aspect)) } catch (e: CancellationException) { throw e } catch (e: Exception) { say(e.words, bad = true) } finally { looking = false }
    }
    suspend fun lookAhead() {
        val id = duck?.id ?: return
        try { ask(WristAsk.Look(id, 0.0, 0.0)) } catch (e: CancellationException) { throw e } catch (e: Exception) { say(e.words, bad = true) }
    }
    /** The newest camera picture. Works without the phone. */
    suspend fun picture(): ByteArray = (api ?: throw QuackError.Unreachable).snapshot(duck?.id ?: throw QuackError.Unreachable)

    // Talking

    /** Says something to the agent. It may use every tool, with the phone's link and alone, while the duck's motion is switched on. */
    fun tell(text: String) {
        val words = text.trim()
        if (words.isEmpty() || asking || api == null) return
        serial += 1
        val id = serial
        talk = (talk + Exchange(id, words)).takeLast(12)
        scope.begin({ answer = it }) {
            try { ask(words, id) } catch (e: CancellationException) { edit(id) { it.copy(trouble = if (it.text.isEmpty()) "Cancelled" else null) }; throw e }
            catch (e: Exception) { edit(id) { it.copy(trouble = e.words) } }
            finally { edit(id) { it.copy(done = true) } }
        }
    }
    fun cancelTelling() { answer?.cancel() }
    private fun edit(id: Int, change: (Exchange) -> Exchange) { talk = talk.map { if (it.id == id) change(it) else it } }
    private suspend fun ask(text: String, id: Int) {
        val api = api ?: throw QuackError.Unreachable
        try {
            api.ask(text, peer = if (route == Route.phone) peer else "").collect { part -> edit(id) { it.copy(parts = Part.add(part, it.parts)) } }
        } catch (e: QuackError) {
            // This watch has no way to the dashboard of its own, or an older answer about AI services. The phone has both.
            val pipe = pipe
            if (route != Route.phone || !e.isForPhone || pipe == null) throw e
            val said = pipe.words(WristAsk.Tell(text, duck?.id), within = 90.0)
            edit(id) { it.copy(parts = listOf(Part.Text(said))) }
        }
    }

    // The Thinker

    val thinker: ThinkerInfo? get() = duck?.let { agents?.thinkers?.get(it.id) }
    /** Why the Thinker cannot be switched on, or null. */
    val thinkerObstacle: String?
        get() {
            val agents = agents ?: return "Loading"
            if (agents.locked) return "Not on this dashboard"
            return if (thinker?.on != true && !agents.model) "Choose a model provider on the dashboard first" else null
        }
    suspend fun loadAgents() {
        val api = api ?: return
        for (wait in listOf(0L, 2000, 6000)) {
            delay(wait)
            val found = maybe { api.agents() } ?: continue
            if (this.api === api) { agents = found; take(ducks) }
            return
        }
    }
    suspend fun setThinker(on: Boolean) {
        val id = duck?.id ?: return
        val api = api ?: return
        val now = thinker?.settings ?: return
        // As the dashboard does: off also ends listening through the duck's own camera and microphone.
        val wish = now.copy(on = on, senses = on && now.senses)
        attempt("thinker") {
            agents = try { api.set(thinker = wish, duck = id) } catch (e: QuackError.AskFirst) {
                // The answer may be newer on the phone.
                val news = pipe?.takeIf { route == Route.phone }?.let { maybe { it.ask(WristAsk.AskFirst(SharedKind.thinker), within = 6.0) } } as? WristAnswer.Pairing ?: throw e
                paired(news.pairing)
                api.set(thinker = wish, duck = id)
            }
            if (on) "Thinker on" else "Thinker off"
        }
    }
    private companion object { const val LAST = "lastDuck"; const val RECENT = "wristRecent"; const val PAIRED = "wristPaired" }
}
