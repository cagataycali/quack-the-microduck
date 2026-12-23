package technology.tiny.quack.kit

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

/** One thing a duck is busy with now, for the short list over its picture. */
data class Doing(
    val kind: Kind,
    val title: String,
    val detail: String = "",
    /** How far a combination has come, 0…1. */
    val progress: Double? = null,
) {
    enum class Kind { combo, effect, game, walk, call, work, recording, sees, hears }
    val id: String get() = if (kind == Kind.game) kind.name + title else kind.name
}

/** What it does and notices now, most important first. `calls` and `working` come from the flock and name ducks. */
fun Duck.doings(calls: String = "", working: String = ""): List<Doing> {
    val all = mutableListOf<Doing>()
    if (calls.split(",").any { it.trim() == name }) all += Doing(Doing.Kind.call, "In a call", "through its own microphone")
    // "Pip · Thinker · Telegram · Chat": a name stands before what works for it, the shared agents stand alone.
    val work = working.split(" · ")
    work.forEachIndexed { i, word ->
        if (word == "Thinker") { if (i > 0 && work[i - 1] == name) all += Doing(Doing.Kind.work, "Thinking", "Thinker") }
        else if (word == "Chat" || word == "Telegram") all += Doing(Doing.Kind.work, "Agent at work", word)
    }
    if (!live.online) return all.distinctBy { it.id }
    val c = live.control
    val combo = c.combo
    if (combo != null && combo.at in combo.steps.indices) {
        all += Doing(Doing.Kind.combo, combo.steps[combo.at].titled, "${combo.at + 1} of ${combo.steps.size}", (combo.at + 1).toDouble() / combo.steps.size)
    } else if (c.effect != null) all += Doing(Doing.Kind.effect, performing)
    for (news in DriveGame.news(this)) all += Doing(Doing.Kind.game, news.title, news.detail)
    val way = live.move?.applied.orEmpty()
    val speed = hypot(way.getOrElse(0) { 0.0 }, way.getOrElse(1) { 0.0 })
    if (speed > 0.01) all += Doing(Doing.Kind.walk, "Walking", String.format(Locale.ROOT, "%.2f m/s", speed))
    else if (abs(way.getOrElse(2) { 0.0 }) > 0.05) all += Doing(Doing.Kind.walk, "Turning")
    live.recording?.let { all += Doing(Doing.Kind.recording, "Recording", "${near(floor(it))} s") }
    val labels = live.sees.map { it.label }.distinct().sorted()
    if (labels.isNotEmpty()) all += Doing(Doing.Kind.sees, "Sees " + labels.take(3).joinToString(", "))
    val near = live.nearby.filter { (it.age ?: 0.0) < 10 }
    if (near.isNotEmpty()) all += Doing(Doing.Kind.hears, if (near.size == 1) "A duck is near" else "${near.size} ducks are near", if (near.any { it.singing }) "singing" else "")
    return all.distinctBy { it.id }
}
