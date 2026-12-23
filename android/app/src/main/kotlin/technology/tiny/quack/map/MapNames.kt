package technology.tiny.quack.map

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import kotlin.math.log2
import kotlin.math.pow
import technology.tiny.quack.kit.MapBox
import technology.tiny.quack.kit.MapLabels
import technology.tiny.quack.kit.MapPoint
import technology.tiny.quack.kit.MapSize
import technology.tiny.quack.kit.MapSpot
import technology.tiny.quack.kit.Place
import technology.tiny.quack.kit.SightingGroup
import technology.tiny.quack.kit.rounded
import technology.tiny.quack.kit.spot
import technology.tiny.quack.look.QuackColors
import technology.tiny.quack.look.Rounded

/** Zoom in steps, so that names and groups change now and then and not with every frame. */
internal fun step(scale: Double): Double = 2.0.pow((log2(scale) * 3).rounded() / 3)

/** The names on the map as set lines of text. The measurer remembers them. */
class MapNames(private val letters: TextMeasurer, colors: QuackColors) {
    private val place = TextStyle(colors.ink, 13.sp, FontWeight.Bold, fontFamily = Rounded)
    private val seen = TextStyle(colors.amberText, 11.sp, FontWeight.Medium)
    private fun set(text: String, style: TextStyle) =
        letters.measure(text, style, TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = Constraints(maxWidth = 620))
    fun place(name: String): TextLayoutResult = set(name, place)
    fun seen(title: String): TextLayoutResult = set(title, seen)
}

/** Remembers where names go at one zoom, as boxes from their mark, in dp. Only for the thread that draws. */
class NamePlaces(val letters: MapNames) {
    private data class Key(val step: Double, val places: List<Place>, val groups: List<SightingGroup>)
    private var key: Key? = null
    private var placed: Map<String, MapBox> = emptyMap()
    private var crowd: Triple<Double, List<SightingGroup>, Set<String>>? = null

    /** The sightings that have room for a symbol and a name. */
    fun clear(step: Double, groups: List<SightingGroup>): Set<String> {
        crowd?.let { if (it.first == step && it.second == groups) return it.third }
        return SightingGroup.clear(groups, step).also { crowd = Triple(step, groups, it) }
    }
    fun at(step: Double, scene: MapScene, density: Density): Map<String, MapBox> {
        val key = Key(step, scene.places, scene.groups)
        if (key == this.key) return placed
        fun item(id: String, s: MapSpot, text: TextLayoutResult, room: MapSize, radius: Double, rank: Int) = MapLabels.Item(
            id, MapPoint(s.x * step, -s.y * step), MapSize(text.size.width / density.density + room.width, text.size.height / density.density + room.height), radius, rank,
        )
        val clear = clear(step, scene.groups)
        val items = scene.places.map { item(place(it), it.spot, letters.place(it.name), MapSize(18.0, 6.0), 7.0, 0) } +
            scene.groups.filter { it.id in clear }.map { item(seen(it), it.newest.spot, letters.seen(it.title), MapSize(0.0, 0.0), 10.0, 1) }
        val marks = items.associate { it.id to it.at }
        placed = MapLabels.place(items).mapValues { (id, box) -> marks.getValue(id).let { box.moved(-it.x, -it.y) } }
        this.key = key
        return placed
    }
    companion object {
        fun place(place: Place) = "place " + place.id
        fun seen(group: SightingGroup) = "seen " + group.id
    }
}
