package technology.tiny.quack.kit

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuckModelMeshTest {
    @Test
    fun packsEveryPartOnce() {
        val duck = DuckModelTest.duck
        val mesh = DuckMesh(duck)
        assertEquals(109_202 * 3, mesh.all)
        assertEquals(duck.pieces.filter { !it.fine }.sumOf { it.triangles.size }, mesh.near)
        assertEquals((mesh.all + mesh.ball) * 4, mesh.corners.limit())
        val count = mesh.points.limit() / DuckMesh.STRIDE
        val corners = mesh.corners.asIntBuffer()
        for (i in 0 until corners.limit()) assertTrue(corners[i] in 0 until count)
        // The first corner of each part finds its own point, bone, finish and colour again.
        var at = 0
        for (piece in duck.pieces.sortedBy { it.fine }) {
            val p = corners[at] * DuckMesh.STRIDE
            val i = piece.triangles[0] * 3
            assertEquals(piece.positions[i], mesh.points.getFloat(p), 0f)
            assertEquals(piece.normals[i + 2], mesh.points.get(p + 14) / 127f, 0.005f)
            val root = (mesh.points.get(p + 17).toInt() and 255) / 255f
            assertTrue(abs(root * root - piece.colors[i + 1]) < 0.005f)
            assertEquals(piece.bone * 4 + piece.finish.ordinal, mesh.points.get(p + 19).toInt() and 255)
            at += piece.triangles.size
        }
    }
    @Test
    fun theBallIsRound() {
        val mesh = DuckMesh(DuckModelTest.duck)
        val corners = mesh.corners.asIntBuffer()
        for (c in mesh.all until mesh.all + mesh.ball) {
            val p = corners[c] * DuckMesh.STRIDE
            assertEquals(1f, Vec3(mesh.points.getFloat(p), mesh.points.getFloat(p + 4), mesh.points.getFloat(p + 8)).length, 1e-5f)
        }
    }
}
