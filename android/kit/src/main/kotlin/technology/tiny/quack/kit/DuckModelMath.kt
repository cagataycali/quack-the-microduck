package technology.tiny.quack.kit

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A place or a way on the floor. Metres. */
data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(k: Float) = Vec2(x * k, y * k)
    operator fun div(k: Float) = Vec2(x / k, y / k)
    val length: Float get() = sqrt(x * x + y * y)
    fun distance(o: Vec2): Float = (this - o).length

    companion object { val zero = Vec2(0f, 0f) }
}

/** A place or a way in the room, where z is up. */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    constructor(at: Vec2, z: Float) : this(at.x, at.y, z)
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Float) = Vec3(x * k, y * k, z * k)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val length: Float get() = sqrt(this dot this)
    val normalized: Vec3 get() = this * (1 / length)
    fun distance(o: Vec3): Float = (this - o).length

    companion object { val zero = Vec3(0f, 0f, 0f); val up = Vec3(0f, 0f, 1f) }
}

/** A turn in the room. */
data class Quat(val x: Float, val y: Float, val z: Float, val w: Float) {
    operator fun times(o: Quat) = Quat(
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
        w * o.w - x * o.x - y * o.y - z * o.z,
    )
    infix fun dot(o: Quat) = x * o.x + y * o.y + z * o.z + w * o.w
    val length: Float get() = sqrt(this dot this)
    val normalized: Quat get() { val k = 1 / length; return Quat(x * k, y * k, z * k, w * k) }
    fun act(p: Vec3): Vec3 {
        val tx = 2 * (y * p.z - z * p.y)
        val ty = 2 * (z * p.x - x * p.z)
        val tz = 2 * (x * p.y - y * p.x)
        return Vec3(p.x + w * tx + y * tz - z * ty, p.y + w * ty + z * tx - x * tz, p.z + w * tz + x * ty - y * tx)
    }

    companion object {
        val still = Quat(0f, 0f, 0f, 1f)
        /** `axis` has length 1. */
        fun of(angle: Float, axis: Vec3): Quat { val s = sin(angle / 2); return Quat(axis.x * s, axis.y * s, axis.z * s, cos(angle / 2)) }
        /** The shortest turn from one direction to another. Both have length 1 and do not point against each other. */
        fun between(from: Vec3, to: Vec3): Quat { val c = from cross to; return Quat(c.x, c.y, c.z, 1 + (from dot to)).normalized }
        fun slerp(a: Quat, b: Quat, k: Float): Quat {
            val dot = a dot b
            val side = if (dot < 0) -1f else 1f
            val near = abs(dot)
            // Two turns that are almost the same have no plane to go through.
            val (i, j) = if (near > 0.9995f) 1 - k to k else { val angle = acos(near); sin((1 - k) * angle) / sin(angle) to sin(k * angle) / sin(angle) }
            return Quat(a.x * i + b.x * j * side, a.y * i + b.y * j * side, a.z * i + b.z * j * side, a.w * i + b.w * j * side).normalized
        }
    }
}
