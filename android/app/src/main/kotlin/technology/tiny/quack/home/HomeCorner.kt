package technology.tiny.quack.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import technology.tiny.quack.settings.Kept

/** Which of the two pictures is the large one, and where the small one lies. Both are remembered. */
internal object HomePlace {
    var side by Kept("homeSide", HomeSide.twin, { name -> HomeSide.entries.firstOrNull { it.name == name } }, HomeSide::name)
    var corner by Kept("homeCorner", HomeCorner.bottomTrailing, { name -> HomeCorner.entries.firstOrNull { it.name == name } }, HomeCorner::name)
}

internal enum class HomeSide { twin, camera }

/** All measures are in dp, from the top left of the hero. */
internal enum class HomeCorner {
    topLeading, topTrailing, bottomLeading, bottomTrailing;

    val isLeft: Boolean get() = this == topLeading || this == bottomLeading
    val isLow: Boolean get() = this == bottomLeading || this == bottomTrailing
    val next: HomeCorner get() = entries[(ordinal + 1) % entries.size]

    /** `top` is what the bar at the top covers. */
    fun middle(size: DpSize, room: DpSize, top: Float): Offset {
        val w = size.width.value / 2
        val h = size.height.value / 2
        return Offset(if (isLeft) EDGE + w else room.width.value - EDGE - w, if (isLow) room.height.value - EDGE - h else top + 14 + h)
    }

    companion object {
        const val EDGE = 20f

        fun size(room: DpSize, camera: Boolean, seen: Boolean): DpSize {
            // A duck without a camera needs only a word about it.
            if (camera && !seen) return DpSize(104.dp, 78.dp)
            // A little less than on iPad: from 210 on the camera tells more in words than fits here.
            val wide = min(208f, max(112f, room.width.value * 0.29f))
            return if (camera) DpSize(wide.dp, (wide * 0.75f).dp) else DpSize((wide * 0.86f).dp, wide.dp)
        }
        fun nearest(point: Offset, size: DpSize, room: DpSize, top: Float): HomeCorner = entries.minBy { (it.middle(size, room, top) - point).getDistance() }
    }
}
