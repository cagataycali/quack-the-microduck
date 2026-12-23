package technology.tiny.quack.twin

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.DuckCamera
import technology.tiny.quack.kit.DuckGlide
import technology.tiny.quack.kit.DuckModel
import technology.tiny.quack.kit.DuckPose
import technology.tiny.quack.kit.DuckView
import technology.tiny.quack.kit.GameName
import technology.tiny.quack.kit.Vec2
import technology.tiny.quack.kit.stand
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion

/**
 * The duck in 3D, moving as the real one does.
 *
 * It draws only while something moves and somebody can see it. Turn it with a finger, pinch to come closer, double tap to
 * look from the front again. `headroom` is the part at the top that a toolbar covers: the duck stands below it.
 */
@Composable
fun TwinView(duck: Duck, modifier: Modifier = Modifier, interactive: Boolean = true, headroom: Dp = 0.dp) {
    val context = LocalContext.current
    val dark = Theme.isDark
    val still = reduceMotion()
    val roof = with(LocalDensity.current) { headroom.toPx() }
    var stage by remember { mutableStateOf<TwinSurface?>(null) }
    var missing by remember { mutableStateOf(false) }
    LaunchedEffect(stage) { stage?.let { view -> DuckMeshes.load(context)?.let(view::open) ?: run { missing = true } } }
    val broken = TwinEngine.of(context).isBroken
    val says = if (missing || broken) "No 3D view" else if (!duck.live.online) "Offline. It shows how a duck stands, not where this one is." else duck.performing.ifEmpty { duck.mood.text }
    Box(
        modifier.background(Theme.stage).clearAndSetSemantics {
            contentDescription = "${duck.name} in 3D"
            stateDescription = says
            role = Role.Image
        },
        Alignment.Center,
    ) {
        AndroidView(
            factory = { TwinSurface(it).also { view -> stage = view } },
            modifier = Modifier.fillMaxSize().inSight { stage }
                .then(if (interactive) Modifier.pointerInput(Unit) { detectTapGestures(onDoubleTap = { stage?.front() }) }.turning { stage } else Modifier),
            update = { it.headroom = roof; it.show(duck, dark, still) },
        )
        if (missing || broken) StageMissing(missing)
        StageMeter.Label()
    }
}

/** Tells the stage whether any part of it is on the screen, also when the page around it scrolls. */
internal fun Modifier.inSight(stage: () -> StageSurface?): Modifier = onGloballyPositioned { at -> stage()?.inSight = at.boundsInWindow().let { it.width > 1 && it.height > 1 } }

/** One duck on its stage. */
@SuppressLint("ViewConstructor")
internal class TwinSurface(context: Context) : StageSurface(context, DuckView.front) {
    private var model: DuckModel? = null
    private var glide: DuckGlide? = null
    private var duck: Duck? = null
    private var bones: FloatArray? = null
    private var posed: DuckPose? = null
    /** The camera follows a duck that turns, slowly enough that the turn is seen. */
    private var around: Float? = null
    /** The middle of the picture moves towards a ball or a laser's dot. */
    private var aim = Vec2.zero
    private var goal = Vec2.zero

    fun open(model: DuckModel) {
        this.model = model
        duck?.let { show(it, dark, still) }
        wake()
    }
    fun show(duck: Duck, dark: Boolean, still: Boolean) {
        val before = this.duck
        light(dark)
        this.duck = duck; this.still = still
        val model = model ?: return
        val other = before?.id != duck.id
        val pose = DuckPose(duck.live, model.rest)
        val glide = glide ?: DuckGlide(pose).also { glide = it }
        glide.aim(pose, System.nanoTime() / 1e9, jump = other)
        calm = glide.isCalm
        if (other) { around = null; dirty = true }
        if (before?.about?.color != duck.about.color || before.live.online != duck.live.online) dirty = true
        val toys = duck.toys
        if (toys != before?.toys) dirty = true
        goal = toys.ball ?: toys.dot ?: Vec2.zero
        if (duck.live.simPose != null && goal != Vec2.zero) goal -= pose.place
        // The duck stays the main thing: a small picture shows only it, a large one leaves out a ball that is far away.
        val far = goal.length
        val most = if (isSmall) 0f else 0.8f
        if (far > most) goal *= most / far
        if (goal.distance(aim) > 0.001f) dirty = true
        if (dirty || glide.moving) wake()
    }

    override fun advance(now: Double, dt: Double): TwinFrame? {
        val model = model ?: return null
        val glide = glide ?: return null
        val duck = duck ?: return null
        var changed = dirty
        dirty = false
        if (glide.step(now)) changed = true
        val pose = glide.now
        val turned = around ?: pose.heading
        val behind = DuckGlide.around(pose.heading - turned)
        around = turned
        if (abs(behind) > 0.004f && !still) { around = turned + behind * ease(dt.toFloat(), 1.1f); changed = true }
        val way = goal - aim
        if (way.length > 0.001f) { aim += way * (if (still) 1f else ease(dt.toFloat(), 0.14f)); changed = true }
        if (!changed) return null
        // A new list only for a new pose: the same list means that the shadow is still right.
        val bones = bones?.takeIf { posed === pose } ?: model.stand(pose).also { bones = it; posed = pose }
        val base = if (duck.live.simPose == null) Vec2.zero else pose.place
        val toys = duck.toys
        val ball = toys.ball?.minus(base)
        return TwinFrame(
            DuckCamera.see(view, aspect, aim, around ?: 0f, covered), listOf(TwinFrame.Figure(bones, duck.about.color, !duck.live.online, isSmall)), dark,
            slide = pose.place, contact = TwinFrame.contact(dark, pose.height), ball = ball, rings = TwinFrame.marks(ball, toys.dot?.minus(base)),
        )
    }
}

internal data class Toys(val ball: Vec2?, val dot: Vec2?)
/** The ball and the laser's dot while their games run: in the room for a simulated duck, seen from itself for a real one. */
internal val Duck.toys: Toys
    get() {
        val room = live.simRoom
        fun at(v: List<Double>?, i: Int): Vec2? = if (v != null && v.size > i + 1) Vec2(v[i].toFloat(), v[i + 1].toFloat()) else null
        fun target(game: String): Vec2? = at(live.play[game]["target"].array?.mapNotNull { it.double }, 0)
        return Toys(
            if (GameName.ball in live.games) if (room == null) target("ball") else at(room, 0) else null,
            if (GameName.laser in live.games) if (room == null) target("laser") else at(room, 2) else null,
        )
    }
