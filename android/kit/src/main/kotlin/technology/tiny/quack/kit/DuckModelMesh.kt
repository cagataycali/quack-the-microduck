package technology.tiny.quack.kit

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The whole duck as the graphics chip wants it: all its parts in one list of points, each of which knows its bone and its
 * finish, so that a duck takes a single draw call. A ball for the games follows after it.
 *
 * A point is 20 bytes: its place (three floats), its normal (three signed bytes and an empty one), the square root of its
 * colour (three bytes, finer in the dark), and `bone * 4 + finish`.
 */
class DuckMesh(duck: DuckModel) {
    val points: ByteBuffer
    val corners: ByteBuffer
    /** So many corners show a duck without its small parts, and so many all of it. */
    val near: Int
    val all: Int
    val ball: Int

    init {
        val pieces = duck.pieces.sortedBy { it.fine }
        near = pieces.filter { !it.fine }.sumOf { it.triangles.size }
        all = pieces.sumOf { it.triangles.size }
        ball = ROWS * STEPS * 6
        points = buffer((pieces.sumOf { it.positions.size / 3 } + (ROWS + 1) * (STEPS + 1)) * STRIDE)
        corners = buffer((all + ball) * 4)
        var first = 0
        for (piece in pieces) {
            val what = piece.bone * 4 + piece.finish.ordinal
            for (i in piece.positions.indices step 3) {
                point(piece.positions[i], piece.positions[i + 1], piece.positions[i + 2], piece.normals, i, what) { piece.colors[i + it] }
            }
            for (t in piece.triangles) corners.putInt(first + t)
            first += piece.positions.size / 3
        }
        for (row in 0..ROWS) for (step in 0..STEPS) {
            val down = row * PI.toFloat() / ROWS
            val around = step * 2 * PI.toFloat() / STEPS
            val n = floatArrayOf(sin(down) * cos(around), sin(down) * sin(around), cos(down))
            point(n[0], n[1], n[2], n, 0, DuckModel.Finish.shell.ordinal) { 1f }
            if (row < ROWS && step < STEPS) {
                val a = first + row * (STEPS + 1) + step
                val b = a + STEPS + 1
                for (c in intArrayOf(a, b, a + 1, a + 1, b, b + 1)) corners.putInt(c)
            }
        }
        points.flip(); corners.flip()
    }

    private inline fun point(x: Float, y: Float, z: Float, normal: FloatArray, n: Int, what: Int, color: (Int) -> Float) {
        points.putFloat(x).putFloat(y).putFloat(z)
        for (i in 0..2) points.put((normal[n + i] * 127).roundToInt().toByte())
        points.put(0)
        for (i in 0..2) points.put((sqrt(color(i)) * 255).roundToInt().toByte())
        points.put(what.toByte())
    }

    companion object {
        const val STRIDE = 20
        private const val ROWS = 24
        private const val STEPS = 48
        private fun buffer(size: Int): ByteBuffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
    }
}
