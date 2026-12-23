package technology.tiny.quack.kit

import java.util.Locale
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.truncate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A loose JSON value, for answers whose shape belongs to the robot and may change with its firmware.
 *
 *     json("name" to "chirp", "on" to true)      JSON.parse(text)?.get("ducks")?.get(0)?.string
 *
 * Asking for something that is not there gives [Null] or null and never fails.
 */
sealed class JSON {
    data object Null : JSON()
    data class Bool(val value: Boolean) : JSON()
    data class Number(val value: Double) : JSON()
    data class Text(val value: String) : JSON()
    data class Arr(val items: List<JSON>) : JSON()
    data class Obj(val entries: Map<String, JSON>) : JSON()

    operator fun get(key: String): JSON = (this as? Obj)?.entries?.get(key) ?: Null
    operator fun get(index: Int): JSON = (this as? Arr)?.items?.getOrNull(index) ?: Null

    val string: String? get() = (this as? Text)?.value
    val double: Double? get() = (this as? Number)?.value
    val int: Int? get() = double?.rounded()?.takeIf { it >= Int.MIN_VALUE && it <= Int.MAX_VALUE }?.toInt()
    /** Telegram's and Bluetooth's ids do not fit into an Int. */
    val long: Long? get() = double?.rounded()?.takeIf { abs(it) < 9e18 }?.toLong()
    val bool: Boolean? get() = (this as? Bool)?.value
    val array: List<JSON>? get() = (this as? Arr)?.items
    /** What Swift calls `object`, which is a word of Kotlin itself. */
    val fields: Map<String, JSON>? get() = (this as? Obj)?.entries
    val isNull: Boolean get() = this === Null
    val orNull: JSON? get() = takeUnless { isNull }

    /** The value as a person would write it. */
    val text: String
        get() = when (this) {
            Null -> "—"
            is Bool -> if (value) "Yes" else "No"
            is Number -> if (value == value.rounded() && abs(value) < 1e9) value.toLong().toString() else String.format(Locale.ROOT, "%.2f", value)
            is Text -> value
            is Arr -> items.joinToString { it.text }
            is Obj -> entries.toSortedMap().entries.joinToString { "${it.key}: ${it.value.text}" }
        }

    /** The value as it goes over the line. */
    val line: String get() = StringBuilder().also(::write).toString()
    final override fun toString(): String = line

    private fun write(to: StringBuilder) {
        when (this) {
            Null -> to.append("null")
            is Bool -> to.append(value)
            // Strict servers tell 1 from 1.0, so a whole number goes out as an integer.
            is Number -> when {
                !value.isFinite() -> to.append("null")
                value == value.rounded() && abs(value) < 1e15 -> to.append(value.toLong())
                else -> to.append(value)
            }
            is Text -> to.append(JsonPrimitive(value).toString())
            is Arr -> {
                to.append('[')
                items.forEachIndexed { i, one -> if (i > 0) to.append(','); one.write(to) }
                to.append(']')
            }
            is Obj -> {
                to.append('{')
                var first = true
                for ((key, one) in entries) {
                    if (first) first = false else to.append(',')
                    to.append(JsonPrimitive(key).toString()).append(':')
                    one.write(to)
                }
                to.append('}')
            }
        }
    }

    companion object : Reads<JSON> {
        override fun read(json: JSON): JSON = json

        /** Null when the text is not JSON at all. */
        fun parse(text: String): JSON? = runCatching { made(Json.parseToJsonElement(text), 0) }.getOrNull()
        fun parse(data: ByteArray): JSON? = parse(data.decodeToString())

        /** Any plain Kotlin value: texts, numbers, lists, maps, enums and everything that [Writes]. */
        fun of(value: Any?): JSON = when (value) {
            null -> Null
            is JSON -> value
            is Writes -> value.json
            is Boolean -> Bool(value)
            is kotlin.Number -> Number(value.toDouble())
            is CharSequence -> Text(value.toString())
            is Enum<*> -> Text(value.name)
            is Map<*, *> -> Obj(value.entries.associate { it.key.toString() to of(it.value) })
            is Iterable<*> -> Arr(value.map(::of))
            is DoubleArray -> Arr(value.map(::Number))
            else -> throw IllegalArgumentException("${value::class} has no JSON")
        }

        private fun made(from: JsonElement, depth: Int): JSON = when (from) {
            is JsonNull -> Null
            is JsonPrimitive -> when {
                from.isString -> Text(from.content)
                from.content == "true" -> Bool(true)
                from.content == "false" -> Bool(false)
                // Python writes NaN and Infinity, which are no JSON. They say as little as null.
                else -> from.content.toDoubleOrNull()?.takeIf { it.isFinite() }?.let(::Number) ?: Null
            }
            // Nothing the dashboard says is that deep, and going on would end the app.
            else -> if (depth > 100) Null else when (from) {
                is JsonArray -> Arr(from.map { made(it, depth + 1) })
                is JsonObject -> Obj(from.mapValues { made(it.value, depth + 1) })
                else -> Null
            }
        }
    }
}

/** `json("yaw" to 30, "on" to true)` */
fun json(vararg entries: Pair<String, Any?>): JSON = JSON.of(mapOf(*entries))

/** The same without the fields that are null, where a missing field means "leave it as it is". */
fun sparse(vararg entries: Pair<String, Any?>): JSON = JSON.of(entries.filter { it.second != null }.toMap())

/**
 * How a type is read from an answer. The companion object of each type does it, so the type's name is enough:
 * `api.get("/api/config", Settings)`. Null means that not even the needed fields are there; everything else that is
 * missing or of another kind gets a usual value, so the app keeps working with what it does understand.
 */
fun interface Reads<T : Any> { fun read(json: JSON): T? }

/** Something that can be sent or kept. [Reads] of the same type understands it again. */
interface Writes { val json: JSON }

fun <T : Any> JSON.read(kind: Reads<T>): T? = kind.read(this)
/** Null when it is no list. What cannot be read is left out. */
fun <T : Any> JSON.list(kind: Reads<T>): List<T>? = array?.mapNotNull(kind::read)
/** All of them or null, where a missing one would tell something wrong. */
fun <T : Any> JSON.every(kind: Reads<T>): List<T>? = array?.map { kind.read(it) ?: return null }
fun <T : Any> JSON.dictionary(kind: Reads<T>): Map<String, T>? =
    fields?.let { all -> buildMap { for ((key, one) in all) kind.read(one)?.let { put(key, it) } } }

/** All of them or null: a list of joints with one left out would mean other joints. */
val JSON.doubles: List<Double>? get() = array?.map { it.double ?: return null }
/** The same where null has a meaning of its own, such as "nothing in reach". */
val JSON.gaps: List<Double?>? get() = array?.map { if (it.isNull) null else it.double ?: return null }
val JSON.strings: List<String>? get() = array?.map { it.string ?: return null }
/** The enum value with this name. */
inline fun <reified E : Enum<E>> JSON.one(): E? = string?.let { name -> enumValues<E>().firstOrNull { it.name == name } }

/** The nearest whole number, away from zero when it lies in the middle. */
fun Double.rounded(): Double { val whole = truncate(this); return if (abs(this - whole) >= 0.5) whole + sign(this) else whole }

/** The nearest whole number that fits. The robot may send any number. */
fun near(value: Double): Int = if (value.isNaN()) 0 else value.rounded().coerceIn(-Int.MAX_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).toInt()
