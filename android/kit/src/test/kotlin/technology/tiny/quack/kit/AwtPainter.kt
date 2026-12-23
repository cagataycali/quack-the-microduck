package technology.tiny.quack.kit

import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** The demo camera's pictures on a computer. */
internal object AwtPainter : Painter {
    override fun jpeg(wide: Int, tall: Int, draw: (DemoPage) -> Unit): ByteArray {
        val image = BufferedImage(wide, tall, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.composite = AlphaComposite.SrcOver
        draw(Page(g))
        g.dispose()
        val out = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        ImageIO.createImageOutputStream(out).use {
            writer.output = it
            writer.write(null, IIOImage(image, null, null), writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = 0.72f })
        }
        writer.dispose()
        return out.toByteArray()
    }
    private class Page(val g: Graphics2D) : DemoPage {
        private fun path(outline: FloatArray) = Path2D.Float().apply {
            for (n in outline.indices step 2) if (n == 0) moveTo(outline[0], outline[1]) else lineTo(outline[n], outline[n + 1])
            closePath()
        }
        override fun fill(outline: FloatArray, color: Int) { g.paint = Color(color, true); g.fill(path(outline)) }
        override fun fill(outline: FloatArray, light: DemoLight) {
            g.paint = RadialGradientPaint(light.x, light.y, light.radius, light.stops, light.colors.map { Color(it, true) }.toTypedArray())
            g.fill(path(outline))
        }
        override fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, color: Int) {
            g.paint = Color(color, true)
            g.stroke = BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER)
            g.draw(Line2D.Float(x0, y0, x1, y1))
        }
    }
}
