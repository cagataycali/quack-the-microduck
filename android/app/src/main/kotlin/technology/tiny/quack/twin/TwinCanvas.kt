package technology.tiny.quack.twin

import android.graphics.Bitmap
import android.opengl.GLES30.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.math.roundToInt
import technology.tiny.quack.twin.TwinPainter.Companion.make

/** A picture off the screen with smooth edges: for picture files, and for windows of chips that cannot smooth them there. */
internal class TwinCanvas(val width: Int, val height: Int) : AutoCloseable {
    private val rough = make(::glGenFramebuffers)
    private val fine = make(::glGenFramebuffers)
    private val stores = IntArray(2).also { glGenRenderbuffers(2, it, 0) }
    /** The finished picture, for the painter to put on a window. */
    val picture = make(::glGenTextures)

    init {
        glBindFramebuffer(GL_FRAMEBUFFER, rough)
        store(0, GL_COLOR_ATTACHMENT0, GL_SRGB8_ALPHA8); store(1, GL_DEPTH_ATTACHMENT, GL_DEPTH_COMPONENT24)
        val isRough = glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE
        glBindFramebuffer(GL_FRAMEBUFFER, fine)
        glBindTexture(GL_TEXTURE_2D, picture)
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_SRGB8_ALPHA8, width, height)
        TwinStudio.smooth(GL_TEXTURE_2D, GL_NEAREST)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, picture, 0)
        check(isRough && glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "No picture of $width × $height" }
    }
    private fun store(i: Int, place: Int, kind: Int) {
        glBindRenderbuffer(GL_RENDERBUFFER, stores[i])
        glRenderbufferStorageMultisample(GL_RENDERBUFFER, 4, kind, width, height)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, place, GL_RENDERBUFFER, stores[i])
    }

    /** A smaller picture lies in the lower left corner, so that views of all sizes can share one canvas. */
    fun draw(painter: TwinPainter, frame: TwinFrame, wide: Int = width, high: Int = height) {
        painter.draw(frame, rough, wide, high, false)
        glBindFramebuffer(GL_READ_FRAMEBUFFER, rough); glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fine)
        glBlitFramebuffer(0, 0, wide, high, 0, 0, wide, high, GL_COLOR_BUFFER_BIT, GL_NEAREST)
        glInvalidateFramebuffer(GL_READ_FRAMEBUFFER, 1, intArrayOf(GL_COLOR_ATTACHMENT0), 0)
    }
    fun bitmap(): Bitmap {
        glBindFramebuffer(GL_FRAMEBUFFER, fine)
        val bytes = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
        glPixelStorei(GL_PACK_ALIGNMENT, 4)
        glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, bytes)
        val out = IntArray(width * height)
        for (y in 0 until height) for (x in 0 until width) {
            val at = ((height - 1 - y) * width + x) * 4
            val a = bytes.get(at + 3).toInt() and 255
            fun part(i: Int): Int { val v = bytes.get(at + i).toInt() and 255; return if (a == 255) v else if (a == 0) 0 else clear(v, a) }
            out[y * width + x] = (a shl 24) or (part(0) shl 16) or (part(1) shl 8) or part(2)
        }
        return Bitmap.createBitmap(out, width, height, Bitmap.Config.ARGB_8888)
    }
    override fun close() {
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glDeleteFramebuffers(2, intArrayOf(rough, fine), 0); glDeleteRenderbuffers(2, stores, 0); glDeleteTextures(1, intArrayOf(picture), 0)
    }

    companion object {
        /** The chip weighs light by how much it covers and then turns it into a screen colour. A picture file wants the colour itself. */
        internal fun clear(v: Int, alpha: Int): Int {
            val s = v / 255f
            val light = (if (s <= 0.04045f) s / 12.92f else ((s + 0.055f) / 1.055f).pow(2.4f)) / (alpha / 255f)
            return ((if (light <= 0.0031308f) light * 12.92f else 1.055f * minOf(1f, light).pow(1 / 2.4f) - 0.055f) * 255).roundToInt().coerceIn(0, 255)
        }
    }
}
