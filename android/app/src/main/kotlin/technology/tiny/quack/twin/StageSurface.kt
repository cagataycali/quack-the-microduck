package technology.tiny.quack.twin

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.PowerManager
import android.view.Choreographer
import android.view.TextureView
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import technology.tiny.quack.kit.DuckView

/**
 * A 3D picture that moves only when it has to: it sleeps when nothing changes or nobody can see it. It turns with a finger
 * and comes closer with a pinch.
 *
 * A TextureView and not a SurfaceView, because it is clipped to round corners, scrolls inside pages, fades in and grows,
 * and lies under floating controls.
 */
@SuppressLint("ViewConstructor")
internal abstract class StageSurface(context: Context, private val start: DuckView) : TextureView(context), TextureView.SurfaceTextureListener, Choreographer.FrameCallback {
    var view = start; private set
    var dark = false; private set
    var still = false
    /** Something has to be drawn again. */
    var dirty = true
    /** What it shows moves so slowly that fewer pictures are enough. */
    var calm = false
    /** False while the page it lies on has scrolled it away. */
    var inSight = true
        set(value) { if (field != value) { field = value; if (value) wake() else rest() } }

    private val engine = TwinEngine.of(context)
    private val density = resources.displayMetrics.density
    private val clock = Choreographer.getInstance()
    private var screen: TwinEngine.Screen? = null
    private var wanted: DuckView? = null
    private var spin = 0f
    private var touched = false
    private var slow = false
    private var awake = false
    private var shown = false
    private var last = 0.0
    private var asked = 0.0
    private var top = 60f
    private var refresh = 60f

    init {
        isOpaque = true
        alpha = 0f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        surfaceTextureListener = this
    }

    /** Moves everything on by `dt` seconds. The next picture when something changed, or when `dirty`; null when nothing did. */
    protected abstract fun advance(now: Double, dt: Double): TwinFrame?
    protected open val isSmall: Boolean get() = width < 160 * density

    fun light(dark: Boolean) { if (this.dark != dark) { this.dark = dark; dirty = true } }
    /** Pixels at the top that something covers. It is reached softly, because a small picture may just be growing large. */
    var headroom = 0f
        set(value) { if (field != value) { field = value; dirty = true; wake() } }
    private var roof: Float? = null
    protected val covered: Float get() = min(0.5f, (roof ?: headroom) / max(1, height))
    protected val aspect: Float get() = width.toFloat() / max(1, height)

    // MARK: Drawing

    private val isSeen: Boolean get() = screen != null && inSight && isAttachedToWindow && windowVisibility == VISIBLE && isShown && width > 1 && height > 1

    fun wake() {
        if (awake || !isSeen) return
        awake = true
        screen?.seen = true
        pace()
        clock.postFrameCallback(this)
    }
    private fun rest() {
        if (awake) { awake = false; clock.removeFrameCallback(this) }
        screen?.let { if (it.seen != isSeen) { it.seen = isSeen; engine.quiet() } }
    }
    /** At most 60 pictures a second, 30 when that shows just as well or the phone has to save. */
    private fun pace() {
        refresh = display?.refreshRate?.takeIf { it > 1 } ?: 60f
        val power = context.getSystemService(PowerManager::class.java)
        val tired = power.isPowerSaveMode || Build.VERSION.SDK_INT >= 29 && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        val most = if (tired || slow) 30f else 60f
        if (most != top && Build.VERSION.SDK_INT >= 35) requestedFrameRate = most
        top = most
        asked = System.nanoTime() / 1e9
    }
    final override fun doFrame(nanos: Long) {
        if (!awake) return
        if (!isSeen) { rest(); return }
        clock.postFrameCallback(this)
        val now = nanos / 1e9
        // An even beat looks smoother than the highest rate: every second or fourth picture of the screen, never a mix.
        val beat = ceil(refresh / top - 0.2f) / refresh
        if (now - last < beat - 0.5 / refresh) return
        if (screen?.ready != true) return
        val dt = min(0.1, max(0.001, now - last))
        last = now
        if (now - asked > 5) pace()
        if (orbit(dt.toFloat())) dirty = true
        val frame = advance(now, dt)
        val before = slow
        slow = !touched && wanted == null && abs(spin) <= 2 && (calm || isSmall)
        if (slow != before) pace()
        if (frame == null) { awake = false; clock.removeFrameCallback(this); return }
        StageMeter.frame()
        screen?.draw(frame)
    }
    private fun orbit(dt: Float): Boolean {
        var moved = touched
        val roof = roof ?: headroom
        val gap = headroom - roof
        if (abs(gap) > 0.5f * density && !still) { this.roof = roof + gap * ease(dt, 0.12f); moved = true } else this.roof = headroom
        wanted?.let { to ->
            view = if (still) to else view.mixed(to, ease(dt, 0.12f))
            if (view.isNear(to)) { view = to; wanted = null }
            moved = true
        }
        if (abs(spin) > 2) {
            view = view.turned(spin * dt, 0f); spin *= exp(-dt / 0.32f)
            moved = true
        }
        return moved
    }

    // MARK: Its place on the screen

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        fit(texture, width, height)
        screen = engine.Screen(texture, again = { dirty = true; wake() }, drawn = ::reveal)
        dirty = true; wake()
    }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) { fit(texture, width, height); dirty = true; wake() }
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        rest()
        // The drawing thread may still be busy with it, and nobody should wait for that here.
        screen?.close { texture.release() }
        screen = null
        return false
    }
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
    /** Three pixels for each point are as sharp as an eye can see. More would only cost. */
    private fun fit(texture: SurfaceTexture, width: Int, height: Int) {
        if (density > 3) texture.setDefaultBufferSize((width * 3 / density).roundToInt().coerceAtLeast(1), (height * 3 / density).roundToInt().coerceAtLeast(1))
    }
    private fun reveal() {
        if (shown) return
        shown = true
        if (still) alpha = 1f else animate().alpha(1f).setDuration(350).setInterpolator(PathInterpolator(0.4f, 0f, 0.2f, 1f))
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); dirty = true; wake() }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); if (visibility == VISIBLE) { dirty = true; wake() } else rest() }
    override fun onVisibilityAggregated(isVisible: Boolean) { super.onVisibilityAggregated(isVisible); if (isVisible) wake() else rest() }

    // MARK: Fingers. All in dp, so a finger turns every duck as far on every phone.

    fun front() { spin = 0f; wanted = start; wake() }
    fun grab() { touched = true; wanted = null; spin = 0f; wake() }
    fun turn(x: Float, y: Float) { view = view.turned(x, y); dirty = true; wake() }
    fun pinch(by: Float) { view = view.scaled(by); dirty = true; wake() }
    /** `speed` is how fast the finger went to the side: the duck turns on a little. */
    fun release(speed: Float) { touched = false; dirty = true; spin = if (still) 0f else speed.coerceIn(-1600f, 1600f); wake() }

    companion object {
        /** How much of the way to go in `dt` seconds for a movement that takes about `seconds`. */
        fun ease(dt: Float, seconds: Float): Float = 1 - exp(-dt / seconds)
    }
}
