package technology.tiny.quack.wear

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import technology.tiny.quack.kit.DemoLight
import technology.tiny.quack.kit.DemoPage
import technology.tiny.quack.kit.Painter

/** Draws the pictures of the demo camera when the watch is alone. With the phone near, the phone draws them. */
internal object WatchPainter : Painter {
    /** Ten pictures a second share one bitmap. Android takes it back when nobody looks at the camera. */
    private var last = WeakReference<Bitmap>(null)

    @Synchronized override fun jpeg(wide: Int, tall: Int, draw: (DemoPage) -> Unit): ByteArray {
        val page = last.get()?.takeIf { it.width == wide && it.height == tall } ?: Bitmap.createBitmap(wide, tall, Bitmap.Config.ARGB_8888).also { last = WeakReference(it) }
        draw(Page(Canvas(page)))
        // As good as the robot's own pictures.
        return ByteArrayOutputStream(32_000).also { page.compress(Bitmap.CompressFormat.JPEG, 72, it) }.toByteArray()
    }

    private class Page(private val canvas: Canvas) : DemoPage {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()

        override fun fill(outline: FloatArray, color: Int) { paint.shader = null; paint.color = color; fill(outline) }
        override fun fill(outline: FloatArray, light: DemoLight) {
            // A shader is mixed with the paint's own opacity.
            paint.color = 0xFF000000.toInt()
            paint.shader = RadialGradient(light.x, light.y, light.radius, light.colors, light.stops, Shader.TileMode.CLAMP)
            fill(outline)
        }
        private fun fill(outline: FloatArray) {
            paint.style = Paint.Style.FILL
            path.rewind()
            for (n in outline.indices step 2) if (n == 0) path.moveTo(outline[0], outline[1]) else path.lineTo(outline[n], outline[n + 1])
            path.close()
            canvas.drawPath(path, paint)
        }
        override fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, color: Int) {
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.color = color
            paint.strokeWidth = width
            canvas.drawLine(x0, y0, x1, y1, paint)
        }
    }
}
