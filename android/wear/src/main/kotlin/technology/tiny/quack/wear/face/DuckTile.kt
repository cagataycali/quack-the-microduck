package technology.tiny.quack.wear.face

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DeviceParametersBuilders.DeviceParameters
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.ModifiersBuilders.Clickable
import androidx.wear.protolayout.ProtoLayoutScope
import androidx.wear.protolayout.ResourceBuilders.Resources
import androidx.wear.protolayout.TimelineBuilders.Timeline
import androidx.wear.protolayout.layout.basicImage
import androidx.wear.protolayout.layout.box
import androidx.wear.protolayout.layout.column
import androidx.wear.protolayout.layout.imageResource
import androidx.wear.protolayout.layout.inlineImageResource
import androidx.wear.protolayout.layout.spacer
import androidx.wear.protolayout.material3.ButtonColors
import androidx.wear.protolayout.material3.ColorScheme
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.ProgressIndicatorColors
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.circularProgressIndicator
import androidx.wear.protolayout.material3.materialScopeWithResources
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.modifiers.LayoutModifier
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.modifiers.contentDescription
import androidx.wear.protolayout.types.LayoutColor
import androidx.wear.protolayout.types.LayoutString
import androidx.wear.protolayout.types.dp
import androidx.wear.tiles.RequestBuilders.ResourcesRequest
import androidx.wear.tiles.RequestBuilders.TileRequest
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import java.io.ByteArrayOutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.WristFace
import technology.tiny.quack.look.DuckPixels
import technology.tiny.quack.look.QuackColors
import technology.tiny.quack.wear.MainActivity
import technology.tiny.quack.wear.StopActivity

/**
 * One swipe from the watch face: how the duck is, and Stop. Stop opens its own small screen instead of working inside the
 * tile, because a tile may be an old picture by now, and the system decides when it hears of a tap.
 */
class DuckTile : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onTileRequest(request: TileRequest): ListenableFuture<Tile> = later {
        val layout = duckTile(this, request.scope, request.deviceConfiguration, WristFace.of(WristFace.news()))
        Tile.Builder().setTileTimeline(Timeline.fromLayoutElement(layout)).setFreshnessIntervalMillis(20 * 60_000L).build()
    }
    /** Pictures normally travel with the tile. Some watches ask for them once more, and without an answer the duck is missing. */
    override fun onTileResourcesRequest(request: ResourcesRequest): ListenableFuture<Resources> = later {
        val pictures = ProtoLayoutScope()
        duckTile(this, pictures, request.deviceConfiguration, WristFace.of(Glance.saved()))
        Resources.Builder().setVersion(request.version).apply { pictures.collectResources().idToImageMapping.forEach { (id, picture) -> addIdToImageMapping(id, picture) } }.build()
    }
    private fun <T> later(job: suspend () -> T): ListenableFuture<T> = Later<T>().also { later ->
        scope.launch { try { later.complete(job()) } catch (e: Throwable) { later.completeExceptionally(e) } }
    }
    override fun onDestroy() { super.onDestroy(); scope.cancel() }

    private class Later<T> : CompletableFuture<T>(), ListenableFuture<T> {
        override fun addListener(done: Runnable, on: Executor) { whenComplete { _, _ -> on.execute(done) } }
    }
}

fun duckTile(context: Context, scope: ProtoLayoutScope, device: DeviceParameters, face: WristFace): LayoutElement =
    materialScopeWithResources(context, scope, device, allowDynamicTheme = false, defaultColorScheme = colors) {
        val bird = face.bird
        primaryLayout(
            titleSlot = { text(LayoutString(bird?.name ?: "Quack"), color = colorScheme.onSurface) },
            mainSlot = { if (bird == null) unknown(face) else known(face) },
            bottomSlot = {
                textEdgeButton(
                    open(context, StopActivity::class.java, "stop"), LayoutModifier.contentDescription("Stop all ducks"),
                    colors = ButtonColors(containerColor = LayoutColor(QuackColors.dark.stop.toArgb()), labelColor = LayoutColor(Color.White.toArgb())),
                ) { text(LayoutString("STOP")) }
            },
            onClick = open(context, MainActivity::class.java, "open"),
        )
    }

private fun MaterialScope.known(face: WristFace): LayoutElement {
    val level = face.battery
    // Text on a tile grows with the person's setting, but nothing scrolls, so the ring makes room for it.
    val ring = if (deviceConfiguration.screenHeightDp < 210 || deviceConfiguration.fontScale > 1.15f) 48 else 66
    val color = QuackColors.dark.let { if (level == null) it.sub else if (level < 15) it.stop else if (level < 30) it.amber else it.green }.toArgb()
    val words = listOfNotNull(face.mood, level?.let { "$it%" }).joinToString(" · ")
    return column(
        box(
            circularProgressIndicator(
                staticProgress = (level ?: 0) / 100f, size = ring.toFloat().dp, strokeWidth = 5f,
                colors = ProgressIndicatorColors(LayoutColor(color), LayoutColor(QuackColors.dark.line.toArgb()), LayoutColor(color)),
            ),
            duck(face.bird?.color ?: Shell.cream, ring * 0.58f, if (face.dim) 0.45f else 1f),
        ),
        spacer(height = 4f.dp),
        text(LayoutString(words), typography = Typography.LABEL_MEDIUM, color = if (face.needsHelp) colorScheme.onTertiaryContainer else colorScheme.onSurfaceVariant, maxLines = 2),
        modifier = LayoutModifier.contentDescription(face.spoken),
    )
}
private fun MaterialScope.unknown(face: WristFace): LayoutElement = column(
    duck(Shell.cream, 50f, 1f),
    spacer(height = 6f.dp),
    text(LayoutString(face.short), typography = Typography.LABEL_MEDIUM, color = colorScheme.onSurfaceVariant, maxLines = 3),
)
private fun MaterialScope.duck(shell: Shell, wide: Float, strength: Float): LayoutElement {
    val pixels = DuckPixels.head
    val picture = pixels.bitmap(5, shell)
    val faded = if (strength == 1f) picture else Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawBitmap(picture, 0f, 0f, Paint().apply { alpha = (strength * 255).toInt() })
    }
    val png = ByteArrayOutputStream().also { faded.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    return protoLayoutScope.basicImage(imageResource(inlineImage = inlineImageResource(png, picture.width, picture.height)), wide.dp, (wide * pixels.rows / pixels.columns).dp, "duck ${shell.name} $strength")
}
private fun open(context: Context, screen: Class<*>, id: String): Clickable = clickable(ActionBuilders.launchAction(ComponentName(context, screen)), id)

private val colors = QuackColors.dark.let { c ->
    fun Color.tile() = LayoutColor(toArgb())
    ColorScheme(
        primary = c.green.tile(), onPrimary = c.onGreen.tile(), primaryContainer = c.mint.tile(), onPrimaryContainer = c.ink.tile(),
        onTertiaryContainer = c.amberText.tile(), onSurface = c.ink.tile(), onSurfaceVariant = c.sub.tile(), outlineVariant = c.line.tile(), background = Color.Black.tile(),
    )
}
