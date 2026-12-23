package technology.tiny.quack.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Backpack
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Chair
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.EmojiPeople
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.Microwave
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.PedalBike
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Skateboarding
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Surfing
import androidx.compose.material.icons.rounded.TableRestaurant
import androidx.compose.material.icons.rounded.Toys
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wash
import androidx.compose.material.icons.rounded.Wc
import androidx.compose.material.icons.rounded.Weekend
import androidx.compose.material.icons.rounded.WineBar
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import technology.tiny.quack.kit.Grid
import technology.tiny.quack.kit.MapPen
import technology.tiny.quack.kit.MapPicture
import technology.tiny.quack.kit.MapPoint
import technology.tiny.quack.kit.MapTrace
import technology.tiny.quack.look.QuackColors
import technology.tiny.quack.look.symbol

/** Map pictures that are drawn already. A grid is drawn once, away from the main thread, and shared by every view of it. */
object MapPictures {
    // The newest map and the one before it, while the change shows. Each may take sixteen megabytes.
    private const val KEPT = 2
    private val ready = LinkedHashMap<MapPicture.Key, MapPicture<ImageBitmap>>()
    /** One at a time: two views of the same map ask at the same moment, and the second then finds it ready. */
    private val brush = Mutex()

    /** Null while there is nothing on the map, or no memory for it. */
    suspend fun draw(grid: Grid, key: MapPicture.Key): MapPicture<ImageBitmap>? = brush.withLock {
        ready[key]?.let { return@withLock it }
        val colors = if (key.dark) QuackColors.dark else QuackColors.light
        val picture = withContext(Dispatchers.Default) {
            try { MapPicture.draw(grid) { paint(it, MapColor.floor(colors), MapColor.wall(colors)) } } catch (_: OutOfMemoryError) { null }
        } ?: return@withLock null
        ready[key] = picture
        while (ready.size > KEPT) ready.remove(ready.keys.first())
        picture
    }

    private fun paint(sheet: MapPicture.Sheet, floor: Color, wall: Color): ImageBitmap {
        val image = Bitmap.createBitmap(sheet.width, sheet.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        ink.color = floor.toArgb()
        // The edge of what it knows is soft: there is more behind it.
        ink.setShadowLayer((sheet.cell * 1.4).toFloat(), 0f, 0f, floor.toArgb())
        canvas.drawPath(path(sheet.floor), ink)
        ink.clearShadowLayer()
        ink.color = wall.toArgb()
        canvas.drawPath(path(sheet.walls), ink)
        // Smaller copies for looking from afar, and into the graphics memory now instead of in the first frame that shows it.
        image.setHasMipMap(true)
        image.prepareToDraw()
        return image.asImageBitmap()
    }
    private fun path(loops: List<List<MapPoint>>): Path {
        val path = Path().apply { fillType = Path.FillType.EVEN_ODD }
        MapTrace.path(loops, object : MapPen {
            override fun move(x: Double, y: Double) = path.moveTo(x.toFloat(), y.toFloat())
            override fun curve(controlX: Double, controlY: Double, x: Double, y: Double) = path.quadTo(controlX.toFloat(), controlY.toFloat(), x.toFloat(), y.toFloat())
            override fun close() = path.close()
        })
        return path
    }
}

object MapColor {
    fun floor(c: QuackColors): Color = lerp(c.mint, c.green, 0.1f)
    fun wall(c: QuackColors): Color = lerp(c.ink, c.green, 0.22f)
}

/** A sign for what the detector calls a thing. Anything it learns later gets the plain mark. */
object SightingIcon {
    fun sign(label: String): ImageVector = with(Icons.Rounded) {
        when (label.lowercase()) {
            "person" -> EmojiPeople
            "bird", "duck" -> symbol("bird.fill")
            "cat", "dog", "horse", "sheep", "cow", "bear" -> Pets
            "chair" -> Chair
            "couch" -> Weekend
            "bed" -> Bed
            "dining table" -> TableRestaurant
            "toilet" -> Wc
            "tv" -> Tv
            "laptop" -> Laptop
            "keyboard" -> Keyboard
            "mouse" -> Mouse
            "cell phone" -> Smartphone
            "remote" -> SettingsRemote
            "book" -> Icons.AutoMirrored.Rounded.MenuBook
            "clock" -> Schedule
            "potted plant", "vase" -> LocalFlorist
            "cup" -> LocalCafe
            "wine glass" -> WineBar
            "bottle" -> LocalDrink
            "fork", "knife", "spoon" -> Restaurant
            "oven", "microwave" -> Microwave
            "refrigerator" -> Kitchen
            "sink" -> Wash
            "backpack" -> Backpack
            "handbag" -> ShoppingBag
            "suitcase" -> Luggage
            "umbrella" -> Umbrella
            "sports ball" -> SportsSoccer
            "skateboard" -> Skateboarding
            "surfboard" -> Surfing
            "bicycle" -> PedalBike
            "car" -> DirectionsCar
            "bus" -> DirectionsBus
            "truck" -> LocalShipping
            "teddy bear" -> Toys
            "scissors" -> ContentCut
            "cake" -> Cake
            "carrot" -> Eco
            else -> Visibility
        }
    }
}
