package technology.tiny.quack.kit

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import okhttp3.HttpUrl

// What the agents' settings mean in words, and which switch is missing when something cannot work.

/** Lets a duck's audio bridge in. Returns its key, which the dashboard shows only this once. */
suspend fun API.pairAudio(duck: String): String = call("POST", "/api/agents/device/$duck/pair", JSON)["key"].string ?: ""
/** What to run on the duck's own computer to give the dashboard its microphone and speaker. */
fun API.audioBridge(slug: String): String {
    val url = dashboard.url
    val host = if (':' in url.host) "[${url.host}]" else url.host
    val port = if (url.port == HttpUrl.defaultPort(url.scheme)) "" else ":${url.port}"
    return "python3 duck_audio.py ${if (url.isHttps) "wss" else "ws"}://$host$port/ws/duck-audio/$slug"
}
suspend fun API.unpairAudio(duck: String): AgentsInfo = call("DELETE", "/api/agents/device/$duck", AgentsInfo)

/** "14:30" or "2:30 PM". The app names one that knows what the person has chosen in the phone's settings. */
@Volatile var shortTime: (Instant) -> String = { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(it) }

/** How the duck's microphone and speaker are. */
val DuckAudio.words: String
    get() = when {
        active -> if (!connected) "Reconnecting" else if (listening) "In a call, and the Thinker listens" else "In a call"
        listening -> "The Thinker listens"
        recording -> "Recording a run"
        else -> if (connected) "Connected" else if (paired) "Waiting for the duck’s audio bridge" else "Not paired"
    }
/** Its microphone is open. */
val DuckAudio.hears: Boolean get() = active || listening || recording

val VoiceInfo.words: String
    get() {
        val calls = devices.count { it.active }
        return when {
            error.isNotEmpty() -> "Check setup"
            calls > 0 -> if (calls == 1) "1 duck in a call" else "$calls ducks in a call"
            else -> if (active) "In a call" else if (ready) "Ready" else "Needs a key"
        }
    }
val VoiceInfo.current: VoiceOption? get() = options.firstOrNull { it.id == provider } ?: options.firstOrNull()

val TelegramInfo.words: String
    get() = when {
        !on -> "Off"
        error.isNotEmpty() -> "Check setup"
        state != "on" -> "Connecting"
        else -> if (people.isEmpty()) "Nobody yet" else if (people.size == 1) "1 person" else "${people.size} people"
    }

val ThinkerInfo.words: String
    get() = when {
        live.isNotEmpty() -> "Live"
        !on -> "Off"
        error.isNotEmpty() -> "Check setup"
        thinking -> "Thinking"
        listening -> "Watching and listening"
        state != "on" -> "Starting"
        else -> if (minutes == 0 || next <= System.currentTimeMillis() / 1000.0) "On" else "Next " + shortTime(instant(next))
    }

/** How many turns the provider may bill in a day. Continuous starts one every four seconds. */
fun ThinkerSettings.Companion.turnsADay(minutes: Int): Int = if (minutes == 0) 86_400 / 4 else 1440 / minutes
/** The same as a person reads it: "21,600". */
fun ThinkerSettings.Companion.turnsInWords(minutes: Int): String = NumberFormat.getIntegerInstance().format(turnsADay(minutes))

/** The rules of docs/agents.md for one duck's Thinker: what is missing, and who can fix it. */
class ThinkerRules(val agents: AgentsInfo, val duck: Duck, val settings: Settings?) {
    enum class Fix {
        /** The model, or what agents may do: Settings. */
        settings,
        voice, telegram,
        /** Keep this duck's controls on. */
        controls,
    }
    data class Hint(val text: String, val fix: Fix? = null)

    val thinker: ThinkerInfo? get() = agents.thinkers[duck.id]
    val audio: DuckAudio? get() = agents.voice.devices.firstOrNull { it.slug == duck.id }

    /** Why it cannot think in the background. */
    val think: Hint? get() = if (agents.model) null else Hint("Thinking needs a model provider. Local commands cannot think.", Fix.settings)
    /** Why it cannot watch and listen live. The live screen says the same and helps with the rest. */
    val live: String?
        get() = LiveSessionNeed.missing(agents, duck, settings, whyNot = null, microphone = LiveSessionNeed.Permission.granted, camera = LiveSessionNeed.Permission.granted).firstOrNull()?.text
    /** It may gesture, but still cannot move. */
    val gestures: Hint?
        get() = when {
            !duck.isReal || thinker?.gestures != true -> null
            settings?.agentGestures == false -> Hint("Gestures by agents are off for the whole dashboard.", Fix.settings)
            !duck.live.control.keep -> Hint("${duck.name} only moves by itself while its controls are kept on. They are not.", Fix.controls)
            settings?.agentMoves == false -> Hint("It makes faces and gestures. Learned moves and walks by agents are off.", Fix.settings)
            else -> null
        }
    /** How its voice gets out. */
    val speak: Hint?
        get() = when {
            thinker?.speak != true || agents.voice.active || audio?.active == true -> null
            audio?.connected == true -> Hint("${duck.name} speaks through its own speaker, without a call. Each spoken line is billed.")
            duck.isReal -> Hint("To hear ${duck.name}, start a call or connect its audio bridge.", Fix.voice)
            else -> Hint("To hear ${duck.name}, start a call.", Fix.voice)
        }
    /** The duck's own camera and microphone: only a real duck has them, and only the continuous Thinker uses them. */
    val showsSenses: Boolean get() = duck.isReal && thinker?.let { it.senses || it.video && it.minutes == 0 } == true
    val senses: Hint?
        get() {
            val thinker = thinker?.takeIf { !it.senses } ?: return null
            return when {
                audio?.connected != true -> Hint("Connect ${duck.name}’s audio bridge first.", Fix.voice)
                settings?.agentCamera == false -> Hint("Allow agents the camera in Settings.", Fix.settings)
                thinker.live.isNotEmpty() -> Hint("End the live session first.")
                else -> null
            }
        }
    val telegram: Hint?
        get() = if (thinker?.telegram == true && agents.telegram.people.isEmpty()) Hint("Nobody is connected on Telegram yet.", Fix.telegram) else null

    /** What a person should agree to before a change: a bill that grows by itself, or a real duck that moves by itself. */
    fun question(before: ThinkerSettings): String? {
        val old = thinker ?: return null
        if (!before.on) return null
        val parts = buildList {
            if (before.minutes == 0 && (!old.on || old.minutes != 0 || before.senses != old.senses)) add(
                "${duck.name} will think all the time: up to ${ThinkerSettings.turnsInWords(0)} turns a day, also while Quack is closed. Your provider bills each one.",
            )
            if (duck.isReal && before.gestures && (!old.on || !old.gestures)) add(
                "${duck.name} will move and walk by itself while its controls are kept on. Clear the floor and stay near.",
            )
        }
        return parts.joinToString("\n\n").ifEmpty { null }
    }
    /** The dashboard takes "think now" only from a Thinker that waits for its next turn. */
    val canThinkNow: Boolean get() = thinker?.let { it.on && it.state == "on" && !it.thinking && !it.listening && it.live.isEmpty() } == true
}
