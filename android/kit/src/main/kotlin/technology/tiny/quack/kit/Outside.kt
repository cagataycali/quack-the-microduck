package technology.tiny.quack.kit

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * What another app on this phone may ask for, such as Tasker or MacroDroid. Off until the person switches it on. Then
 * another app needs the key, except for Stop, and one more permission before a real duck moves its body.
 */
data class Outside(val on: Boolean = false, val key: String = "", val walks: Boolean = false) : Writes {
    override val json: JSON get() = json("on" to on, "key" to key, "walks" to walks)
    fun save() = Vault.defaults.keep(KEY, this)

    /** Why not, or null. `entry` is the duck that is meant; one this phone does not know counts as a real one. */
    fun refusal(order: Order, key: String?, entry: Catalog.Entry?): String? = when {
        !on -> "Other apps may not give your duck commands. Allow it in Quack under Shortcuts and widgets."
        order.kind == Order.Kind.stop -> null
        !same(key.orEmpty(), this.key) -> "The key is wrong. Copy it from Quack, under Shortcuts and widgets."
        order.stirs && entry?.isReal != false && !walks -> "Other apps may not move ${entry?.name ?: "a real duck"}. Allow it in Quack under Shortcuts and widgets."
        else -> null
    }
    /** Takes as long for a key that is nearly right as for one that is not. */
    private fun same(a: String, b: String): Boolean = b.isNotEmpty() && MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    companion object : Reads<Outside> {
        private const val KEY = "outside"
        // The names other apps use. Tasks that people built depend on them, so they never change.
        const val PREFIX = "technology.tiny.quack.action."
        /** The extra with the key. */
        const val SECRET = "key"
        /** The extra with the package that gets the answer, and one it can send along to know its own question again. */
        const val REPLY = "reply"
        const val ID = "id"
        /** The answer, with the extras `ok`, `text`, `action` and `id`. */
        const val ANSWER = PREFIX + "ANSWER"
        override fun read(json: JSON): Outside = Outside(json["on"].bool ?: false, json["key"].string ?: "", json["walks"].bool ?: false)
        fun saved(): Outside = Vault.defaults.read(KEY, Outside) ?: Outside()
        fun clear() { Vault.defaults[KEY] = null }
        fun newKey(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(12).also(SecureRandom()::nextBytes))

        /**
         * What an intent asks for. `text` gives one of its extras as text, whatever type the other app sent it as.
         * Says in words what is missing, because the person reads it while they build their task.
         */
        fun order(action: String, text: (String) -> String?): Order {
            val name = action.removePrefix(PREFIX)
            val duck = text("duck")?.trim()?.ifEmpty { null }
            fun word(key: String, vararg of: String, usual: String? = null): String {
                val said = text(key)?.trim()?.lowercase().orEmpty().ifEmpty { usual ?: throw QuackError.Refused("$name needs the extra “$key”: ${of.joinToString(", ")}.") }
                return said.takeIf { it in of } ?: throw QuackError.Refused("“$key” is one of ${of.joinToString(", ")}.")
            }
            fun words(key: String, example: String): String = text(key)?.trim()?.ifEmpty { null } ?: throw QuackError.Refused("$name needs the extra “$key”, such as $example.")
            fun number(key: String): Double? = text(key)?.trim()?.ifEmpty { null }?.let { said ->
                said.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() } ?: throw QuackError.Refused("“$key” is a number.")
            }
            fun switch(key: String): Boolean? = when (text(key)?.trim()?.lowercase().orEmpty()) {
                "" -> null
                "true", "on", "1", "yes" -> true
                "false", "off", "0", "no" -> false
                else -> throw QuackError.Refused("“$key” is true or false.")
            }
            return when (name) {
                "STOP" -> Order(Order.Kind.stop, duck)
                "WALK" -> Order(Order.Kind.walk, duck, word("direction", "forward", "backward", "left", "right", usual = "forward"), number("metres"), number("seconds"))
                "TURN" -> Order(Order.Kind.turn, duck, word("direction", "left", "right", "around", usual = "left"), number("degrees"))
                "LOOK" -> Order(Order.Kind.look, duck, word("direction", "up", "down", "left", "right", "ahead"), number("degrees"))
                "SIT" -> Order(Order.Kind.seat, duck, "sit")
                "STAND" -> Order(Order.Kind.seat, duck, "stand")
                "GO" -> Order(Order.Kind.send, duck, words("place", "Kitchen"))
                "EXPRESSION" -> Order.make(ActionEntity(ActionEntity.Kind.express, words("name", "curious")), duck)
                "SOUND" -> Order.make(ActionEntity(ActionEntity.Kind.sound, words("name", "chirp")), duck)
                "MOVE" -> Order.make(ActionEntity(ActionEntity.Kind.move, words("name", "the name of a move")), duck)
                "STEPS" -> Order(Order.Kind.combo, duck, words("steps", "walk forward 2, look left"))
                "LIGHT" -> Order(Order.Kind.light, duck, text("colour").orEmpty().ifEmpty { text("color").orEmpty() }.trim(), number("percent"), on = switch("on") ?: true)
                "TELL" -> Order(Order.Kind.tell, duck, words("message", "Look around and tell me what you see"))
                "SEE" -> Order(Order.Kind.see, duck, text("question").orEmpty().trim())
                "CHECK" -> Order(Order.Kind.check, duck)
                "THINKER" -> Order(Order.Kind.thinker, duck, on = switch("on"))
                "WAKE" -> Order(Order.Kind.wake, duck, on = true)
                "REST" -> Order(Order.Kind.wake, duck, on = false)
                "END_GAME" -> Order(Order.Kind.endGame, duck)
                else -> throw QuackError.Refused("Quack does not know $name.")
            }
        }
        /** Everything [order] knows, for the page that explains it and for the filter in the manifest. */
        val names: List<String> get() = help.map { it.first }
        /** Each with its extras in words. */
        val help = listOf(
            "STOP" to "", "WALK" to "direction: forward, backward, left or right\n(metres) or (seconds): a number", "TURN" to "direction: left, right or around\n(degrees): a number",
            "LOOK" to "direction: up, down, left, right or ahead\n(degrees): a number", "SIT" to "", "STAND" to "", "GO" to "place: a name from the map",
            "EXPRESSION" to "name: such as curious", "SOUND" to "name: such as chirp", "MOVE" to "name: a move of the duck", "STEPS" to "steps: walk forward 2, look left",
            "LIGHT" to "(on): true or false\n(colour), (percent)", "TELL" to "message: anything, as in the chat", "SEE" to "(question): what to look for", "CHECK" to "", "THINKER" to "(on): true or false",
            "WAKE" to "", "REST" to "", "END_GAME" to "",
        )
    }
}
