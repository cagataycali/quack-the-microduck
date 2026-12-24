package technology.tiny.quack.kit

/** Why some of the chosen ducks cannot be moved from here, in the dashboard's words, and the one thing that helps. */
data class DriveNotice(
    val reason: String,
    /** Who stopped it, when the dashboard knows. */
    val detail: String = "",
    val ducks: List<Duck>,
    val way: Way? = null,
    /** The ducks the button is for. */
    val helps: List<Duck> = emptyList(),
) {
    enum class Way {
        enable,
        /** Only older dashboards give the controls to one screen: a friend holds it, and the owner may take it back at any time. */
        takeBack,
        /** The same with another of the owner's own screens. */
        takeOver,
        endGame, getUp, start, openCare,
    }
    val id: String get() = reason
    /** A robot will be able to move once this is done, so a person checks the floor first. */
    val asksFirst: Boolean get() = way in listOf(Way.enable, Way.takeBack, Way.takeOver) && helps.any { it.isReal }

    companion object {
        fun all(ducks: List<Duck>): List<DriveNotice> =
            ducks.mapNotNull { duck -> obstacle(duck)?.let { it to duck } }.groupBy({ it.first }, { it.second }).map { (reason, stuck) -> made(reason, stuck) }

        private fun made(reason: String, stuck: List<Duck>): DriveNotice {
            val still = stuck.filter { !it.live.control.blocked.isNullOrEmpty() }
            val playing = still.filter { it.live.games.isNotEmpty() }
            val asleep = still.filter { it.about.allowMotion && it.live.readiness.enabled == false }
            val lying = still.filter { it.isReal && it.live.online && it.about.allowMotion && (it.live.safety?.fallen != false || it.live.readiness.homed == false) }
            val free = stuck.filter { it.canEnable }
            val elsewhere = (stuck - still.toSet()).filter { it.live.online && it.live.control.let { c -> !c.armed && c.busy && !c.guest } }
            val (way, helps) = when {
                playing.isNotEmpty() -> Way.endGame to playing
                asleep.isNotEmpty() -> Way.openCare to asleep
                lying.isNotEmpty() -> (if (lying.any { it.live.safety?.fallen != false }) Way.getUp else Way.start) to lying
                free.isNotEmpty() -> (if (free.any { it.live.control.busy }) Way.takeBack else Way.enable) to free
                elsewhere.isNotEmpty() -> Way.takeOver to elsewhere
                else -> null to emptyList()
            }
            // The dashboard gives the same words as its reason, and once is enough.
            val detail = if (way == Way.enable) stuck.firstNotNullOfOrNull { it.live.control.pauseReason.takeIf { why -> why.isNotEmpty() && why != reason } } ?: "" else ""
            return DriveNotice(reason, detail, stuck, way, helps)
        }
        internal fun obstacle(duck: Duck): String? {
            val c = duck.live.control
            if (!c.blocked.isNullOrEmpty()) return c.blocked
            if (c.armed) return null
            if (c.busy) return if (c.guest) "${c.holder ?: "A friend"} has control" else "Another of your screens has control"
            return "Motion is off"
        }
    }
}
