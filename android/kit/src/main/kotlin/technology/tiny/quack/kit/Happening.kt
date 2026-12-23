package technology.tiny.quack.kit

/** Something about a duck that a person wants to know although Quack is closed. */
data class Happening(val kind: Kind, val duck: String, val title: String, val text: String) {
    enum class Kind { battery, fallen }

    /** What was told already, so that nobody hears twice of the same battery. Kept between two looks. */
    data class Told(val keys: Set<String> = emptySet()) : Writes {
        override val json: JSON get() = JSON.of(keys.sorted())
        fun save() = Vault.defaults.keep(KEY, this)
        companion object : Reads<Told> {
            private const val KEY = "told"
            override fun read(json: JSON): Told = Told(json.strings.orEmpty().toSet())
            fun saved(): Told = Vault.defaults.read(KEY, Told) ?: Told()
            fun clear() { Vault.defaults[KEY] = null }
        }
    }

    companion object {
        /** Percent. The widgets turn red at the same number. */
        const val LOW = 15
        private const val WELL = 25

        /**
         * What is new, and what to remember. A battery has to recover well before it counts again, because a duck that
         * stops walking gains a few percent. One that is offline says nothing, so what is known about it stays.
         */
        fun new(birds: List<Glance.Bird>, told: Told): Pair<List<Happening>, Told> {
            val keys = told.keys.toMutableSet()
            val found = mutableListOf<Happening>()
            for (bird in birds.filter { it.isReal && it.online }) {
                val battery = "${Kind.battery}:${bird.id}"
                val level = bird.battery
                if (level != null && level < LOW && keys.add(battery)) found += Happening(Kind.battery, bird.id, "${bird.name}’s battery is low", "$level percent left. It needs its charger soon.")
                if (level != null && level >= WELL) keys -= battery
                val fallen = "${Kind.fallen}:${bird.id}"
                if (bird.mood == "Fallen") { if (keys.add(fallen)) found += Happening(Kind.fallen, bird.id, "${bird.name} fell over", "Help it up, or use Get up in Care.") } else keys -= fallen
            }
            // Ducks that are gone from the dashboard need no memory.
            return found to Told(keys.filter { key -> birds.any { key.endsWith(":" + it.id) } }.toSet())
        }
    }
}
