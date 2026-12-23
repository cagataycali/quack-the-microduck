package technology.tiny.quack.kit

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A point on the duck's floor map, in metres. x to the right, y up. */
data class MapSpot(val x: Double, val y: Double) {
    fun distance(to: MapSpot): Double = hypot(x - to.x, y - to.y)
}
val Pose.spot: MapSpot get() = MapSpot(x, y)
val Place.spot: MapSpot get() = MapSpot(x, y)
val Sighting.spot: MapSpot get() = MapSpot(x, y)

/** A point, a size and a box on the screen. y grows downward, and one unit is a dp, so nothing here knows the screen's density. */
data class MapPoint(val x: Double, val y: Double)
data class MapSize(val width: Double, val height: Double)
data class MapBox(val x: Double, val y: Double, val width: Double, val height: Double) {
    /** Around a point, as far as `radius` to each side. */
    constructor(around: MapPoint, radius: Double) : this(around.x - radius, around.y - radius, radius * 2, radius * 2)
    val right: Double get() = x + width
    val bottom: Double get() = y + height
    val midX: Double get() = x + width / 2
    val midY: Double get() = y + height / 2
    /** Boxes that only touch do not count. */
    fun intersects(other: MapBox): Boolean = x < other.right && other.x < right && y < other.bottom && other.y < bottom
    fun moved(dx: Double, dy: Double): MapBox = copy(x = x + dx, y = y + dy)
}

/** A rectangle on the floor, in metres. */
data class MapArea(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double) {
    constructor(around: MapSpot, radius: Double) : this(around.x - radius, around.y - radius, around.x + radius, around.y + radius)
    val width: Double get() = maxX - minX
    val height: Double get() = maxY - minY
    val centre: MapSpot get() = MapSpot((minX + maxX) / 2, (minY + maxY) / 2)
    fun including(spot: MapSpot, margin: Double = 0.0): MapArea =
        MapArea(min(minX, spot.x - margin), min(minY, spot.y - margin), max(maxX, spot.x + margin), max(maxY, spot.y + margin))
    fun contains(spot: MapSpot): Boolean = spot.x in minX..maxX && spot.y in minY..maxY
}
/** The seen part of the map in metres. */
val Grid.area: MapArea
    get() {
        val (cols, rows) = seenArea
        return MapArea(origin[0] + cols.first * res, origin[1] + rows.first * res, origin[0] + (cols.last + 1) * res, origin[1] + (rows.last + 1) * res)
    }
fun Grid.kind(at: MapSpot): Grid.Cell { val c = cell(at.x, at.y); return cell(c.col, c.row) }

/** The part of the screen the map is drawn on, and how much of its edges is covered by bars, buttons and cards. */
data class MapViewport(val size: MapSize, val top: Double = 0.0, val bottom: Double = 0.0, val leading: Double = 0.0, val trailing: Double = 0.0) {
    val clear: MapSize get() = MapSize(max(1.0, size.width - leading - trailing), max(1.0, size.height - top - bottom))
    /** The middle of what is not covered. */
    val centre: MapPoint get() = MapPoint(leading + clear.width / 2, top + clear.height / 2)
    val bounds: MapBox get() = MapBox(0.0, 0.0, size.width, size.height)
}

/** Where the map is looked at from: the spot in the middle and how many points a metre takes. */
class MapCamera(val x: Double = 0.0, val y: Double = 0.0, scale: Double = 80.0) {
    val scale: Double = scale.coerceIn(scales)

    fun point(spot: MapSpot, view: MapViewport): MapPoint {
        val centre = view.centre
        return MapPoint(centre.x + (spot.x - x) * scale, centre.y - (spot.y - y) * scale)
    }
    fun spot(at: MapPoint, view: MapViewport): MapSpot {
        val centre = view.centre
        return MapSpot(x + (at.x - centre.x) / scale, y - (at.y - centre.y) / scale)
    }
    fun rect(area: MapArea, view: MapViewport): MapBox {
        val corner = point(MapSpot(area.minX, area.maxY), view)
        return MapBox(corner.x, corner.y, area.width * scale, area.height * scale)
    }

    /** The map follows a finger that moved this far. */
    fun moved(dx: Double, dy: Double): MapCamera = MapCamera(x - dx / scale, y + dy / scale, scale)
    /** Zooms so that the spot under `around` stays under it. */
    fun zoomed(by: Double, around: MapPoint, view: MapViewport): MapCamera {
        val held = spot(around, view)
        val centre = view.centre
        val next = (scale * by).coerceIn(scales)
        return MapCamera(held.x - (around.x - centre.x) / next, held.y + (around.y - centre.y) / next, next)
    }
    fun centred(on: MapSpot): MapCamera = MapCamera(on.x, on.y, scale)
    /** Keeps the middle of the screen over the map, so it cannot get lost. */
    fun kept(over: MapArea): MapCamera = MapCamera(min(max(x, over.minX), over.maxX), min(max(y, over.minY), over.maxY), scale)

    data class Ruler(val metres: Double, val points: Double)
    /** A round length that fits in `width` points, for the scale bar. */
    fun ruler(within: Double): Ruler {
        val metres = rulers.firstOrNull { it * scale <= within } ?: rulers.last()
        return Ruler(metres, metres * scale)
    }
    /** The spacing of the lines behind the map: about a finger's width or more apart. */
    val lines: Double get() = spacings.firstOrNull { it * scale >= 38 } ?: 20.0
    /** False so far out that a step is lost in rounding, where counting the lines would never end. */
    val isNear: Boolean get() = abs(x) < 1e5 && abs(y) < 1e5

    override fun equals(other: Any?): Boolean = other is MapCamera && x == other.x && y == other.y && scale == other.scale
    override fun hashCode(): Int = (x.hashCode() * 31 + y.hashCode()) * 31 + scale.hashCode()
    override fun toString(): String = "MapCamera($x, $y, $scale)"

    companion object {
        /** A whole house on a phone, and a single tile filling it. */
        val scales = 6.0..900.0
        private val rulers = listOf(20.0, 10.0, 5.0, 2.0, 1.0, 0.5, 0.2, 0.1, 0.05, 0.02)
        private val spacings = listOf(0.1, 0.25, 0.5, 1.0, 2.0, 5.0, 10.0)
        /** Shows all of an area, but no closer than `closest` points a metre. */
        fun fitting(area: MapArea, view: MapViewport, closest: Double = 160.0): MapCamera {
            val scale = min(view.clear.width / max(area.width, 0.1), view.clear.height / max(area.height, 0.1))
            return MapCamera(area.centre.x, area.centre.y, min(scale, closest))
        }
    }
}
