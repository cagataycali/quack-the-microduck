package technology.tiny.quack.kit

/** How a duck is, as much as the watch shows. */
data class WristDuck(
    val bird: Glance.Bird,
    val ready: Boolean,
    val canWalk: Boolean,
    val free: Boolean,
    /** Why it cannot act now, in words, or "". */
    val why: String,
    val way: Way?,
    /** Sitting, standing, or null when it cannot sit. */
    val seat: Boolean?,
    val playing: Boolean,
    /** Its motion is on, and stays on when nobody is connected. */
    val holding: Boolean,
    val keep: Boolean,
    /** Where the head points, in whole degrees. Left and down are positive. */
    val yaw: Double,
    val pitch: Double,
    /** See [Control.shared]. Null from a phone with an older Quack. */
    val shared: Boolean? = null,
) : Writes {
    /** The way out of what blocks the duck. */
    enum class Way { enable, resume, takeBack, takeOver, getUp, start, endGame, care }

    val id: String get() = bird.id
    val name: String get() = bird.name
    override val json: JSON
        get() = json(
            "bird" to bird, "ready" to ready, "canWalk" to canWalk, "free" to free, "why" to why, "way" to way, "seat" to seat,
            "playing" to playing, "holding" to holding, "keep" to keep, "yaw" to yaw, "pitch" to pitch, "shared" to shared,
        )

    companion object : Reads<WristDuck> {
        operator fun invoke(duck: Duck, thinker: Boolean = false, call: Boolean = false): WristDuck {
            val look = DriveLook(duck.live.head, within = Reach.usual)
            val (why, way) = obstacle(duck)
            return WristDuck(
                Glance.Bird(duck, thinker, call), duck.ready, duck.canWalk, duck.free, why, way, duck.live.seat, duck.live.games.isNotEmpty(),
                duck.live.control.holding, duck.live.control.keep, look.yaw, look.pitch, duck.live.control.shared,
            )
        }
        /** The same words and ways out as on the phone's Drive screen, and what keeps an enabled duck busy. */
        internal fun obstacle(duck: Duck): Pair<String, Way?> {
            if (!duck.live.online) return duck.live.error.ifEmpty { "${duck.name} is offline." } to null
            val notice = DriveNotice.all(listOf(duck)).firstOrNull() ?: return (if (duck.performing.isEmpty()) "" else "Busy: ${duck.performing}") to null
            return notice.reason to when (notice.way) {
                DriveNotice.Way.enable -> if (duck.isReal) Way.enable else Way.resume
                DriveNotice.Way.takeBack -> Way.takeBack
                DriveNotice.Way.takeOver -> Way.takeOver
                DriveNotice.Way.endGame -> Way.endGame
                DriveNotice.Way.getUp -> Way.getUp
                DriveNotice.Way.start -> Way.start
                DriveNotice.Way.openCare -> Way.care
                null -> null
            }
        }
        override fun read(json: JSON): WristDuck? = WristDuck(
            json["bird"].read(Glance.Bird) ?: return null, json["ready"].bool ?: false, json["canWalk"].bool ?: false, json["free"].bool ?: false,
            json["why"].string ?: "", json["way"].one<Way>(), json["seat"].bool, json["playing"].bool ?: false, json["holding"].bool ?: false,
            json["keep"].bool ?: false, json["yaw"].double ?: 0.0, json["pitch"].double ?: 0.0, json["shared"].bool,
        )
    }
}

/** Everything the phone knows that the watch shows. */
data class WristState(
    val link: Link = Link.off,
    /** The phone's name on the dashboard. The agent needs it to move a duck; see [API.ask]. */
    val peer: String = "",
    /** The duck both the phone and the watch show. */
    val chosen: String? = null,
    val ducks: List<WristDuck> = emptyList(),
    /** The duck walks because the watch asks for it. */
    val walking: Boolean = false,
    /** Why the last walk ended by itself. */
    val trouble: String? = null,
    /** Which dashboard these ducks live on, as [Dashboard.id]. The key travels only with a pairing. */
    val board: String? = null,
) : Writes {
    enum class Link { off, connecting, open, signedOut }
    override val json: JSON
        get() = sparse("link" to link, "peer" to peer, "chosen" to chosen, "ducks" to ducks, "walking" to walking, "trouble" to trouble, "board" to board)

    companion object : Reads<WristState> {
        override fun read(json: JSON): WristState? = WristState(
            json["link"].one<Link>() ?: return null, json["peer"].string ?: "", json["chosen"].string, json["ducks"].list(WristDuck) ?: return null,
            json["walking"].bool ?: false, json["trouble"].string, json["board"].string,
        )
    }
}
