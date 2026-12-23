package technology.tiny.quack.kit

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Where a point is, seen from the camera, in metres. */
internal class DemoView(val ahead: Double, val left: Double, val up: Double) {
    /** 0…1 across and down the picture. Only for points ahead of the camera. */
    val x: Double get() = 0.5 - left / ahead / DemoEye.TANGENT / DemoEye.ASPECT / 2
    val y: Double get() = 0.5 - up / ahead / DemoEye.TANGENT / 2
    val inside: Boolean get() = x in 0.0..1.0 && y in 0.0..1.0
}
/** A round thing in the picture. */
internal class DemoDisc(val x: Double, val y: Double, val r: Double)

/** The duck's camera as geometry: where a point of the room lands in its picture. */
internal class DemoEye(x: Double, y: Double, yaw: Double, down: Double = 0.0, tilt: Double = 0.0, lens: Double = DemoDuck.LENS) {
    val x = x + 0.05 * cos(yaw)
    val y = y + 0.05 * sin(yaw)
    val z = lens
    private val ahead = doubleArrayOf(cos(down) * cos(yaw), cos(down) * sin(yaw), -sin(down))
    private val left: DoubleArray
    private val up: DoubleArray

    init {
        val l = doubleArrayOf(-sin(yaw), cos(yaw), 0.0)
        val u = doubleArrayOf(sin(down) * cos(yaw), sin(down) * sin(yaw), cos(down))
        left = DoubleArray(3) { cos(tilt) * l[it] + sin(tilt) * u[it] }
        up = DoubleArray(3) { cos(tilt) * u[it] - sin(tilt) * l[it] }
    }

    fun see(px: Double, py: Double, pz: Double): DemoView {
        val dx = px - x
        val dy = py - y
        val dz = pz - z
        return DemoView(dx * ahead[0] + dy * ahead[1] + dz * ahead[2], dx * left[0] + dy * left[1] + dz * left[2], dx * up[0] + dy * up[1] + dz * up[2])
    }
    fun spot(at: DemoSpot, z: Double, size: Double): DemoDisc? {
        val p = see(at.x, at.y, z)
        return if (p.ahead > 0.05 && p.inside) DemoDisc(p.x, p.y, size / p.ahead / TANGENT / ASPECT / 2) else null
    }

    companion object {
        val TANGENT = tan(65.0 / 2 * PI / 180)
        const val ASPECT = 4.0 / 3

        fun of(duck: DemoDuck) = DemoEye(
            duck.x, duck.y, duck.yaw + duck.head.look + duck.spin, duck.head.nod + duck.head.neck * 0.5 + duck.lean, duck.head.tilt,
            // Its steps show in the picture, a little.
            DemoDuck.LENS - 0.09 * duck.seat - 0.03 * duck.crouch + duck.hop + if (duck.isWalking) 0.004 * sin(duck.phase * 2) else 0.0,
        )
    }
}
