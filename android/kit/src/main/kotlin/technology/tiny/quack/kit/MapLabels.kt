package technology.tiny.quack.kit

import kotlin.math.hypot

private val alive = setOf("person", "cat", "dog", "bird", "horse", "sheep", "cow", "bear", "duck")
val Sighting.isAlive: Boolean get() = label.lowercase() in alive

/** Things of one kind that the camera saw close together, shown as one mark. */
data class SightingGroup(
    /** The newest of them. */
    val newest: Sighting,
    val count: Int,
) {
    val id: String get() = "${newest.label} ${newest.x} ${newest.y}"
    val title: String
        get() {
            val name = if (newest.label == "tv") "TV" else newest.label.titled
            return if (count > 1) "$name ×$count" else name
        }

    companion object {
        /** Joins what would overlap at this zoom. `within` is in metres. */
        fun groups(all: List<Sighting>, within: Double): List<SightingGroup> {
            val found = mutableListOf<SightingGroup>()
            for (one in all.sortedWith(compareByDescending<Sighting> { it.last }.thenByDescending { it.label })) {
                val i = found.indexOfFirst { it.newest.label == one.label && it.newest.spot.distance(one.spot) <= within }
                if (i >= 0) found[i] = found[i].copy(count = found[i].count + 1) else found += SightingGroup(one, 1)
            }
            return found
        }
        /**
         * Which of them have room for a symbol and a name at this zoom. The others stay dots until the map is larger, so a
         * home full of furniture remains a map. People and animals come first, then what was seen last.
         */
        fun clear(groups: List<SightingGroup>, scale: Double, room: Double = 64.0): Set<String> {
            val kept = mutableListOf<SightingGroup>()
            for (one in groups.sortedWith(compareByDescending<SightingGroup> { it.newest.isAlive }.thenByDescending { it.newest.last })) {
                if (kept.none { it.newest.spot.distance(one.newest.spot) * scale < room }) kept += one
            }
            return kept.mapTo(mutableSetOf()) { it.id }
        }
    }
}

/**
 * Puts names beside their marks so that no two overlap. What finds no room stays a mark without a name until the map is
 * larger. Works in points at one zoom, so names do not jump while the map is dragged.
 */
object MapLabels {
    data class Item(
        val id: String,
        val at: MapPoint,
        val size: MapSize,
        /** How far the mark reaches from its point. */
        val radius: Double = 5.0,
        /** Lower comes first and gets the better room. */
        val rank: Int = 0,
    ) {
        internal val mark: MapBox get() = MapBox(at, radius)
        /** Beside, under, over and at the corners, best first. */
        internal val choices: List<MapBox>
            get() {
                val gap = radius + 3; val w = size.width; val h = size.height
                val right = at.x + gap; val left = at.x - gap - w; val middle = at.x - w / 2
                val over = at.y - gap - h; val under = at.y + gap; val level = at.y - h / 2
                return listOf(
                    right to level, left to level, middle to under, middle to over, right - 2 to under - 4, left + 2 to under - 4,
                    right - 2 to over + 4, left + 2 to over + 4,
                ).map { (x, y) -> MapBox(x, y, w, h) }
            }
    }

    /** Where each name goes, by id. Names without room are left out. */
    fun place(items: List<Item>, avoiding: List<MapBox> = emptyList()): Map<String, MapBox> {
        val placed = mutableMapOf<String, MapBox>()
        val taken = avoiding.toMutableList()
        for (item in items.sortedBy { it.rank }) {
            // Covering another mark is worse than standing on the second-best side, but better than no name for a place.
            fun covered(r: MapBox) = items.count { it.id != item.id && it.mark.intersects(r) }
            val best = item.choices.filter { choice -> taken.none { it.intersects(choice) } }.minByOrNull(::covered) ?: continue
            if (item.rank != 0 && covered(best) != 0) continue
            placed[item.id] = best
            taken += best
        }
        return placed
    }
}

/** What lies under a finger. */
sealed interface MapHit {
    data class Place(val place: technology.tiny.quack.kit.Place) : MapHit
    data class Sighting(val group: SightingGroup) : MapHit
    data object Duck : MapHit

    companion object {
        fun find(
            near: MapPoint, camera: MapCamera, view: MapViewport, places: List<technology.tiny.quack.kit.Place>, groups: List<SightingGroup>,
            duck: MapSpot?, reach: Double = 24.0,
        ): MapHit? {
            var best: MapHit? = null
            var least = Double.POSITIVE_INFINITY
            fun offer(hit: MapHit, spot: MapSpot, bonus: Double) {
                val p = camera.point(spot, view)
                val far = hypot(p.x - near.x, p.y - near.y)
                if (far <= reach && far - bonus < least) { best = hit; least = far - bonus }
            }
            // A named place is the likelier target when marks lie on top of each other.
            places.forEach { offer(Place(it), it.spot, 3.0) }
            groups.forEach { offer(Sighting(it), it.newest.spot, 0.0) }
            if (duck != null) offer(Duck, duck, 0.0)
            return best
        }
    }
}
