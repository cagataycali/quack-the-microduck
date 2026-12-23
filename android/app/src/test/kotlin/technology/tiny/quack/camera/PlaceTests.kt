package technology.tiny.quack.camera

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceTests {
    private fun place(aspect: Float, wide: Float, high: Float, room: CameraRoom = CameraRoom()) = CameraPlace.rect(aspect, Size(wide, high), room)

    @Test fun aPictureOfNearlyTheSameShapeFillsTheView() {
        val at = place(4 / 3f, 160f, 110f)
        assertTrue(at.left <= 0 && at.top <= 0 && at.right >= 160 && at.bottom >= 110)
        assertEquals("And keeps its shape", 4 / 3f, at.width / at.height, 0.001f)
    }
    @Test fun inAnUprightPhoneAllOfItStaysVisible() {
        val at = place(4 / 3f, 400f, 900f, CameraRoom(top = 100f, bottom = 400f))
        assertEquals(Rect(0f, 150f, 400f, 450f), at)
    }
    @Test fun controlsAtTheSidesKeepTheirRoom() {
        val at = place(4 / 3f, 900f, 400f, CameraRoom(left = 100f, right = 300f))
        assertEquals("In the middle of what is left", 350f, at.center.x, 0.5f)
        assertTrue(at.left >= 100 && at.right <= 600)
    }
    @Test fun nothingBreaksWithoutRoom() {
        assertEquals(Rect(0f, 0f, 0f, 0f), place(1.3f, 0f, 0f))
        assertTrue(place(1.3f, 100f, 400f, CameraRoom(top = 500f)).width > 0)
    }
}
