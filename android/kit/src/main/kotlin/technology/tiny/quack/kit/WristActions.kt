package technology.tiny.quack.kit

/** One thing the duck can do with a tap on the watch. The list comes from the dashboard. */
data class WristAction(
    val group: Group,
    val label: String,
    val action: String,
    val params: Map<String, JSON> = emptyMap(),
    /** A question a person answers first, because the duck walks, sits or may fall. */
    val question: String? = null,
    /** Also possible while a game runs. */
    val duringGames: Boolean = false,
) : Writes {
    enum class Group(val title: String) { face("Faces"), move("Moves"), sound("Sounds"), body("Body"), light("Light"), game("Games") }

    val id: String get() = "${group.name}/$label"
    override val json: JSON
        get() = sparse("group" to group, "label" to label, "action" to action, "params" to params, "question" to question, "duringGames" to duringGames)
    /** The same rule as the dashboard's. */
    fun fits(duck: WristDuck): Boolean = when {
        action == "play" && params["on"]?.bool == false -> duck.playing
        duringGames -> duck.ready
        else -> duck.free
    }

    companion object : Reads<WristAction> {
        override fun read(json: JSON): WristAction? = WristAction(
            json["group"].one<Group>() ?: return null, json["label"].string ?: return null, json["action"].string ?: return null,
            json["params"].fields ?: emptyMap(), json["question"].string, json["duringGames"].bool ?: false,
        )
        private fun params(vararg all: Pair<String, Any?>): Map<String, JSON> = all.associate { it.first to JSON.of(it.second) }

        /** What this duck can do now. */
        fun all(duck: Duck, settings: Settings?): List<WristAction> = buildList {
            for (name in duck.about.expressions) {
                val sits = settings?.withPosture?.contains(name) == true
                add(WristAction(Group.face, name.titled, "express", params("name" to name), if (sits) "This expression also makes ${duck.name} sit down. Is there room?" else null))
            }
            for (move in duck.about.moves) {
                val fell = duck.isReal && !move.trusted
                add(WristAction(Group.move, move.label, "move", params("name" to move.name), if (fell) "${move.label} fell over in its rehearsal. Run it on ${duck.name} anyway?" else null))
            }
            for (name in settings?.sounds.orEmpty()) add(WristAction(Group.sound, name.titled, "sound", params("name" to name, "on" to true), duringGames = true))
            val sitting = duck.live.seat
            if (sitting != null && (duck.live.locomotion != "roller" || sitting)) {
                add(WristAction(Group.body, if (sitting) "Stand up" else "Sit down", "seat", params("name" to if (sitting) "stand" else "sit")))
            }
            if (duck.live.light?.on == true) add(WristAction(Group.light, "Light off", "light", params("on" to false), duringGames = true))
            for (name in settings?.lights.orEmpty()) {
                add(WristAction(Group.light, name.titled, "light", params("on" to true, "name" to name, "level" to (duck.live.light?.level ?: 1.0)), duringGames = true))
            }
            if (duck.live.games.isNotEmpty()) add(WristAction(Group.game, "End game", "play", params("on" to false), duringGames = true))
            else addAll(games(duck))
        }
        private fun games(duck: Duck): List<WristAction> = DriveGame.all.filter { it.canStart(on = duck) }.map { game ->
            WristAction(
                Group.game, game.label, "play", params("name" to game.name, "on" to true, "alone" to game.alone),
                if (game.walks && duck.isReal) "${duck.name} will walk without you until you end it. Is the floor clear, with no stairs or edges?" else null, duringGames = true,
            )
        }
    }
}
