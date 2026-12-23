package technology.tiny.quack.kit

import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DuckModelTest {
    companion object {
        /** The app's own copy, so the test fails when the file and the reader no longer fit. */
        val file = File("../../ios/Quack/duck.bin")
        val duck by lazy { DuckModel(file.readBytes()) }
        fun live(text: String): Live = Live.read(JSON.parse(text)!!)!!
        fun FloatArray.at(i: Int) = Vec3(this[i * 3], this[i * 3 + 1], this[i * 3 + 2])
        fun changed(pose: DuckPose, change: (FloatArray) -> Unit) = pose.copy(joints = pose.joints.copyOf().also(change))
    }
    private val duck get() = DuckModelTest.duck
    private val standing get() = DuckPose(duck.rest)

    @Test
    fun reads() {
        assertTrue(duck.bones.size == 16 && duck.rest.size == 15)
        assertEquals((0 until 15).toSet(), duck.bones.mapNotNull { it.joint }.toSet())
        assertEquals(109_202, duck.pieces.sumOf { it.triangles.size / 3 })
        // A far duck costs about half.
        assertTrue(duck.pieces.size < 50)
        assertTrue(duck.pieces.filter { !it.fine }.sumOf { it.triangles.size / 3 } < 75_000)
        for (piece in duck.pieces) {
            assertTrue(piece.positions.size == piece.normals.size && piece.positions.size == piece.colors.size)
            assertTrue(piece.triangles.all { it * 3 < piece.positions.size })
            for (i in 0 until piece.normals.size / 3) assertTrue(abs(piece.normals.at(i).length - 1) < 0.01f)
            assertTrue(piece.colors.all { it in 0f..1f })
        }
        assertTrue(duck.pieces.any { it.finish == DuckModel.Finish.shell } && duck.pieces.any { it.finish == DuckModel.Finish.glass })
    }
    @Test
    fun refusesOtherFiles() {
        val data = file.readBytes()
        fun trouble(d: ByteArray) = assertThrows(DuckModel.Trouble::class.java) { DuckModel(d) }.kind
        assertEquals(DuckModel.Trouble.Kind.notADuck, trouble("hello world".toByteArray()))
        assertEquals(DuckModel.Trouble.Kind.notADuck, trouble(ByteArray(0)))
        assertEquals(DuckModel.Trouble.Kind.notADuck, trouble("MDK1".toByteArray() + byteArrayOf(2, 0, 0, 0) + "{}".toByteArray()))
        assertEquals(DuckModel.Trouble.Kind.cutShort, trouble(data.copyOf(1000)))
        assertEquals(DuckModel.Trouble.Kind.cutShort, trouble(data.copyOf(data.size - 10)))
        assertEquals(DuckModel.Trouble.Kind.cutShort, trouble("MDK1".toByteArray() + ByteArray(8) { -1 }))
    }
    /** The lowest and highest point of the duck in the room. */
    private fun extent(pose: DuckPose): ClosedFloatingPointRange<Float> {
        val rows = duck.stand(pose)
        val z = duck.pieces.flatMap { p ->
            val m = p.bone * 12 + 8
            List(p.positions.size / 3) { val at = p.positions.at(it); rows[m] * at.x + rows[m + 1] * at.y + rows[m + 2] * at.z + rows[m + 3] }
        }
        return z.min()..z.max()
    }
    @Test
    fun standsOnTheFloor() {
        val stands = extent(standing)
        assertTrue(abs(stands.start) < 0.002f && stands.endInclusive > 0.2f && stands.endInclusive < 0.3f)
        // Bent knees lift nothing off the floor.
        val bent = changed(standing) { it[2] -= 0.4f; it[3] += 0.8f; it[4] += 0.4f; it[12] += 0.4f; it[13] -= 0.8f; it[14] -= 0.4f }
        assertTrue(abs(extent(bent).start) < 0.006f)
    }
    @Test
    fun heightAndLean() {
        assertTrue(abs(duck.root(standing.copy(height = 0f)).position.z - duck.standing) < 1e-5f)
        assertTrue(abs(extent(standing.copy(height = 0.05f)).start - 0.05f) < 0.003f)
    }
    @Test
    fun fallsOverWithGravity() {
        val live = live("""{"online": true, "safety": {"fallen": true, "gravity": [0, -1, 0]}}""").copy(joints = duck.rest.map { it.toDouble() })
        val pose = DuckPose(live, duck.rest)
        assertTrue(abs(pose.lean.act(Vec3.up).z) < 1e-4f)
        assertTrue(pose.lean.act(Vec3(0f, -1f, 0f)).distance(Vec3(0f, 0f, -1f)) < 1e-4f)
        val lies = extent(pose)
        assertTrue(lies.start > -0.001f && lies.start < 0.02f && lies.endInclusive < 0.2f)
        assertTrue(DuckPose.lean(Vec3.up).act(Vec3.up).distance(Vec3(0f, 0f, -1f)) < 1e-3f)
        assertEquals(Quat.still, DuckPose.lean(Vec3.zero))
    }
    @Test
    fun beakOpensDown() {
        val beak = duck.bones.size - 1
        val open = changed(standing) { it[DuckModel.beak] = 0.5f }
        val shut = duck.frames(duck.rest)[beak]
        val wide = duck.frames(open.joints)[beak]
        val points = duck.pieces.first { it.bone == beak }.positions
        val tip = List(points.size / 3) { points.at(it) }.maxBy { shut(it).x }
        assertTrue(wide(tip).z < shut(tip).z - 0.01f)
    }
    @Test
    fun posesFromTheDashboard() {
        val state = JSON.parse(File("../../ios/Packages/QuackKit/Tests/QuackKitTests/Fixtures/state.json").readBytes())!!
        val pose = DuckPose(Live.read(state["ducks"]["duck"])!!, duck.rest)
        assertTrue(pose.joints.size == 15 && abs(pose.heading - 0.3683f) < 1e-4f && abs(pose.place.x - 0.2401f) < 1e-4f)
        assertNull(pose.height)
        assertArrayEquals(duck.rest, DuckPose(Live(), duck.rest).joints, 0f)
        // Answers nobody expects leave it standing.
        val odd = live("""{"online": true, "joints": [1, 2], "sim_pose": [1, 2], "sim_body": [null, 0, 0, 0, 0], "safety": {"gravity": [1]}}""")
        assertEquals(standing, DuckPose(odd, duck.rest))
    }
    @Test
    fun glidesEvenly() {
        var a = standing
        val glide = DuckGlide(a)
        var last = a.place.x
        val steps = mutableListOf<Float>()
        for (tick in 0 until 60) {
            val time = tick / 60.0
            // Fifteen poses a second of a steady walk.
            if (tick % 4 == 0) { a = a.copy(place = Vec2(time.toFloat() * 0.3f, 0f)); glide.aim(a, time) }
            glide.step(time)
            if (tick > 20) steps += glide.now.place.x - last
            last = glide.now.place.x
        }
        assertTrue("$steps", steps.min() > 0.0035f && steps.max() < 0.0065f)
    }
    @Test
    fun restsAndJumps() {
        val start = standing
        val glide = DuckGlide(start)
        glide.aim(changed(start) { it[3] += 0.0004f }, 1.0)
        assertFalse(glide.moving || glide.step(1.1))
        glide.aim(start.copy(heading = 3f), 2.0); glide.step(3.0)
        glide.aim(start.copy(heading = -3f), 4.0); glide.step(4.03)
        // The short way around, not back through zero.
        assertTrue(abs(glide.now.heading) > 3)
        glide.aim(start.copy(place = Vec2(3f, 0f)), 5.0)
        assertTrue(glide.now.place.x == 3f && glide.step(5.0) && !glide.moving)
    }
    @Test
    fun knowsWhenItIsCalm() {
        var pose = standing
        val glide = DuckGlide(pose)
        var time = 0.0
        fun go(updates: Int, change: (DuckPose) -> DuckPose) = repeat(updates) { time += 1 / 15.0; pose = change(pose); glide.aim(pose, time); glide.step(time + 0.05) }
        go(12) { p -> changed(p) { it[3] += 0.004f } }
        assertTrue(glide.isCalm)
        go(1) { p -> changed(p) { it[3] += 0.1f } }
        assertFalse(glide.isCalm)
        go(3) { it }
        assertFalse(glide.isCalm)
        go(8) { it }
        assertTrue(glide.isCalm)
        go(2) { it.copy(place = it.place + Vec2(0.02f, 0f)) }
        assertFalse(glide.isCalm)
    }
    @Test
    fun standsWhereItsBonesAre() {
        // The numbers for the graphics chip say the same as root and frames.
        val pose = changed(standing) { it[7] = 0.5f }.copy(heading = 0.8f, height = 0.02f)
        val rows = duck.stand(pose, Vec2(0.3f, -0.2f))
        val root = duck.root(pose)
        val point = Vec3(0.01f, 0.02f, 0.03f)
        duck.frames(pose.joints).forEachIndexed { i, frame ->
            val want = root(frame(point)) + Vec3(0.3f, -0.2f, 0f)
            val m = i * 12
            val got = Vec3(
                rows[m] * point.x + rows[m + 1] * point.y + rows[m + 2] * point.z + rows[m + 3], rows[m + 4] * point.x + rows[m + 5] * point.y + rows[m + 6] * point.z + rows[m + 7],
                rows[m + 8] * point.x + rows[m + 9] * point.y + rows[m + 10] * point.z + rows[m + 11],
            )
            assertTrue(got.distance(want) < 1e-5f)
        }
        // Where the iPhone puts the head of a duck in the air that looks aside.
        val air = duck.stand(changed(standing) { it[2] -= 0.4f; it[3] += 0.8f; it[9] += 0.5f; it[7] += 0.4f }.copy(heading = 0.8f, height = 0.04f))
        assertArrayEquals(floatArrayOf(0.36236f, -0.93204f, 0f, 0.0062f, 0.93204f, 0.36236f, 0f, 0.00638f, 0f, 0f, 1f, 0.25519f), air.copyOfRange(96, 108), 2e-5f)
        val bare = duck.bare
        assertTrue(bare.pieces.isEmpty())
        assertSame(duck.rest, bare.rest)
        assertArrayEquals(rows, bare.stand(pose, Vec2(0.3f, -0.2f)), 1e-6f)
    }
    @Test
    fun turnsKeepTheirLength() {
        val a = Quat.of(0.4f, Vec3(1f, 0f, 0f))
        val b = Quat.of(-2.6f, Vec3.up)
        for (k in listOf(0f, 0.3f, 1f)) assertTrue(abs(Quat.slerp(a, b, k).length - 1) < 1e-5f)
        assertTrue(abs(abs(Quat.slerp(a, b, 1f) dot b) - 1) < 1e-5f)
        assertTrue(Quat.of(Math.PI.toFloat() / 2, Vec3.up).act(Vec3(1f, 0f, 0f)).distance(Vec3(0f, 1f, 0f)) < 1e-6f)
        assertEquals(sqrt(3f), Vec3(1f, 1f, 1f).length, 1e-6f)
    }
}
