package technology.tiny.quack.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** From where a duck is seen: radians around it and above the floor. */
data class DuckView(val azimuth: Float = -0.58f, val tilt: Float = 0.245f, val zoom: Float = 1f) {
    /** After a finger went this far, in dp. */
    fun turned(x: Float, y: Float) = copy(azimuth = azimuth - x * 0.009f, tilt = (tilt + y * 0.007f).coerceIn(0.03f, 1.45f))
    fun scaled(by: Float) = copy(zoom = (zoom * by).coerceIn(0.6f, 2.4f))
    fun mixed(o: DuckView, k: Float) = DuckView(azimuth + DuckGlide.around(o.azimuth - azimuth) * k, tilt + (o.tilt - tilt) * k, zoom + (o.zoom - zoom) * k)
    /** It has arrived there. */
    fun isNear(o: DuckView) = abs(DuckGlide.around(azimuth - o.azimuth)) + abs(tilt - o.tilt) + abs(zoom - o.zoom) < 0.002f

    companion object {
        val front = DuckView()
        val group = DuckView(-0.5f, 0.5f)
    }
}

/** A camera that looks at `middle` from `eye`, with a view of 30 degrees from top to bottom. */
class DuckCamera(val eye: Vec3, middle: Vec3) {
    private val back = (eye - middle).normalized
    private val side = (-back cross if (abs(back.z) > 0.999f) Vec3(0f, 1f, 0f) else Vec3.up).normalized
    private val up = side cross -back
    private val distance = eye.distance(middle)

    /** What the graphics chip multiplies a place in the room with. Column after column. */
    fun matrix(aspect: Float, to: FloatArray = FloatArray(16)): FloatArray {
        // Close behind the lens and far behind the duck: so near things keep their order even with a coarse depth buffer.
        val near = distance * 0.12f
        val far = distance + 10
        val deep = 1 / (near - far)
        val wide = 1 / (half * aspect)
        val tall = 1 / half
        fun column(i: Int, x: Float, y: Float, z: Float, one: Float) {
            to[i] = x * wide; to[i + 1] = y * tall; to[i + 2] = z * (far + near) * deep + one * 2 * far * near * deep; to[i + 3] = -z
        }
        column(0, side.x, up.x, back.x, 0f)
        column(4, side.y, up.y, back.y, 0f)
        column(8, side.z, up.z, back.z, 0f)
        column(12, -(side dot eye), -(up dot eye), -(back dot eye), 1f)
        return to
    }
    /** Where a point of the room is in a picture of this size, from its left top corner. */
    fun project(point: Vec3, width: Float, height: Float): Vec2 {
        val p = point - eye
        val depth = max(0.01f, -(back dot p)) * half
        return Vec2(width / 2 + (side dot p) / depth * height / 2, height / 2 - (up dot p) / depth * height / 2)
    }

    companion object {
        private const val angle = 15 * PI.toFloat() / 180
        private val half = tan(angle)

        /**
         * Frames a duck in the middle, however wide the view is. `aim` moves the middle, for example towards a ball, and `around`
         * turns with the duck. `headroom` is the part of the height, 0…1, that something else covers at the top.
         */
        fun see(view: DuckView, aspect: Float, aim: Vec2 = Vec2.zero, around: Float = 0f, headroom: Float = 0f): DuckCamera {
            val tight = half * 0.83f
            val away = aim.length
            val across = away * 0.53f
            val r = maxOf(0.675f, (0.113f + across) / (tight * max(0.2f, aspect)), (0.143f + across * sin(view.tilt)) / tight / (1 - headroom)) / view.zoom
            return around(Vec3(0.009f + aim.x * 0.47f, aim.y * 0.47f, 0.136f + r * half * headroom), view.azimuth + around, min(1.45f, view.tilt + min(0.41f, away * 1.6f)), r)
        }
        /** Frames a group on the floor. */
        fun see(group: DuckRoom.Circle, view: DuckView, aspect: Float, headroom: Float = 0f): DuckCamera {
            val wide = atan(half * max(0.2f, aspect))
            val r = max((group.radius + 0.15f) / sin(min(wide, 0.5f)), (group.radius * sin(view.tilt) + 0.2f) / half / (1 - headroom)) / view.zoom
            return around(Vec3(group.middle, 0.12f + r * half * headroom), view.azimuth, view.tilt, r)
        }
        private fun around(middle: Vec3, azimuth: Float, tilt: Float, distance: Float) =
            DuckCamera(middle + Vec3(cos(azimuth) * cos(tilt), sin(azimuth) * cos(tilt), sin(tilt)) * distance, middle)
    }
}

/** Where the light comes from. Every length is 1. */
object DuckSun {
    val sun = Vec3(0.17f, 0.33f, 0.86f).normalized
    val rim = Vec3(-0.32f, -0.28f, 0.42f).normalized

    /** The room as the sun sees it, for the shadows: `reach` metres to each side of `middle`. */
    fun matrix(middle: Vec2, reach: Float, to: FloatArray = FloatArray(16)): FloatArray {
        val side = (-sun cross Vec3.up).normalized
        val up = side cross -sun
        val at = Vec3(middle, 0f)
        // Two metres before and behind the middle are enough for any duck in the air and any floor beside it.
        fun column(i: Int, x: Float, y: Float, z: Float, one: Float) { to[i] = x / reach; to[i + 1] = y / reach; to[i + 2] = -z / 2; to[i + 3] = one }
        column(0, side.x, up.x, sun.x, 0f)
        column(4, side.y, up.y, sun.y, 0f)
        column(8, side.z, up.z, sun.z, 0f)
        column(12, -(side dot at), -(up dot at), -(sun dot at), 1f)
        return to
    }
    /** How far the shadows of a group reach. */
    fun reach(group: DuckRoom.Circle): Float = max(0.3f, group.radius + 0.35f)
}
