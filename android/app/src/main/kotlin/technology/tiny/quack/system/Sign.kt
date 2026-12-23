package technology.tiny.quack.system

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import java.util.concurrent.ConcurrentHashMap
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.look.color
import technology.tiny.quack.look.symbol

/** The app's symbols as small white pictures, for widgets, tiles and shortcuts, which can only show pictures. Android tints them. */
object Sign {
    private val drawn = ConcurrentHashMap<String, Bitmap>()

    /** `symbol` is a name as in `symbol(…)`. */
    fun bitmap(symbol: String, side: Int = 72): Bitmap = drawn.getOrPut("$symbol $side") {
        val picture = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        draw(symbol, Canvas(picture), 0f, 0f, side.toFloat(), WHITE)
        picture
    }
    // For the launcher, which cuts its own shape out of a picture. Only the middle two thirds are sure to be seen.
    private const val ICON = 324
    /** White on a colour. */
    fun onDisc(symbol: String, color: Int): Bitmap = drawn.getOrPut("$symbol on $color") {
        Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888).also { val canvas = Canvas(it); canvas.drawColor(color); draw(symbol, canvas, ICON * 0.32f, ICON * 0.32f, ICON * 0.36f, WHITE) }
    }
    /** A duck on its own colour. */
    fun portrait(duck: String, shell: Shell): Bitmap = Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888).also { picture ->
        val canvas = Canvas(picture)
        canvas.drawColor(shell.color.copy(alpha = 0.45f).compositeOver(Color.White).toArgb())
        val whole = Portrait.whole(duck, shell)
        val scale = ICON * 0.62f / maxOf(whole.width, whole.height)
        val left = (ICON - whole.width * scale) / 2
        val top = (ICON - whole.height * scale) / 2
        canvas.drawBitmap(whole, null, RectF(left, top, left + whole.width * scale, top + whole.height * scale), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
    fun draw(symbol: String, on: Canvas, x: Float, y: Float, side: Float, color: Int) {
        val image = symbol(symbol)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        on.save()
        on.translate(x, y); on.scale(side / image.viewportWidth, side / image.viewportHeight)
        fun paint(group: VectorGroup) {
            on.save()
            on.translate(group.translationX + group.pivotX, group.translationY + group.pivotY)
            on.rotate(group.rotation); on.scale(group.scaleX, group.scaleY); on.translate(-group.pivotX, -group.pivotY)
            for (node in group) when (node) {
                is VectorGroup -> paint(node)
                is VectorPath -> {
                    val path: Path = PathParser().addPathNodes(node.pathData).toPath().asAndroidPath()
                    if (node.fill != null) { paint.style = Paint.Style.FILL; paint.color = color; paint.alpha = (node.fillAlpha * 255).toInt(); on.drawPath(path, paint) }
                    if (node.stroke != null) {
                        paint.style = Paint.Style.STROKE; paint.strokeWidth = node.strokeLineWidth; paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
                        paint.color = color; paint.alpha = (node.strokeAlpha * 255).toInt(); on.drawPath(path, paint)
                    }
                }
            }
            on.restore()
        }
        paint(image.root)
        on.restore()
    }
    private const val WHITE = 0xFFFFFFFF.toInt()
}
