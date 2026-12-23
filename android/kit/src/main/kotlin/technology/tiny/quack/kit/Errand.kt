package technology.tiny.quack.kit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What became of steps somebody asked for from outside the app. */
data class Errand(
    val duck: String,
    /** The dashboard's own words about how it went, such as "Arrived at the door…", or "" when it had nothing to add. */
    val text: String,
    /** False when time ran out before the duck was done. */
    val finished: Boolean = true,
)
/** What the duck sees, in a picture and in words. */
class Sight(val duck: String, val name: String, val picture: ByteArray, val text: String)

/**
 * Like [Remote.perform], but it tells how it really went: a step that failed throws with the dashboard's reason.
 * `progress` gets the step under way and how many there are. When the caller is cancelled, the duck stops.
 * Unless the caller is `sure`, a real duck that would go somewhere by itself or may fall throws [Steps.Question].
 */
suspend fun Remote.run(steps: List<String>, duck: String? = null, sure: Boolean = false, within: Double = 24.0, progress: ((Int, Int) -> Unit)? = null): Errand {
    phone?.let { return it.run(steps, duck, sure, within) }
    return with { flock ->
        val one = pick(duck, flock)
        if (!sure) Steps.question(steps, one)?.let { throw it }
        // A new dashboard has no rows yet, which is not the same as not being able to read them.
        val before = maybe { flock.api.log() }?.let { it.lastOrNull()?.id ?: 0 }
        takeControls(one.id, flock)
        try {
            flock.send("combo", mapOf("steps" to steps), ids = listOf(one.id))
            flock.nextState()
            val limit = Clock.now() + within
            while (true) {
                // First of all: without a link nothing is known of the duck, and that looks as if it were done.
                if (flock.connection != Flock.Connection.open) throw QuackError.Refused("The link to ${one.name} broke. It stops by itself.")
                val c = flock.duck(one.id)?.live?.control ?: break
                if (c.combo == null && c.effect == null) break
                c.combo?.let { progress?.invoke(it.at, it.steps.size) }
                if (Clock.now() > limit) return@with late(one, flock)
                delay(100)
            }
        } catch (e: CancellationException) {
            // This job is over, so the stop needs one of its own.
            background.launch { maybe { flock.api.stop(listOf(one.id)) } }
            throw e
        }
        val rows = before?.let { maybe { flock.api.log(it) } } ?: return@with Errand(one.name, "")
        Errand(one.name, outcome(rows, one.name))
    }
}
/** What the log says about steps that just ended. */
internal fun Remote.outcome(rows: List<Row>, duck: String): String {
    val mine = rows.filter { it.duck == duck || it.duck.isEmpty() }
    mine.lastOrNull { it.kind == "warning" && it.actor == "system" && it.text.startsWith("Stopped at") }?.let { throw QuackError.Refused(it.text) }
    // Turns and trips say how far they came. The rest of these rows only say that the duck walked.
    return mine.filter { it.kind == "drive" && it.text !in listOf("Walking in a combo", "Driving by hand", "Released drive") }.joinToString(". ") { it.text }
}
private suspend fun Remote.late(duck: Duck, on: Flock): Errand {
    val now = on.duck(duck.id)?.performing ?: ""
    val still = "${duck.name} is still busy" + if (now.isEmpty()) "." else " with step $now."
    // The app's own link goes on holding the controls. A link made for this errand ends now, and the duck with it.
    if (on === shared) return Errand(duck.name, still, finished = false)
    maybe { on.api.stop(listOf(duck.id)) }
    return Errand(duck.name, "$still Time ran out, so I stopped it. Open Quack for longer trips.", finished = false)
}

/**
 * Says something to the agent about one duck, with its camera picture when wanted, and returns the answer.
 * `moving` first takes the controls when it can, so that the agent may move a real duck for this phone.
 */
suspend fun Remote.ask(message: String, duck: String?, picture: Boolean = false, moving: Boolean = false): String {
    phone?.let { return it.ask(message, duck, picture) }
    return with { flock ->
        val one = pick(duck, flock)
        // Before anything moves or changes hands.
        flock.api.permit(message)
        var text = message
        if (flock !== shared) {
            // The agent means the ducks this link has chosen.
            flock.show(one.id)
            flock.nextState()
        } else if (duck != null && flock.about.size > 1 && flock.focus?.id != one.id) text = "${one.name}, $message"
        // An offline or blocked duck can still answer questions.
        if (moving) maybe { takeControls(one.id, flock) }
        said(flock.api, text, flock.peer, picture)
    }
}

/** A Thinker that was switched: whose, and how it is now. */
data class ThinkerSwitch(val duck: String, val on: Boolean)
/** Switches a duck's Thinker on or off and leaves its other settings alone. Null turns it over. */
suspend fun Remote.thinker(on: Boolean?, duck: String? = null): ThinkerSwitch {
    val api = api()
    val records = api.duckRecords()
    val id = duck ?: Vault.defaults["lastDuck"]
    val one = records.firstOrNull { it.id == id } ?: records.firstOrNull().takeIf { duck == null } ?: throw QuackError.Refused("That duck is gone.")
    val before = api.agents().thinkers[one.id]?.settings ?: throw QuackError.Refused("${one.name} has no Thinker.")
    val wish = before.copy(on = on ?: !before.on)
    return ThinkerSwitch(one.name, api.set(thinker = wish, duck = one.id).thinkers[one.id]?.on ?: wish.on)
}

/** Takes the camera picture and asks the agent about it. Without a model it says what the duck itself recognised. */
suspend fun Remote.see(question: String, duck: String? = null): Sight {
    phone?.let { return it.see(question, duck) }
    return with { flock ->
        val one = pick(duck, flock)
        mustBeOnline(one)
        val picture = flock.api.snapshot(one.id)
        val info = maybe { flock.api.agents() }
        val words = if (info != null && info.model && !info.locked) ask(question, one.id, picture = true) else seen(flock.duck(one.id)?.live?.sees ?: emptyList())
        Sight(one.id, one.name, picture, words)
    }
}
internal fun Remote.seen(things: List<Seen>): String {
    val names = things.map { it.label }.distinct()
    if (names.isEmpty()) return "Here is the picture. I do not recognise anything in it."
    return "I see " + names.map { (if (it.take(1).lowercase() in setOf("a", "e", "i", "o", "u")) "an " else "a ") + it }.listed() + "."
}
