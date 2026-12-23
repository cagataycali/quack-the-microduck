package technology.tiny.quack.kit

import kotlin.math.abs
import kotlin.math.max
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuckModelViewTest {
    private fun seen(camera: DuckCamera, p: Vec3, w: Float, h: Float): Vec2 {
        val m = camera.matrix(w / h)
        fun row(r: Int) = m[r] * p.x + m[4 + r] * p.y + m[8 + r] * p.z + m[12 + r]
        assertTrue(abs(row(2)) <= row(3))
        return Vec2((row(0) / row(3) + 1) * w / 2, (1 - row(1) / row(3)) * h / 2)
    }
    @Test
    fun theDuckFitsHoweverWideTheViewIs() {
        val duck = DuckModelTest.duck
        val rows = duck.stand(DuckPose(duck.rest))
        val points = duck.pieces.filter { !it.fine }.flatMap { piece ->
            val m = piece.bone * 12
            List(piece.positions.size / 30) { i ->
                val at = i * 30
                val (x, y, z) = piece.positions.slice(at..at + 2)
                Vec3(rows[m] * x + rows[m + 1] * y + rows[m + 2] * z + rows[m + 3], rows[m + 4] * x + rows[m + 5] * y + rows[m + 6] * z + rows[m + 7], rows[m + 8] * x + rows[m + 9] * y + rows[m + 10] * z + rows[m + 11])
            }
        }
        for ((w, h) in listOf(390f to 370f, 100f to 200f, 800f to 300f, 60f to 60f)) for (roof in listOf(0f, 0.3f)) {
            val camera = DuckCamera.see(DuckView.front, w / h, headroom = roof)
            val all = points.map { camera.project(it, w, h) }
            assertTrue("$w $h $roof", all.minOf { it.x } > 0 && all.maxOf { it.x } < w && all.minOf { it.y } > h * roof * 0.95f && all.maxOf { it.y } < h)
        }
    }
    @Test
    fun projectsAsTheChipDraws() {
        val camera = DuckCamera.see(DuckView(1.2f, 0.6f, 1.4f), 0.7f, Vec2(0.3f, 0.1f), 0.4f)
        for (p in listOf(Vec3.zero, Vec3(0.1f, -0.05f, 0.2f), Vec3(-0.2f, 0.1f, 0f))) assertTrue(seen(camera, p, 210f, 300f).distance(camera.project(p, 210f, 300f)) < 0.01f)
    }
    @Test
    fun framesAGroup() {
        val spots = DuckRoom.spots(5)
        val group = DuckRoom.circle(spots)
        val camera = DuckCamera.see(group, DuckView.group, 1.2f)
        for (s in spots) for (z in listOf(0f, 0.27f)) {
            val p = camera.project(Vec3(s, z), 600f, 500f)
            assertTrue(p.x in 0f..600f && p.y in 0f..500f)
        }
        assertTrue(DuckSun.reach(group) >= group.radius && DuckSun.reach(DuckRoom.Circle(Vec2.zero, 0f)) == 0.35f)
    }
    /** What the iPhone's own stage (`DuckStage.see`) says for the same views. */
    @Test
    fun standsWhereTheIphoneStands() {
        fun near(want: Vec3, got: DuckCamera) = assertTrue("${got.eye}", want.distance(got.eye) < 2e-5f)
        near(Vec3(0.55875f, -0.36018f, 0.30032f), DuckCamera.see(DuckView.front, 0.75f))
        near(Vec3(0.2561f, 0.38483f, 0.38584f), DuckCamera.see(DuckView(1.0f, 0.5f, 1.3f), 0.75f))
        near(Vec3(1.09547f, -0.54764f, 0.98264f), DuckCamera.see(DuckView.front, 1f, Vec2(0.35f, 0.12f)))
        near(Vec3(1.11553f, -0.65849f, 0.81443f), DuckCamera.see(DuckRoom.circle(DuckRoom.spots(3)), DuckView.group, 1f))
    }
    @Test
    fun turnsAndStops() {
        val v = DuckView.front.turned(100f, 5000f)
        assertTrue(abs(v.azimuth - (-0.58f - 0.9f)) < 1e-5f && v.tilt == 1.45f)
        assertEquals(0.03f, DuckView.front.turned(0f, -5000f).tilt)
        assertTrue(DuckView.front.scaled(100f).zoom == 2.4f && DuckView.front.scaled(0.001f).zoom == 0.6f)
        // Back to the front the short way, however often it went around.
        val around = DuckView.front.copy(azimuth = DuckView.front.azimuth + 13f)
        var farthest = 0f
        var view = around
        repeat(60) { view = view.mixed(DuckView.front, 0.2f); farthest = max(farthest, abs(view.azimuth - around.azimuth)) }
        assertTrue(view.isNear(DuckView.front) && farthest < 3.2f)
    }
    @Test
    fun theSunSeesTheWholeDuck() {
        val m = DuckSun.matrix(Vec2(0.2f, 0.1f), 0.3f)
        for (p in listOf(Vec3(0.2f, 0.1f, 0f), Vec3(0.28f, 0.02f, 0.28f), Vec3(0.1f, 0.2f, 0f))) for (r in 0..2) assertTrue(abs(m[r] * p.x + m[4 + r] * p.y + m[8 + r] * p.z + m[12 + r]) < 0.98f)
        assertTrue(abs(DuckSun.sun.length - 1) < 1e-6f && abs(DuckSun.rim.length - 1) < 1e-6f)
    }
}
