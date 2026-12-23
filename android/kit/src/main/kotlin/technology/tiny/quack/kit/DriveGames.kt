package technology.tiny.quack.kit

import java.util.Locale
import kotlin.math.hypot

/** A game as a person knows it. Two of them are the same game on the robot, played in different ways. */
data class DriveGame(
    val label: String,
    val about: String,
    /** The name of a Material Symbol. */
    val symbol: String,
    val name: GameName,
    /** It plays without a person. */
    val alone: Boolean = false,
    /** It walks by itself, so the floor must be clear. */
    val walks: Boolean = false,
    /** Only a robot has what it needs. */
    val real: Boolean = false,
) {
    val id: String get() = label
    fun runs(on: Duck): Boolean = name in on.live.games && (name != GameName.ball || (on.live.play["ball"]["alone"].bool ?: false) == alone)
    fun canStart(on: Duck): Boolean = on.canWalk && (!real || on.isReal) && !(on.live.locomotion == "roller" && name == GameName.solo) && !runs(on)

    data class News(val title: String, val detail: String)

    companion object {
        val all = listOf(
            DriveGame("Play ball", "Finds the ball and kicks it", "sports_soccer", GameName.ball, alone = true, walks = true),
            DriveGame("Laser chase", "Runs after a dot on the floor", "point_scan", GameName.laser, walks = true),
            DriveGame("Wander", "Roams, maps the room and naps by itself", "conversion_path", GameName.solo, walks = true),
            DriveGame("Theremin", "Plays notes from your hand", "back_hand", GameName.theremin),
            DriveGame("Follow me", "Walks after the person it sees", "directions_walk", GameName.follow, walks = true, real = true),
            DriveGame("Gamepad ball", "Kicks on its gamepad’s bumpers", "sports_esports", GameName.ball, real = true),
        )

        /** What the running games say about themselves. */
        fun news(duck: Duck): List<News> = buildList {
            val play = duck.live.play
            fun away(target: JSON): String? {
                val x = target[0].double ?: return null
                val y = target[1].double ?: return null
                return String.format(Locale.ROOT, "%.2f m away", hypot(x, y))
            }
            fun say(title: String, vararg parts: String?) { add(News(title, parts.filterNotNull().joinToString(" · "))) }
            fun game(name: String): JSON? = play[name].takeIf { it.fields != null }

            game("ball")?.let { ball ->
                if (ball["alone"].bool == true) say(
                    "Ball game", (ball["phase"].string ?: "").ifEmpty { "searching" }.titled,
                    if (ball["at"].isNull && ball["target"].isNull) "no ball in sight" else away(ball["target"]),
                    ball["kicks"].int?.let { "$it ${if (it == 1) "kick" else "kicks"}" },
                ) else say("Gamepad ball")
            }
            game("laser")?.let { say("Laser chase", if (it["at"].isNull && it["target"].isNull) "no dot in sight" else away(it["target"])) }
            game("theremin")?.let {
                val hz = it["hz"].double ?: 0.0
                say("Theremin", if (hz > 0) "${near(hz)} Hz" else "no hand in reach", it["hand"].double?.let { far -> "hand at ${near(far * 100)} cm" })
            }
            if (GameName.solo in duck.live.games) say("Wander")
            game("follow")?.let { say("Follows " + (it["what"].string ?: "").ifEmpty { "what it sees" }, away(it["target"])) }
            game("chorale")?.let { say("Sings with other ducks", it["voices"].int?.let { n -> "$n voices" }) }
        }
    }
}
