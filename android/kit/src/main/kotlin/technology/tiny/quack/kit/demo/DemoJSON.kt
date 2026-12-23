package technology.tiny.quack.kit

import java.util.Locale

/** This object with more or newer fields. */
internal fun JSON.with(vararg more: Pair<String, Any?>): JSON = with(more.toMap())
internal fun JSON.with(more: Map<String, Any?>): JSON = JSON.Obj(fields.orEmpty() + more.mapValues { JSON.of(it.value) })

/** Two spaces for each level, as the dashboard writes a tool's input. */
internal val JSON.pretty: String get() = pretty("")
private fun JSON.pretty(edge: String): String {
    val inner = "$edge  "
    val rows = array.orEmpty()
    val all = fields.orEmpty().toSortedMap()
    return when {
        rows.isNotEmpty() -> rows.joinToString(",\n", "[\n", "\n$edge]") { inner + it.pretty(inner) }
        all.isNotEmpty() -> all.entries.joinToString(",\n", "{\n", "\n$edge}") { inner + JSON.Text(it.key).line + ": " + it.value.pretty(inner) }
        else -> line
    }
}

/** Four decimals, as the dashboard rounds its readings. */
internal fun reading(v: Double): Double = (v * 10_000).rounded() / 10_000
internal fun readings(vararg all: Double): List<Double> = all.map(::reading)

/** A number in words: always with a point, whatever the phone's language is. */
internal fun Double.places(n: Int): String = String.format(Locale.ROOT, "%.${n}f", this)
/** How many letters a person would count, near enough: an emoji is one. */
internal val String.letters: Int get() = codePointCount(0, length)
