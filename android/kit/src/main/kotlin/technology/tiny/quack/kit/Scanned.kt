package technology.tiny.quack.kit

/** The last NFC tag that a duck saw, at its head or in its beak. */
data class Scanned(
    val uid: String,
    /** What is written on it. An empty tag and one that cannot be read say nothing. */
    val says: List<String> = emptyList(),
    /** In seconds since 1970. */
    val at: Double = 0.0,
) {
    /** What it says or, without that, its number. `known` has titles for the texts that the robot acts on by itself. */
    fun words(known: Map<String, String> = emptyMap()): String = says.joinToString(", ") { known[it] ?: it }.ifEmpty { uid }

    companion object : Reads<Scanned> {
        override fun read(json: JSON): Scanned? =
            Scanned(json["uid"].string ?: return null, json["records"].array.orEmpty().mapNotNull { it["value"].string }, json["at"].double ?: return null)
    }
}
