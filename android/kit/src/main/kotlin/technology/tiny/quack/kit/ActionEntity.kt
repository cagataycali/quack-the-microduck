package technology.tiny.quack.kit

/**
 * Any one thing the duck can do, for the buttons people choose in widgets, tiles and shortcuts. The id is the kind and
 * the step in the dashboard's words, such as "sound:chirp" or "step:turn left 90 degrees".
 */
data class ActionEntity(val id: String) {
    enum class Kind { step, express, sound, move }
    constructor(kind: Kind, name: String) : this("$kind:$name")

    val kind: Kind get() = Kind.entries.firstOrNull { it.name == id.substringBefore(":") } ?: Kind.step
    val step: String get() = id.substringAfter(":", "")
    fun label(catalog: Catalog = Catalog.saved()): String = when (kind) {
        Kind.move -> catalog.moves.firstOrNull { it.name == step }?.label ?: step.titled
        Kind.step -> basics.firstOrNull { it.step == step }?.label ?: step.titled
        else -> step.titled
    }
    /** As in `symbol(…)`. */
    val symbol: String
        get() = when (kind) {
            Kind.express -> "face.smiling"
            Kind.sound -> "speaker.wave.2"
            Kind.move -> "sparkles"
            Kind.step -> basics.firstOrNull { it.step == step }?.symbol ?: "bird.fill"
        }
    /** The head, a sound: nothing that can fall or bump into something. It also works while the phone is locked. */
    val isCalm: Boolean get() = kind == Kind.sound || kind == Kind.step && step.startsWith("look ")

    data class Basic(val step: String, val label: String, val symbol: String)
    companion object {
        /** Ways every duck can move, in the dashboard's words. */
        val basics = listOf(
            Basic("sit", "Sit down", "arrow.down.to.line"), Basic("stand", "Stand up", "arrow.up.to.line"),
            Basic("turn left 90 degrees", "Turn left", "arrow.turn.up.left"), Basic("turn right 90 degrees", "Turn right", "arrow.turn.up.right"),
            Basic("turn left 180 degrees", "Turn around", "arrow.uturn.left"),
            Basic("look left", "Look left", "arrow.left"), Basic("look right", "Look right", "arrow.right"), Basic("look up", "Look up", "arrow.up"),
            Basic("look down", "Look down", "arrow.down"), Basic("look ahead", "Look ahead", "eye"),
        )
        /** Moves that fell in their rehearsal and expressions that sit down ask first, which a button cannot. They are left out. */
        fun all(catalog: Catalog = Catalog.saved()): List<ActionEntity> {
            if (catalog.ducks.isEmpty()) return emptyList()
            return catalog.expressions.filter { it !in catalog.withPosture }.map { ActionEntity(Kind.express, it) } +
                catalog.moves.filter { it.trusted }.map { ActionEntity(Kind.move, it.name) } +
                catalog.sounds.map { ActionEntity(Kind.sound, it) } +
                basics.filter { it.step !in setOf("sit", "stand") || catalog.ducks.any { duck -> duck.canSit } }.map { ActionEntity(Kind.step, it.step) }
        }
        /**
         * What a button does until the person chooses: what they pinned in the app, else something to hear and something
         * small to see. The first expression in the alphabet is an angry one, so an expression is not a good guess.
         */
        fun usual(place: Int, catalog: Catalog = Catalog.saved()): ActionEntity? {
            val can = all(catalog).map { it.id }.toSet()
            val liked = catalog.liked.orEmpty().filter { it in can }
            liked.getOrNull(place)?.let { return ActionEntity(it) }
            if (catalog.ducks.isEmpty()) return null
            val calm = listOfNotNull(catalog.sounds.firstOrNull()?.let { ActionEntity(Kind.sound, it) }) + ActionEntity(Kind.step, "look up") + ActionEntity(Kind.step, "look ahead")
            return calm.filter { it.id !in liked }.getOrNull(place - liked.size)
        }
    }
}
