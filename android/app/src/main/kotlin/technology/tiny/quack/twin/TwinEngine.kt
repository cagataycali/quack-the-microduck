package technology.tiny.quack.twin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30.*
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import technology.tiny.quack.BuildConfig

/**
 * Draws every 3D duck of the app, on one thread and in one graphics context, so there is one mesh in memory however many
 * views show a duck. Views hand it finished [TwinFrame]s and never wait for it. What the chip holds is made when the first
 * picture is needed, and again when Android takes it away; it is let go a little after the last view has closed.
 */
internal class TwinEngine private constructor(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val hand: Handler by lazy { Handler(HandlerThread("twin", Process.THREAD_PRIORITY_DISPLAY).apply { start() }.looper) }

    // Everything below belongs to the drawing thread, except what is marked.
    private var display: EGLDisplay = EGL_NO_DISPLAY
    private var context: EGLContext = EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var speck: EGLSurface = EGL_NO_SURFACE
    private var painter: TwinPainter? = null
    private var linear = false
    /** The window smooths edges by itself. Otherwise pictures take the way over [canvas]. */
    private var smooth = false
    private var canvas: TwinCanvas? = null
    private val views = mutableSetOf<Screen>()
    private var fresh = 0

    /** Any thread. What one picture costs the chip in milliseconds, evened out. */
    @Volatile var cost = 0f; private set
    /** Any thread. Until then no new picture: a slow chip also has to draw the rest of the app. */
    @Volatile private var rest = 0L
    /** For tests: a chip that needs so many milliseconds more for each picture. Below zero it does not work at all. */
    @Volatile var drag = 0L
    /** Any thread, and views read it. There is no 3D on this phone. */
    var isBroken by mutableStateOf(false); private set
    private var tries = 0

    /** One view's place to draw into. Called from the app's thread. */
    inner class Screen(texture: SurfaceTexture, private val again: () -> Unit, private val drawn: () -> Unit) {
        private val next = AtomicReference<TwinFrame?>()
        @Volatile private var drawing = false
        /** Somebody can see it. Without any such view the chip is freed after a while. */
        @Volatile var seen = true
        private val window = Surface(texture)
        private var surface: EGLSurface = EGL_NO_SURFACE

        /** The last picture is done, and the chip has had its rest. */
        val ready: Boolean get() = next.get() == null && !drawing && SystemClock.uptimeMillis() >= rest

        fun draw(frame: TwinFrame) { if (next.getAndSet(frame) == null) hand.post(::work) }
        /** `after` runs when nothing uses the texture any more. */
        fun close(after: () -> Unit) {
            next.set(null)
            hand.post { release(); window.release(); views -= this; after(); settle() }
        }
        private fun work() {
            val frame = next.get() ?: return
            drawing = true
            next.set(null)
            views += this
            if (paint(frame)) main.post(drawn)
            drawing = false
        }
        private fun paint(frame: TwinFrame): Boolean {
            if (!open()) {
                // Android may just be busy taking the chip from another app.
                if (!isBroken) main.postDelayed(again, 500)
                return false
            }
            if (surface == EGL_NO_SURFACE) {
                surface = eglCreateWindowSurface(display, config, window, if (linear) SCREEN_COLORS else intArrayOf(EGL_NONE), 0) ?: EGL_NO_SURFACE
                if (surface == EGL_NO_SURFACE) { eglGetError(); return false }
            }
            if (!eglMakeCurrent(display, surface, surface, context)) return failed()
            val size = IntArray(2)
            eglQuerySurface(display, surface, EGL_WIDTH, size, 0); eglQuerySurface(display, surface, EGL_HEIGHT, size, 1)
            if (size[0] < 1 || size[1] < 1) return false
            timed {
                onto(frame, size[0], size[1])
                val done = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
                val shown = eglSwapBuffers(display, surface)
                // Waiting here holds up nobody: this thread only draws.
                if (shown) glClientWaitSync(done, GL_SYNC_FLUSH_COMMANDS_BIT, 1_000_000_000)
                glDeleteSync(done)
                if (!shown) return failed()
            }
            settle()
            return true
        }
        private fun failed(): Boolean {
            val why = eglGetError()
            if (why == EGL_CONTEXT_LOST || why == EGL_BAD_CONTEXT || why == EGL_BAD_DISPLAY) lose() else release()
            main.post(again)
            return false
        }
        fun release() {
            if (surface == EGL_NO_SURFACE) return
            eglMakeCurrent(display, speck, speck, context)
            eglDestroySurface(display, surface)
            surface = EGL_NO_SURFACE
        }
        fun repeat() { main.post(again) }
    }

    private fun onto(frame: TwinFrame, width: Int, height: Int) {
        val painter = painter!!
        if (smooth) return painter.draw(frame, 0, width, height, !linear)
        val old = canvas
        val large = if (old != null && old.width >= width && old.height >= height) old else {
            old?.close()
            canvas = null
            // Raw edges are better than no duck, should the chip have no room for it.
            val new = runCatching { TwinCanvas(maxOf(width, old?.width ?: 0), maxOf(height, old?.height ?: 0)) }.getOrNull()
            if (new == null) { smooth = true; return painter.draw(frame, 0, width, height, !linear) }
            canvas = new
            new
        }
        large.draw(painter, frame, width, height)
        painter.show(large.picture, width, height, !linear)
    }

    /** How long pictures take says how often there may be one: a slow chip gets a rest of its own length and more. */
    private inline fun timed(draw: () -> Unit) {
        val began = SystemClock.elapsedRealtimeNanos()
        draw()
        if (drag > 0) SystemClock.sleep(drag)
        val took = (SystemClock.elapsedRealtimeNanos() - began) / 1e6f
        // The first pictures also pay for making the shaders ready.
        if (fresh < 3) { fresh++; return }
        cost += (took - cost) * 0.2f
        rest = SystemClock.uptimeMillis() + (maxOf(0f, cost - QUICK) * 1.5f).toLong().coerceAtMost(1000)
    }

    // MARK: The chip

    /** Makes everything ready that is not. False when this phone cannot do it. */
    private fun open(): Boolean {
        if (painter != null) return true
        if (isBroken) return false
        try {
            check(drag >= 0) { "Only a test" }
            display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            check(eglInitialize(display, version, 0, version, 1)) { "No EGL" }
            config = listOf(4 to 24, 4 to 16, 2 to 24, 0 to 24, 0 to 16).firstNotNullOfOrNull { (samples, depth) -> choose(samples, depth) }
            check(config != null) { "No fitting surface" }
            context = eglCreateContext(display, config, EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0) ?: EGL_NO_CONTEXT
            check(context != EGL_NO_CONTEXT) { "No OpenGL ES 3" }
            speck = eglCreatePbufferSurface(display, config, intArrayOf(EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE), 0)
            check(eglMakeCurrent(display, speck, speck, context)) { "No drawing surface" }
            smooth = IntArray(1).let { eglGetConfigAttrib(display, config, EGL_SAMPLES, it, 0); it[0] > 1 }
            linear = eglQueryString(display, EGL_EXTENSIONS).orEmpty().contains("EGL_KHR_gl_colorspace")
            painter = TwinPainter(app.assets, DuckMeshes.take(app))
            fresh = 0; tries = 0
            if (BuildConfig.DEBUG) Log.i("QUACK-FPS", "${glGetString(GL_RENDERER)}, ${if (linear) "light" else "screen colours"}, ${if (smooth) "smooth window" else "canvas"}")
        } catch (e: Exception) {
            Log.w("Quack", "No 3D: ${e.message ?: e}")
            lose()
            if (++tries >= 3) isBroken = true
            return false
        }
        return true
    }
    private fun choose(samples: Int, depth: Int): EGLConfig? {
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val want = intArrayOf(
            EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL_SURFACE_TYPE, EGL_WINDOW_BIT or EGL_PBUFFER_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8,
            EGL_ALPHA_SIZE, 8, EGL_DEPTH_SIZE, depth, EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL_SAMPLES, samples, EGL_NONE,
        )
        return if (eglChooseConfig(display, want, 0, found, 0, 1, count, 0) && count[0] > 0) found[0] else null
    }
    /** Lets everything on the chip go. The next picture makes it again. */
    private fun lose() {
        views.forEach { it.release() }
        painter = null; canvas = null
        if (display != EGL_NO_DISPLAY) {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
            if (speck != EGL_NO_SURFACE) eglDestroySurface(display, speck)
            // With the context go its meshes, pictures and shaders.
            if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context)
            eglReleaseThread()
        }
        speck = EGL_NO_SURFACE; context = EGL_NO_CONTEXT; config = null
    }
    private val idle = Runnable { if (painter != null && views.none { it.seen }) lose() }
    private fun settle() { hand.removeCallbacks(idle); hand.postDelayed(idle, IDLE) }
    /** A view was hidden or closed. Any thread. */
    fun quiet() { hand.post(::settle) }
    /** For tests: what happens when Android takes the graphics context away. */
    fun shake() { hand.post { lose(); views.forEach { it.repeat() } } }

    // MARK: Pictures

    /** A picture off the screen, with a clear background when the frame is `bare`. Null when this phone cannot draw it. */
    suspend fun picture(frame: TwinFrame, width: Int, height: Int): Bitmap? = suspendCancellableCoroutine { waits ->
        hand.post {
            val picture = if (waits.isActive && open() && eglMakeCurrent(display, speck, speck, context)) runCatching { TwinCanvas(width, height).use { it.draw(painter!!, frame); it.bitmap() } }.getOrNull() else null
            settle()
            waits.resume(picture)
        }
    }

    companion object {
        /** Up to so many milliseconds a picture is no burden. */
        private const val QUICK = 12f
        private const val IDLE = 15_000L
        /** EGL_GL_COLORSPACE_KHR, EGL_GL_COLORSPACE_SRGB_KHR: the chip turns light into screen colours after it has blended. */
        private val SCREEN_COLORS = intArrayOf(0x309D, 0x3089, EGL_NONE)

        @Volatile private var one: TwinEngine? = null
        fun of(context: Context): TwinEngine = one ?: synchronized(this) { one ?: TwinEngine(context).also { one = it } }
    }
}
