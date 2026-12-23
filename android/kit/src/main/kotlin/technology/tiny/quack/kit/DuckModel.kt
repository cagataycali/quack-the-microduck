package technology.tiny.quack.kit

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The duck's shape, read from `duck.bin`: the same file the dashboard's 3D view uses.
 *
 * The file is "MDK1", the length of a JSON header, the header (bodies, parts and where each mesh starts), and the meshes:
 * positions as fractions of the mesh's box, normals, how open each point is to the light, and triangles.
 * The duck looks along +x, +y is its left and +z is up. Metres.
 */
class DuckModel private constructor(
    val bones: List<Bone>,
    val pieces: List<Piece>,
    /** Joint angles of a duck that stands. */
    val rest: FloatArray,
    /** The outermost points of everything, on their bones: enough to find what touches the floor. */
    internal val hull: List<Hull>,
) {
    /** What a surface is made of. Only `shell` takes the duck's own colour. */
    enum class Finish { shell, painted, metal, glass }
    data class Placement(val position: Vec3, val rotation: Quat) {
        operator fun invoke(p: Vec3): Vec3 = rotation.act(p) + position
    }
    /** A part of the skeleton: it sits at a fixed place on its parent and turns around one axis. */
    class Bone(val parent: Int?, val place: Placement, val joint: Int?, val axis: Vec3)
    /** Everything on one bone with the same finish. Three numbers for each point, one after the other. */
    class Piece(
        val bone: Int,
        val finish: Finish,
        /** Small parts that nobody misses from a distance. */
        val fine: Boolean,
        val positions: FloatArray,
        val normals: FloatArray,
        /** Linear light: the paint, darkened where the light cannot reach. White for the shell. */
        val colors: FloatArray,
        val triangles: IntArray,
    )
    internal class Hull(val bone: Int, val points: FloatArray)
    class Trouble(val kind: Kind) : Exception(if (kind == Kind.notADuck) "This is no model of a duck" else "The duck's model is cut short") {
        enum class Kind { notADuck, cutShort }
    }

    /** How high the root is when the duck stands. */
    internal val standing: Float = root(DuckPose(rest)).position.z

    /** The same duck without its skin, which is large. Enough to move it once the graphics chip has the rest. */
    val bare: DuckModel get() = DuckModel(bones, emptyList(), rest, hull)

    companion object {
        internal const val trunk = 0.12f
        const val beak = 9
        const val head = 8
        internal val beakPivot = Vec3(-0.0013f, 0f, -0.018f)

        private class Body(val parent: Int, val joint: Int, val place: Placement)
        private class Part(val body: Int, val mesh: String, val place: Placement)
        private class Mesh(val offset: Int, val vertices: Int, val triangles: Int, val lo: FloatArray, val span: FloatArray)

        /** Throws [Trouble] when the file is something else or not complete. */
        operator fun invoke(data: ByteArray): DuckModel {
            if (data.size <= 8 || data.decodeToString(0, 4) != "MDK1") throw Trouble(Trouble.Kind.notADuck)
            val raw = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            val length = raw.getInt(4)
            if (length < 0 || length > data.size - 8) throw Trouble(Trouble.Kind.cutShort)
            val h = JSON.parse(data.copyOfRange(8, 8 + length)) ?: throw Trouble(Trouble.Kind.notADuck)

            fun numbers(j: JSON, count: Int) = j.doubles?.takeIf { it.size == count }?.let { all -> FloatArray(count) { all[it].toFloat() } }
            fun place(j: JSON): Placement? {
                val p = numbers(j["p"], 3) ?: return null
                val q = numbers(j["q"], 4) ?: return null
                return Placement(Vec3(p[0], p[1], p[2]), Quat(q[0], q[1], q[2], q[3]).normalized)
            }
            fun <T : Any> all(j: JSON, read: (JSON) -> T?): List<T> = j.array?.map { read(it) ?: throw Trouble(Trouble.Kind.notADuck) } ?: throw Trouble(Trouble.Kind.notADuck)
            val bodies = all(h["bodies"]) { b -> place(b)?.let { Body(b["parent"].int ?: return@all null, b["joint"].int ?: return@all null, it) } }
            val parts = all(h["parts"]) { p -> place(p)?.let { Part(p["body"].int ?: return@all null, p["mesh"].string ?: return@all null, it) } }
            val meshes = h["meshes"].fields?.mapValues { (_, m) ->
                Mesh(m["offset"].int ?: -1, m["vertices"].int ?: 0, m["triangles"].int ?: 0, numbers(m["lo"], 3) ?: FloatArray(0), numbers(m["span"], 3) ?: FloatArray(0))
            }.orEmpty()
            val rest = numbers(h["stand"], 15)
            if (rest == null || h["joints"].array?.size != 15 || bodies.withIndex().any { (i, b) -> b.parent >= i || b.joint >= 15 } ||
                parts.any { it.body !in bodies.indices || it.mesh !in meshes }
            ) throw Trouble(Trouble.Kind.notADuck)

            val bones = bodies.map { Bone(it.parent.takeIf { up -> up >= 0 }, it.place, it.joint.takeIf { j -> j >= 0 }, Vec3.up) }.toMutableList()
            val head = bones.indexOfFirst { it.joint == head }
            if (head < 0) throw Trouble(Trouble.Kind.notADuck)
            // The file has no body for the beak; it hangs on the head and opens downwards.
            val beak = bones.size
            bones += Bone(head, Placement(beakPivot, Quat.still), this.beak, Vec3(0f, 1f, 0f))

            val shapes = meshes.mapValues { Shape(raw, 8 + length, it.value) }
            val made = sortedMapOf<Int, MutableList<Triple<Shape, Look, Placement>>>()
            for (part in parts) {
                val look = Look(part.mesh)
                val jaw = part.mesh.startsWith("jaw")
                val bone = if (jaw) beak else part.body
                val place = if (jaw) part.place.copy(position = part.place.position - beakPivot) else part.place
                made.getOrPut(bone * 100 + look.finish.ordinal * 10 + if (look.fine) 1 else 0) { mutableListOf() } += Triple(shapes.getValue(part.mesh), look, place)
            }
            val pieces = made.map { (key, all) -> joined(key / 100, all) }
            return DuckModel(bones, pieces, rest, pieces.filter { !it.fine }.map { Hull(it.bone, outermost(it.positions)) })
        }

        /** Joins parts into one mesh, so that they move and are drawn together. */
        private fun joined(bone: Int, all: List<Triple<Shape, Look, Placement>>): Piece {
            val points = all.sumOf { it.first.light.size }
            val positions = FloatArray(points * 3)
            val normals = FloatArray(points * 3)
            val colors = FloatArray(points * 3)
            val triangles = IntArray(all.sumOf { it.first.triangles.size })
            var first = 0
            var corner = 0
            for ((shape, look, place) in all) {
                val turn = Rows(place)
                for (i in shape.light.indices) {
                    val at = (first + i) * 3
                    turn.place(shape.positions, i * 3, positions, at)
                    turn.turn(shape.normals, i * 3, normals, at)
                    for (c in 0..2) colors[at + c] = look.paint[c] * shape.light[i]
                }
                for (t in shape.triangles) triangles[corner++] = first + t
                first += shape.light.size
            }
            return Piece(bone, all[0].second.finish, all[0].second.fine, positions, normals, colors, triangles)
        }

        private class Shape(raw: ByteBuffer, start: Int, m: Mesh) {
            val positions: FloatArray
            val normals: FloatArray
            val light: FloatArray
            val triangles: IntArray

            init {
                val n = m.vertices
                val base = start.toLong() + m.offset
                if (m.lo.size != 3 || m.span.size != 3 || n <= 0 || m.triangles <= 0 || m.offset < 0 || base + n * 10L + m.triangles * 6L > raw.capacity()) throw Trouble(Trouble.Kind.cutShort)
                val at = base.toInt()
                fun short(i: Int) = raw.getShort(i).toInt() and 0xFFFF
                positions = FloatArray(n * 3) { m.lo[it % 3] + short(at + it * 2) / 65535f * m.span[it % 3] }
                normals = FloatArray(n * 3) { max(-1f, raw.get(at + n * 6 + it) / 127f) }
                for (i in 0 until n * 3 step 3) {
                    val long = sqrt(normals[i] * normals[i] + normals[i + 1] * normals[i + 1] + normals[i + 2] * normals[i + 2])
                    // A few points of slivers have no direction of their own.
                    if (long > 0.1f) for (c in i..i + 2) normals[c] /= long else { normals[i] = 0f; normals[i + 1] = 0f; normals[i + 2] = 1f }
                }
                light = FloatArray(n) { 0.1f + 0.9f * ((raw.get(at + n * 9 + it).toInt() and 0xFF) / 255f).pow(1.14f) }
                triangles = IntArray(m.triangles * 3) { short(at + n * 10 + it * 2) }
                if (triangles.any { it >= n }) throw Trouble(Trouble.Kind.notADuck)
            }
        }

        /** The points that lie furthest out, seen from many sides. */
        internal fun outermost(points: FloatArray): FloatArray {
            val found = sortedSetOf<Int>()
            for (i in 0 until 90) {
                // Even steps around a ball.
                val z = 1 - (i + 0.5f) / 45
                val r = sqrt(1 - z * z)
                val x = r * cos(i * 2.399963f)
                val y = r * sin(i * 2.399963f)
                var best = 0
                var far = Float.NEGATIVE_INFINITY
                for (p in points.indices step 3) {
                    val out = points[p] * x + points[p + 1] * y + points[p + 2] * z
                    if (out > far) { far = out; best = p }
                }
                found += best
            }
            return found.flatMap { listOf(points[it], points[it + 1], points[it + 2]) }.toFloatArray()
        }
    }

    /** How each printed part looks. The names come from the robot's own parts list. */
    private class Look(mesh: String) {
        val finish: Finish
        val paint: FloatArray
        val fine: Boolean

        init {
            val hue = paints[mesh]
            val bearing = mesh.startsWith("seeed_bearing")
            finish = when { bearing || mesh == "leg" -> Finish.metal; hue == null -> Finish.shell; mesh == "lens" -> Finish.glass; else -> Finish.painted }
            paint = if (finish == Finish.metal) linear(0xABAEB0) else hue?.let(::linear) ?: floatArrayOf(1f, 1f, 1f)
            fine = bearing
        }

        private companion object {
            val paints = mapOf(
                "ankle_left" to 0xFFA000, "ankle_right" to 0xFFA000, "foot_left" to 0xFFA000, "foot_right" to 0xFFA000, "noenoeil" to 0xFFA000,
                "bottom_head_shell" to 0xFF8A0A, "jaw" to 0xFF9910, "soft_mouth_top" to 0xE85F09, "jaw_soft" to 0xFF7B04,
                "lens" to 0x17191A, "face_part" to 0x535559, "m12_lens_holder" to 0x292B2B, "bearing_roll" to 0x292B2B,
                "sole_left" to 0x353939, "sole_right" to 0x353939, "trunk_base" to 0x46474A, "np_f970" to 0x36373A, "xl330" to 0x323539,
                "neck_pitch" to 0x36383D, "speaker" to 0x222528, "yaw2roll" to 0xD4D2CA, "yaw_roll_motion" to 0xD3D2CE, "upper_leg_rigidity_plate" to 0xBDBBB7,
            )
        }
    }
}

/** A colour such as 0xFFA000 as red, green and blue light, which is what light can be added to. */
fun linear(hex: Int): FloatArray = FloatArray(3) {
    val v = (hex shr (16 - it * 8) and 255) / 255f
    if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
}

/** A placement as three rows of numbers, for many points at once and for the graphics chip. */
internal class Rows(place: DuckModel.Placement) {
    private val m = FloatArray(12).also { place.rows(it, 0) }
    fun place(from: FloatArray, i: Int, to: FloatArray, at: Int) {
        turn(from, i, to, at)
        to[at] += m[3]; to[at + 1] += m[7]; to[at + 2] += m[11]
    }
    fun turn(from: FloatArray, i: Int, to: FloatArray, at: Int) {
        val x = from[i]
        val y = from[i + 1]
        val z = from[i + 2]
        to[at] = m[0] * x + m[1] * y + m[2] * z
        to[at + 1] = m[4] * x + m[5] * y + m[6] * z
        to[at + 2] = m[8] * x + m[9] * y + m[10] * z
    }
}
/** Three rows of four: how it turns, and at the end of each row how far it moves. */
fun DuckModel.Placement.rows(to: FloatArray, at: Int) {
    val (x, y, z, w) = rotation
    to[at] = 1 - 2 * (y * y + z * z); to[at + 1] = 2 * (x * y - z * w); to[at + 2] = 2 * (x * z + y * w); to[at + 3] = position.x
    to[at + 4] = 2 * (x * y + z * w); to[at + 5] = 1 - 2 * (x * x + z * z); to[at + 6] = 2 * (y * z - x * w); to[at + 7] = position.y
    to[at + 8] = 2 * (x * z - y * w); to[at + 9] = 2 * (y * z + x * w); to[at + 10] = 1 - 2 * (x * x + y * y); to[at + 11] = position.z
}
