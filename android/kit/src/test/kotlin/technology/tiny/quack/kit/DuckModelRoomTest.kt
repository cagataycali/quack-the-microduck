package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuckModelRoomTest {
    private fun closest(all: List<Vec2>): Float = all.indices.flatMap { i -> (i + 1 until all.size).map { all[i].distance(all[it]) } }.minOrNull() ?: Float.POSITIVE_INFINITY

    @Test
    fun spotsKeepApart() {
        assertTrue(DuckRoom.spots(0).size == 1 && DuckRoom.spots(1) == listOf(Vec2.zero))
        for (n in 2..16) {
            val spots = DuckRoom.spots(n)
            assertTrue(spots.size == n && closest(spots) > 0.25f)
            assertTrue(DuckRoom.circle(spots).radius < 1.1f)
        }
    }
    @Test
    fun partsThoseWhoMeet() {
        assertTrue(closest(DuckRoom.parted(listOf(Vec2.zero, Vec2.zero, Vec2(0.05f, 0f), Vec2(1f, 1f)))) > 0.23f)
        // Nobody moves without a reason.
        val calm = listOf(Vec2(0f, 0f), Vec2(0.5f, 0f))
        assertEquals(calm, DuckRoom.parted(calm))
    }
}
