package technology.tiny.quack.kit

import kotlin.math.max

internal data class DemoPreferences(
    val personality: String = "Warm, curious and brief. A little proud of its walking.",
    val gestures: Boolean = true, val moves: Boolean = true, val camera: Boolean = true, val tags: Boolean = true,
    val provider: String = "openai", val model: String = "gpt-6.3-astra", val effort: String = "auto", val tier: String = "auto", val verbosity: String = "default",
)
internal class DemoThinker(on: Boolean = false, var next: Double = 0.0) {
    var settings = ThinkerSettings(on, minutes = 5, gestures = true, telegram = false, photos = false, senses = false, speak = true)
    val on: Boolean get() = settings.on
    var thinking = false
    /** The duck it plays live with now, or nothing. */
    var live = ""
    var last = ""
    var lastAt = 0.0
}
internal class DemoAgents {
    var provider = "openai"
    var voiceModel = "gpt-realtime-2.1"
    var voice = "marin"
    /** The call through this phone. */
    var phone: DemoCall? = null
    /** Calls through a duck's own microphone. */
    val lines = mutableMapOf<String, DemoCall>()
    var telegram = true
    var telegramToken = true
    var people = listOf<TelegramInfo.Person>()
    val thinkers = mutableMapOf<String, DemoThinker>()
    /** The thoughts it had lately, so that it does not repeat itself. */
    var used = listOf<Int>()
    var chatting = 0
    val memory = DemoMemory()
}
/** Learning after each conversation, and from what happened before. */
internal class DemoMemory {
    var reflect = false
    /** Requests that reading the past still takes. */
    var unread = 2
    var lastAt = 0.0
    val json: JSON get() = json("reflect" to reflect, "reading" to false, "last_at" to lastAt, "past" to false, "piece" to 0, "pieces" to 0, "error" to "")
}

internal val DemoWorld.calls: String get() = ducks.filter { it.id in agents.lines }.joinToString { it.name }
internal val DemoWorld.working: String
    get() = (ducks.filter { agents.thinkers[it.id]?.thinking == true }.map { "${it.name} · Thinker" } + if (agents.chatting > 0) listOf("Chat") else emptyList()).joinToString(" · ")
/** Whether the chosen model can watch and listen. */
internal val DemoWorld.watches: Boolean get() = preferences.provider == "openai" && preferences.model.startsWith("gpt-6.3-astra")

private class Voices(val id: String, val label: String, val model: String, val key: Boolean, vararg val names: String)
private val voices = listOf(
    Voices("openai", "OpenAI", "gpt-realtime-2.1", true, "marin", "cedar", "alloy", "ash", "ballad", "coral", "echo", "sage", "shimmer", "verse"),
    Voices("gemini", "Google Gemini", "gemini-3.8-live", true, "Puck", "Kore", "Aoede", "Charon", "Fenrir", "Leda", "Orus", "Zephyr"),
    Voices("nova", "Amazon Nova Sonic", "amazon.nova-2-5-sonic", false, "tiffany", "matthew", "amy"),
)

private fun DemoWorld.agentsJSON(): JSON {
    val options = voices.map {
        val mine = it.id == agents.provider
        json(
            "id" to it.id, "label" to it.label, "model" to if (mine) agents.voiceModel else it.model, "voice" to if (mine) agents.voice else it.names[0],
            "voices" to it.names.toList(), "key" to it.key, "has_key" to (it.id == "openai"),
        )
    }
    val devices = ducks.filter { it.isReal }.map {
        val call = it.id in agents.lines
        json("slug" to it.id, "name" to it.name, "paired" to true, "listening" to call, "recording" to call, "connected" to it.online, "active" to call, "error" to "")
    }
    val thinkers = ducks.associate { it.id to thinkerJSON(it) }
    return json(
        "locked" to false, "model" to true,
        "voice" to json("provider" to agents.provider, "active" to (agents.phone != null), "error" to "", "ready" to (agents.provider == "openai"), "options" to options, "devices" to devices),
        "telegram" to json(
            "on" to agents.telegram, "state" to if (agents.telegram) "on" else "off", "error" to "", "has_token" to agents.telegramToken,
            "username" to if (agents.telegramToken) "demo_flock_bot" else "", "people" to agents.people.map { json("id" to it.id, "name" to it.name, "owner" to (it.id == agents.people[0].id)) },
            "strangers" to emptyList<Any>(),
        ),
        "thinkers" to thinkers, "thinker" to ducks.firstOrNull()?.let { thinkers[it.id] },
        "notes" to store.notes.takeLast(300), "notes_total" to store.notes.size, "max_notes" to max(300, (store.notes.size / 100 + 1) * 100),
        "memory" to agents.memory.json,
    )
}
private fun DemoWorld.thinkerJSON(d: DemoDuck): JSON {
    val t = agents.thinkers[d.id] ?: DemoThinker()
    val s = t.settings
    return s.json.with(
        "state" to if (s.on) "on" else "off", "error" to "", "live" to t.live, "video" to watches, "thinking" to t.thinking,
        "listening" to (s.on && s.senses || t.live.isNotEmpty() && d.isReal), "next" to if (s.on && s.minutes > 0) (clock.wall + max(0.0, t.next - now)).rounded() else 0,
        "last" to t.last, "last_at" to t.lastAt, "mind" to emptyList<Any>(), "set_up" to (s.on || t.last.isNotEmpty()), "thoughts" to store.thoughts(d.name).map(DemoStore::json),
    )
}

/** One page of the notes: the newest first, or those with a word of the search. */
private fun DemoWorld.notesJSON(r: DemoRequest): JSON {
    fun number(name: String, usual: Int, range: IntRange) = r.query[name].let { if (it == null) usual else it.toIntOrNull()?.takeIf(range::contains) ?: throw DemoRefused("Invalid request", 422) }
    val page = number("page", 1, 1..Int.MAX_VALUE)
    val size = number("size", 50, 1..200)
    val wanted = DemoStep.words(r.query["q"] ?: "")
    val found = store.notes.asReversed().filter { note -> wanted.isEmpty() || DemoStep.words("${note.about} ${note.text}").any { it in wanted } }
    val rest = found.drop((page - 1L).times(size).coerceAtMost(found.size.toLong()).toInt())
    return json("notes" to rest.take(size), "found" to found.size, "total" to store.notes.size, "page" to page, "more" to (rest.size > size))
}
/** Switching agents on and off, and what they remember. */
internal fun DemoWorld.agentsAnswer(r: DemoRequest): JSON {
    val body = r.body
    val path = r.path
    fun part(at: Int) = path.getOrElse(at) { "" }
    when (listOf(r.method, path[0], if (path.size == 1) "" else part(1), path.size.toString()).joinToString(" ")) {
        "GET agents  1" -> Unit
        "POST notes  1" -> {
            val text = (body["text"].string ?: "").split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
            if (text.isEmpty()) throw DemoRefused("Invalid request", 422)
            store.remember(text, "page", about = body["about"].string ?: "", important = body["important"].bool ?: false)
        }
        "GET notes  1" -> return notesJSON(r)
        "PUT notes ${part(1)} 2" -> {
            val note = store.notes.firstOrNull { it.id.toString() == path[1] } ?: throw DemoRefused("That note is already gone", 404)
            val text = body["text"].string?.trim() ?: note.text
            if (text.isEmpty()) throw DemoRefused("Invalid request", 422)
            val new = note.copy(
                ts = if (text == note.text) note.ts else clock.wall, text = text, about = body["about"].string ?: note.about, confirmed = clock.wall,
                important = body["important"].bool ?: note.important, onlyFor = if (body["private"].bool == false) "" else note.onlyFor,
            )
            store.notes = store.notes.map { if (it.id == note.id) new else it }
            return new.json
        }
        "GET memory  1" -> return agents.memory.run { json.with("unread" to unread) }
        "PUT memory  1" -> agents.memory.reflect = body["reflect"].bool ?: throw DemoRefused("Invalid request", 422)
        "POST memory past 2" -> agents.memory.run { unread = 0; lastAt = clock.wall }
        "DELETE memory past 2" -> Unit
        "DELETE notes ${part(1)} 2" -> {
            if (store.notes.none { it.id.toString() == path[1] }) throw DemoRefused("That note is already gone", 404)
            store.notes = store.notes.filter { it.id.toString() != path[1] }
        }
        "PUT agents thinker 3" -> setThinker(need(path[2]), body)
        "POST agents thinker 4" -> {
            val t = agents.thinkers[need(path[2]).id]
            if (path[3] != "now") throw DemoRefused("Not Found", 404)
            if (t == null || !t.on || t.thinking || t.live.isNotEmpty()) throw DemoRefused("This thinker is busy or off")
            t.next = now
            return json("ok" to true)
        }
        "PUT agents voice 2" -> {
            val choice = voices.firstOrNull { it.id == body["provider"].string } ?: throw DemoRefused("Choose a voice provider")
            val same = choice.id == agents.provider
            agents.provider = choice.id
            agents.voiceModel = body["model"].string.orEmpty().ifEmpty { if (same) agents.voiceModel else choice.model }
            agents.voice = body["voice"].string.orEmpty().ifEmpty { if (same) agents.voice else choice.names[0] }
        }
        "PUT agents telegram 2" -> {
            body["token"].string?.let { agents.telegramToken = it.isNotEmpty() }
            if (body["on"].bool == true && !agents.telegramToken) throw DemoRefused("Paste a bot token first")
            agents.telegram = body["on"].bool ?: false
            store.add("operator", "settings", "Turned telegram ${if (agents.telegram) "on" else "off"}", "telegram")
        }
        "POST agents telegram 3" -> {
            if (path[2] != "link") throw DemoRefused("Not Found", 404)
            if (!agents.telegram) throw DemoRefused("Turn Telegram on first")
            return json("url" to "https://demo.quack.invalid/telegram?start=demo", "minutes" to 10)
        }
        "DELETE agents telegram 4" -> {
            if (agents.people.none { it.id.toString() == path[3] }) throw DemoRefused("That person is not connected", 404)
            agents.people = agents.people.filter { it.id.toString() != path[3] }
        }
        "POST agents device 4" -> {
            val d = need(path[2])
            if (path[3] == "start") {
                if (!d.isReal) throw DemoRefused("Only a real duck has a microphone and a speaker")
                if (!d.online) throw DemoRefused("${d.name} is offline")
                deviceCall(d, peers[body["peer"].string ?: ""])
            } else endDeviceCall(d.id)
        }
        else -> throw DemoRefused("Not Found", 404)
    }
    return agentsJSON()
}
private fun DemoWorld.setThinker(d: DemoDuck, body: JSON) {
    fun switch(name: String) = body[name].bool ?: throw DemoRefused("Invalid request", 422)
    val minutes = body["minutes"].int?.takeIf { it in ThinkerSettings.paces } ?: throw DemoRefused("Invalid request", 422)
    val wanted = ThinkerSettings(switch("on"), minutes, switch("gestures"), switch("telegram"), switch("photos"), switch("senses"), switch("speak"))
    if (wanted.senses) {
        if (!wanted.on || wanted.minutes != 0) throw DemoRefused("Choose continuous mode with GPT-6.3 Astra for device audio and video.")
        if (!d.isReal) throw DemoRefused("Only a real duck has its own microphone and camera")
    }
    val t = agents.thinkers.getOrPut(d.id) { DemoThinker() }
    if (t.on != wanted.on) store.add("operator", "settings", "Turned thinker ${if (wanted.on) "on" else "off"}", "thinker", d.name)
    // The first thought comes soon, so switching it on is seen to do something.
    if (wanted.on && (!t.on || t.settings.minutes != wanted.minutes)) t.next = now + 4
    t.settings = wanted
}
