package technology.tiny.quack.kit

/**
 * What each duck can do, kept on this phone. Shortcuts, the assistant and the widgets offer names from here, because a
 * question to the network while somebody chooses is too slow. The app writes it whenever something changes.
 */
data class Catalog(
    val ducks: List<Entry> = emptyList(),
    val sounds: List<String> = emptyList(),
    val lights: List<String> = emptyList(),
    /** Expressions that also sit the duck down. */
    val withPosture: List<String> = emptyList(),
    /** Metres a second. */
    val speed: Double = Reach.usual.speed,
    /** What the person pinned on the Drive screen, as "kind:step". Null in a catalog of an older version. */
    val liked: List<String>? = null,
) : Writes {
    data class Entry(
        val id: String,
        val name: String,
        val color: Shell,
        val isReal: Boolean,
        val canSit: Boolean,
        val expressions: List<String>,
        val moves: List<Move>,
        val places: List<Place>,
    ) : Writes {
        constructor(duck: Duck, places: List<Place> = emptyList()) :
            this(duck.id, duck.name, duck.color, duck.isReal, duck.live.seat != null, duck.expressions, duck.moves, places)
        override val json: JSON
            get() = json(
                "id" to id, "name" to name, "color" to color, "isReal" to isReal, "canSit" to canSit,
                "expressions" to expressions, "moves" to moves, "places" to places,
            )
        companion object : Reads<Entry> {
            override fun read(json: JSON): Entry? {
                val id = json["id"].string ?: return null
                return Entry(
                    id, json["name"].string ?: id, json["color"].one() ?: Shell.cream, json["isReal"].bool ?: true, json["canSit"].bool ?: false,
                    json["expressions"].strings ?: emptyList(), json["moves"].list(Move) ?: emptyList(), json["places"].list(Place) ?: emptyList(),
                )
            }
        }
    }
    override val json: JSON
        get() = sparse("ducks" to ducks, "sounds" to sounds, "lights" to lights, "withPosture" to withPosture, "speed" to speed, "liked" to liked)
    fun save() = Vault.defaults.keep(KEY, this)

    /**
     * Without the descriptions, for the watch: it all travels in one message of limited size, together with the key, and
     * one that is too big would leave the watch without its key.
     */
    val light: Catalog get() = copy(ducks = ducks.map { duck -> duck.copy(moves = duck.moves.map { it.copy(about = "", source = "") }) })

    // Everything the flock knows, each name once
    val expressions: List<String> get() = ducks.flatMap { it.expressions }.distinct()
    val moves: List<Move> get() = ducks.flatMap { it.moves }.distinctBy { it.name }
    val places: List<Place> get() = ducks.flatMap { it.places }.distinctBy { it.name }

    /** The duck that is meant: the wanted one, else the one last shown in the app if it `can`, else the first that can. */
    fun duck(wanted: String?, last: String? = Vault.defaults["lastDuck"], can: (Entry) -> Boolean = { true }): Entry? {
        if (wanted != null) return ducks.firstOrNull { it.id == wanted }
        return ducks.firstOrNull { it.id == last && can(it) } ?: ducks.firstOrNull(can)
    }

    companion object : Reads<Catalog> {
        private const val KEY = "catalog"
        override fun read(json: JSON): Catalog? = if (json.fields == null) null else Catalog(
            json["ducks"].list(Entry) ?: emptyList(), json["sounds"].strings ?: emptyList(), json["lights"].strings ?: emptyList(),
            json["withPosture"].strings ?: emptyList(), json["speed"].double ?: Reach.usual.speed, json["liked"].strings,
        )
        fun saved(): Catalog = Vault.defaults.read(KEY, Catalog) ?: Catalog()
        fun clear() { Vault.defaults[KEY] = null }
    }
}
