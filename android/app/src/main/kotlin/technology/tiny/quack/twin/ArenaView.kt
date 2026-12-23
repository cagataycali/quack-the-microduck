package technology.tiny.quack.twin

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.DuckCamera
import technology.tiny.quack.kit.DuckGlide
import technology.tiny.quack.kit.DuckModel
import technology.tiny.quack.kit.DuckPose
import technology.tiny.quack.kit.DuckRoom
import technology.tiny.quack.kit.DuckSun
import technology.tiny.quack.kit.DuckView
import technology.tiny.quack.kit.Vec2
import technology.tiny.quack.kit.Vec3
import technology.tiny.quack.kit.stand
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion

/** All ducks on one floor, each moving as it does. `meant` are the ducks a command goes to. A tap on a duck calls `open` with its id. */
@Composable
fun ArenaView(ducks: List<Duck>, meant: Set<String>, modifier: Modifier = Modifier, headroom: Dp = 0.dp, open: (String) -> Unit) {
    val context = LocalContext.current
    val still = reduceMotion()
    val colors = Theme.colors
    val roof = with(LocalDensity.current) { headroom.toPx() }
    val chosen by rememberUpdatedState(open)
    var stage by remember { mutableStateOf<ArenaSurface?>(null) }
    var missing by remember { mutableStateOf(false) }
    LaunchedEffect(stage) { stage?.let { view -> DuckMeshes.load(context)?.let(view::open) ?: run { missing = true } } }
    val broken = TwinEngine.of(context).isBroken
    fun ink(duck: Duck): Color = if (!duck.mood.warn) colors.green else if (duck.live.online) colors.amber else colors.sub
    Box(modifier.background(colors.stage), Alignment.Center) {
        AndroidView(
            factory = { ArenaSurface(it).also { view -> stage = view } },
            modifier = Modifier.fillMaxSize().inSight { stage }
                .pointerInput(Unit) { detectTapGestures { at -> stage?.near(at.x, at.y, 80.dp.toPx())?.let(chosen) } }.turning { stage },
            update = { view -> view.headroom = roof; view.show(ducks, meant, colors.dark, still) { ink(it).toArgb() } },
        )
        stage?.takeUnless { missing || broken }?.let { view ->
            Tags(view, ducks, Modifier.fillMaxSize()) { duck -> Tag(duck.name, duck.mood.text, ink(duck), duck.id in meant) { chosen(duck.id) } }
        }
        if (missing || broken) StageMissing(missing)
        StageMeter.Label()
    }
}

/** Puts each name over its duck. Only the places are worked out again while the ducks move, never the names. */
@Composable
private fun Tags(stage: ArenaSurface, ducks: List<Duck>, modifier: Modifier, tag: @Composable (Duck) -> Unit) {
    Layout({ for (duck in ducks) key(duck.id) { Box { tag(duck) } } }, modifier) { all, room ->
        val tags = all.map { it.measure(room.copy(minWidth = 0, minHeight = 0)) }
        layout(room.maxWidth, room.maxHeight) {
            tags.forEachIndexed { i, one ->
                val spot = stage.tags[ducks[i].id]?.value ?: return@forEachIndexed
                // The nearest duck's name lies on top, and none leaves the picture.
                val x = (spot.at.x - one.width / 2).coerceIn(0, maxOf(0, room.maxWidth - one.width))
                one.place(x, spot.at.y - one.height / 2, -spot.away - i * 0.00001f)
            }
        }
    }
}
@Composable
private fun Tag(name: String, mood: String, ink: Color, meant: Boolean, open: () -> Unit) {
    // Names grow with the person's letters, but not so far that they hide the ducks.
    val size = with(LocalDensity.current) { min(13.sp.toDp(), 22.dp).toSp() }
    Box(
        // Large enough for a thumb, also where the name is short.
        Modifier.clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Open this duck", onClick = open).padding(6.dp, 8.dp)
            .clearAndSetSemantics { contentDescription = "$name, $mood"; role = Role.Button; onClick("Open this duck") { open(); true } },
    ) {
        Row(
            Modifier.shadow(3.dp, CircleShape, ambientColor = Color(0x33000000), spotColor = Color(0x33000000)).clip(CircleShape)
                .background(Theme.paper.copy(alpha = 0.94f)).padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).background(ink, CircleShape))
            Text(name, color = if (meant) Theme.ink else Theme.sub, fontSize = size, lineHeight = size * 1.2f, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@SuppressLint("ViewConstructor")
internal class ArenaSurface(context: Context) : StageSurface(context, DuckView.group) {
    /** Where a name goes, and how far that duck is from the eye. */
    data class Tag(val at: IntOffset, val away: Float)
    private class Bird(pose: DuckPose) {
        val glide = DuckGlide(pose)
        var spot = Vec2.zero
        var ink = 0
        var meant = false
    }
    private var model: DuckModel? = null
    private val birds = mutableMapOf<String, Bird>()
    private var ducks = emptyList<Duck>()
    private var ask: (() -> Unit)? = null
    private var middle = Vec2.zero
    private var radius = 0.3f
    private var framed = false
    /** Compose reads only the one it places. */
    val tags = mutableStateMapOf<String, MutableState<Tag>>()

    fun open(model: DuckModel) { this.model = model; ask?.invoke() }
    fun show(ducks: List<Duck>, meant: Set<String>, dark: Boolean, still: Boolean, ink: (Duck) -> Int) {
        val model = model ?: run { ask = { show(ducks, meant, dark, still, ink) }; return }
        ask = null
        light(dark)
        val before = this.ducks
        this.ducks = ducks; this.still = still
        val ids = ducks.mapTo(HashSet()) { it.id }
        if (birds.keys.retainAll(ids)) { tags.keys.retainAll(ids); dirty = true }
        val now = System.nanoTime() / 1e9
        ducks.forEachIndexed { i, duck ->
            val pose = DuckPose(duck.live, model.rest)
            val bird = birds.getOrPut(duck.id) { dirty = true; Bird(pose) }
            bird.glide.aim(pose, now)
            val hue = ink(duck)
            val isMeant = duck.id in meant
            val was = before.getOrNull(i)
            if (hue != bird.ink || isMeant != bird.meant || was?.about?.color != duck.about.color || was.live.online != duck.live.online) dirty = true
            bird.ink = hue; bird.meant = isMeant
        }
        calm = birds.values.all { it.glide.isCalm }
        if (dirty || birds.values.any { it.glide.moving }) wake()
    }

    override fun advance(now: Double, dt: Double): TwinFrame? {
        val model = model ?: return null
        val all = ducks.mapNotNull { birds[it.id] }
        var changed = dirty
        dirty = false
        for (bird in all) if (bird.glide.step(now)) changed = true
        val homes = DuckRoom.spots(all.size)
        val spots = DuckRoom.parted(all.mapIndexed { i, bird -> bird.glide.now.place + homes[i] })
        val round = DuckRoom.circle(spots)
        val k = if (framed && !still) ease(dt.toFloat(), 0.5f) else 1f
        framed = true
        if (round.middle.distance(middle) + abs(round.radius - radius) > 0.002f) {
            middle += (round.middle - middle) * k; radius += (round.radius - radius) * k
            changed = true
        }
        if (!changed) return null
        val group = DuckRoom.Circle(middle, radius)
        val camera = DuckCamera.see(group, view, aspect, covered)
        val figures = ducks.zip(all).mapIndexed { i, (duck, bird) ->
            bird.spot = spots[i]
            val p = camera.project(Vec3(bird.spot, 0.31f), width.toFloat(), height.toFloat())
            val tag = Tag(IntOffset(p.x.roundToInt(), p.y.roundToInt()), camera.eye.distance(Vec3(bird.spot, 0f)))
            val place = tags[duck.id]
            if (place == null) tags[duck.id] = mutableStateOf(tag) else if (place.value != tag) place.value = tag
            TwinFrame.Figure(model.stand(bird.glide.now, bird.spot), duck.about.color, !duck.live.online, all.size > 2 || isSmall)
        }
        val rings = all.filter { it.meant }.map { TwinFrame.Ring(it.spot, 0.098f, 0.104f, it.ink and 0xFFFFFF, 0.75f) }
        return TwinFrame(camera, figures, dark, group = true, middle = middle, reach = DuckSun.reach(group), rings = rings)
    }
    /** The duck a finger meant, if one is near enough. */
    fun near(x: Float, y: Float, most: Float): String? {
        val camera = DuckCamera.see(DuckRoom.Circle(middle, radius), view, aspect, covered)
        return birds.map { (id, bird) -> id to camera.project(Vec3(bird.spot, 0.14f), width.toFloat(), height.toFloat()).let { hypot(it.x - x, it.y - y) } }
            .minByOrNull { it.second }?.takeIf { it.second < most }?.first
    }
}
