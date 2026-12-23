package technology.tiny.quack.kit

/** Whether a duck can learn something now. The dashboard asks the same before it installs a move. */
sealed interface MoveLesson {
    data object Ready : MoveLesson
    data class Offline(val why: String) : MoveLesson
    /** Its motors sleep: the walking software has not started. */
    data class Asleep(val why: String) : MoveLesson
    /** It lies on the floor, or has not found its joints yet. Getting up helps. */
    data class Down(val why: String) : MoveLesson
    data object Playing : MoveLesson
    data class Busy(val what: String) : MoveLesson
    data class Blocked(val why: String) : MoveLesson

    /** Null when it can learn. */
    val reason: String?
        get() = when (this) {
            Ready -> null
            is Offline -> why
            is Asleep -> why
            is Down -> why
            is Blocked -> why
            Playing -> "Playing a game"
            is Busy -> if (what.isEmpty()) "Busy" else "Busy: $what"
        }

    companion object {
        operator fun invoke(duck: Duck): MoveLesson {
            val c = duck.live.control; val why = c.blocked ?: ""
            return when {
                !duck.live.online -> Offline(duck.live.error.ifEmpty { "Offline" })
                duck.isReal && why.isNotEmpty() -> when {
                    duck.allowMotion && duck.readiness.enabled == false -> Asleep(why)
                    duck.allowMotion && (duck.fallen || duck.readiness.homed == false) -> Down(why)
                    else -> Blocked(why)
                }
                duck.isReal && duck.games.isNotEmpty() -> Playing
                c.effect != null || c.combo != null -> Busy(duck.performing)
                duck.isReal && c.driving -> Busy("Walking")
                else -> Ready
            }
        }
    }
}

/** Whether a duck can run a move it knows now, and what helps when it cannot. */
sealed interface MoveCheck {
    data object Go : MoveCheck
    /** Untrusted on a real duck: ask first. */
    data object Ask : MoveCheck
    data object Unknown : MoveCheck
    data object Enable : MoveCheck
    data object Stand : MoveCheck
    data object Sit : MoveCheck
    data class Blocked(val why: String) : MoveCheck

    val canRun: Boolean get() = this == Go || this == Ask

    companion object {
        /** `seated` is null when nobody said how the move starts; the dashboard then decides. */
        operator fun invoke(duck: Duck, move: Move?, seated: Boolean?): MoveCheck {
            if (move == null) return Unknown
            val lesson = MoveLesson(duck)
            if (lesson != MoveLesson.Playing) lesson.reason?.let { return Blocked(it) }
            duck.live.control.blocked?.takeIf { it.isNotEmpty() }?.let { return Blocked(it) }
            // Every other game lets a move interrupt it. Wandering steers the duck itself.
            if (GameName.solo in duck.games) return Blocked("Playing a game")
            if (!duck.live.control.armed) return if (duck.canEnable) Enable else Blocked("Another screen has the controls")
            return when {
                seated == false && duck.seat == true -> Stand
                seated == true && duck.seat == null -> Blocked("It cannot sit down, and this move starts sitting")
                seated == true && duck.seat == false -> Sit
                else -> if (duck.isReal && !move.trusted) Ask else Go
            }
        }
    }
}

/** A move some of the chosen ducks know. The same name can hide different versions, so each duck keeps its own. */
data class KnownMove(
    val move: Move,
    /** By duck. */
    val versions: Map<String, Move>,
) {
    val id: String get() = move.name
    /** False when it fell in its rehearsal on at least one of them. */
    val trusted: Boolean get() = versions.values.all { it.trusted }

    companion object {
        /** In the ducks' own order: what they learned last comes first. */
        fun all(of: List<About>): List<KnownMove> {
            val found = linkedMapOf<String, KnownMove>()
            for (duck in of) for (move in duck.moves) {
                val known = found[move.name] ?: KnownMove(move, emptyMap())
                found[move.name] = known.copy(versions = known.versions + (duck.id to move))
            }
            return found.values.toList()
        }
    }
}

/** Who the chosen ducks are. Unlike [Flock.targets] it does not change with every state message, so a list may read it. */
val Flock.chosen: List<About>
    get() {
        if (about.size == 1) return about
        open?.let { id -> about.firstOrNull { it.id == id } }?.let { return listOf(it) }
        return about.filter { it.id !in left }
    }
