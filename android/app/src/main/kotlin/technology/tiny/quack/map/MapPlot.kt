package technology.tiny.quack.map

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import technology.tiny.quack.app.LimitedText
import technology.tiny.quack.kit.MapAge
import technology.tiny.quack.kit.MapBox
import technology.tiny.quack.kit.MapCamera
import technology.tiny.quack.kit.MapPicture
import technology.tiny.quack.kit.MapPoint
import technology.tiny.quack.kit.MapSpot
import technology.tiny.quack.kit.MapViewport
import technology.tiny.quack.kit.Place
import technology.tiny.quack.kit.Pose
import technology.tiny.quack.kit.SightingGroup
import technology.tiny.quack.kit.spot
import technology.tiny.quack.look.QuackColors
import technology.tiny.quack.look.Theme

/** What is drawn on the map besides the camera and the duck. Changes rarely compared with those. */
@Immutable
data class MapScene(
    val picture: MapPicture<ImageBitmap>? = null,
    val stops: List<MapSpot> = emptyList(),
    val route: List<MapSpot> = emptyList(),
    val places: List<Place> = emptyList(),
    val groups: List<SightingGroup> = emptyList(),
    /** Marks the chosen spot. */
    val pin: MapSpot? = null,
    /** Where a lost duck was last. */
    val ghost: Pose? = null,
    val faded: Boolean = false,
    /** The small version leaves out names, stops and lines. */
    val small: Boolean = false,
)
/** The duck between two readings. `gaze` is which way the head looks, from the body's heading. */
data class Stand(val pose: Pose, val gaze: Double?)

/**
 * Draws the map. The camera and the duck are asked for while it draws, so a drag or a walk only draws again and nothing is
 * composed or measured.
 */
@Composable
fun MapPlot(scene: MapScene, view: MapViewport, camera: () -> MapCamera, duck: () -> Stand?, modifier: Modifier = Modifier) {
    val colors = Theme.colors
    val signs = signs(scene.groups)
    // A name is a part of the picture. Grown to twice its size it would hide the room it names.
    LimitedText {
        val letters = rememberTextMeasurer(96)
        val names = remember(letters, colors) { NamePlaces(MapNames(letters, colors)) }
        Canvas(modifier) { MapBrush(this, camera(), view, scene, colors, names, signs).draw(duck()) }
    }
}
@Composable
private fun signs(groups: List<SightingGroup>): Map<ImageVector, VectorPainter> {
    val all = remember(groups) { groups.mapTo(LinkedHashSet()) { SightingIcon.sign(it.newest.label) } }
    return all.associateWith { key(it.name) { rememberVectorPainter(it) } }
}

/** One picture of the map. The map counts in dp, the screen in pixels. */
private class MapBrush(
    private val c: DrawScope, private val camera: MapCamera, private val view: MapViewport, private val scene: MapScene,
    private val colors: QuackColors, private val names: NamePlaces, private val signs: Map<ImageVector, VectorPainter>,
) {
    private val d = c.density
    private fun at(p: MapPoint) = Offset(p.x.toFloat() * d, p.y.toFloat() * d)
    private fun at(s: MapSpot) = at(camera.point(s, view))
    private fun box(b: MapBox) = Pair(Offset(b.x.toFloat() * d, b.y.toFloat() * d), Size(b.width.toFloat() * d, b.height.toFloat() * d))
    private fun disc(p: Offset, radius: Dp, color: Color) = c.drawCircle(color, radius.value * d, p)
    private fun ring(p: Offset, radius: Dp, color: Color, width: Dp) = c.drawCircle(color, radius.value * d, p, style = Stroke(width.value * d))

    fun draw(duck: Stand?) {
        scene.picture?.let(::floor)
        if (!scene.small) lines()
        val stop = min(4.0, max(2.0, camera.scale * 0.03)).dp
        for (s in scene.stops) disc(at(s), stop, colors.green.copy(alpha = 0.4f))
        route(duck)
        sightings()
        places()
        scene.ghost?.let(::ghost)
        if (duck != null) {
            if (!scene.small) look(duck)
            arrow(duck.pose)
        }
        scene.pin?.let { flag(at(it)) }
    }

    private fun floor(picture: MapPicture<ImageBitmap>) {
        val (corner, size) = box(camera.rect(picture.area, view))
        // Moved and scaled as a whole: rounded to pixels it would tremble under the finger.
        c.withTransform({
            translate(corner.x, corner.y)
            scale(size.width / picture.image.width, size.height / picture.image.height, Offset.Zero)
        }) { drawImage(picture.image, alpha = if (scene.faded) 0.5f else 1f) }
    }
    private fun lines() {
        if (!camera.isNear) return
        val step = camera.lines
        val low = camera.spot(MapPoint(0.0, view.size.height), view)
        val high = camera.spot(MapPoint(view.size.width, 0.0), view)
        val color = colors.ink.copy(alpha = 0.055f)
        var x = ceil(low.x / step) * step
        while (x < high.x) { val p = at(MapSpot(x, 0.0)).x; c.drawLine(color, Offset(p, 0f), Offset(p, c.size.height), d); x += step }
        var y = ceil(low.y / step) * step
        while (y < high.y) { val p = at(MapSpot(0.0, y)).y; c.drawLine(color, Offset(0f, p), Offset(c.size.width, p), d); y += step }
    }
    private fun route(duck: Stand?) {
        if (scene.route.size < 2) return
        val path = Path()
        // The line starts at the duck itself, not at where it was when the route was last sent.
        val first = at(duck?.pose?.spot ?: scene.route[0])
        path.moveTo(first.x, first.y)
        for (s in scene.route.drop(1)) at(s).let { path.lineTo(it.x, it.y) }
        fun line(width: Float, dash: PathEffect? = null) = Stroke(width * d, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash)
        c.drawPath(path, colors.paper.copy(alpha = 0.8f), style = line(6f))
        c.drawPath(path, colors.amber, style = line(3f, PathEffect.dashPathEffect(floatArrayOf(1 * d, 7 * d))))
        val goal = at(scene.route.last())
        disc(goal, 8.dp, colors.paper); ring(goal, 6.dp, colors.amber, 3.dp); disc(goal, 2.dp, colors.amber)
    }

    private fun sightings() {
        val now = System.currentTimeMillis() / 1000.0
        val step = step(camera.scale)
        val clear = names.clear(step, scene.groups)
        fun age(group: SightingGroup) = MapAge.strength(now - group.newest.last).toFloat()
        for (group in scene.groups) if (group.id !in clear) disc(at(group.newest.spot), 3.5.dp, colors.amber.copy(alpha = 0.75f * age(group)))
        val placed = if (scene.small) emptyMap() else names.at(step, scene, c)
        for (group in scene.groups) {
            if (group.id !in clear) continue
            val p = at(group.newest.spot)
            // A name may reach into the picture from outside.
            if (p.x < -160 * d || p.y < -40 * d || p.x > c.size.width + 160 * d || p.y > c.size.height + 40 * d) continue
            val strength = age(group)
            disc(p, 11.dp, colors.cream.copy(alpha = strength)); ring(p, 10.5.dp, colors.amber.copy(alpha = 0.7f * strength), 1.dp)
            signs[SightingIcon.sign(group.newest.label)]?.let { sign ->
                val side = 14 * d
                c.translate(p.x - side / 2, p.y - side / 2) { with(sign) { draw(Size(side, side), strength, ColorFilter.tint(colors.amberText)) } }
            }
            val spot = placed[NamePlaces.seen(group)] ?: continue
            val text = names.letters.seen(group.title)
            val corner = Offset(p.x + spot.x.toFloat() * d, p.y + spot.y.toFloat() * d)
            // A rim in the colour of the ground keeps small names readable over walls.
            c.drawText(text, colors.stage.copy(alpha = 0.9f), corner, drawStyle = Stroke(3.5f * d, join = StrokeJoin.Round, cap = StrokeCap.Round))
            // Said each time: the text keeps how it was drawn before.
            c.drawText(text, colors.amberText, corner, drawStyle = Fill)
        }
    }
    private fun places() {
        for (place in scene.places) {
            val p = at(place.spot)
            disc(p, if (scene.small) 4.5.dp else 7.5.dp, colors.paper); disc(p, if (scene.small) 3.dp else 5.dp, colors.ink)
        }
        if (scene.small) return
        val placed = names.at(step(camera.scale), scene, c)
        for (place in scene.places) {
            val p = at(place.spot)
            val spot = placed[NamePlaces.place(place)] ?: continue
            val corner = Offset(p.x + spot.x.toFloat() * d, p.y + spot.y.toFloat() * d)
            val size = Size(spot.width.toFloat() * d, spot.height.toFloat() * d)
            val round = CornerRadius(size.height / 2)
            c.drawRoundRect(colors.paper, corner, size, round)
            c.drawRoundRect(colors.line, corner, size, round, Stroke(d))
            val text = names.letters.place(place.name)
            c.drawText(text, topLeft = corner + Offset((size.width - text.size.width) / 2, (size.height - text.size.height) / 2))
        }
    }

    /** A soft beam where the head points. */
    private fun look(duck: Stand) {
        val p = at(duck.pose.spot)
        val far = (min(130.0, max(46.0, camera.scale * 0.8)) * d).toFloat()
        val way = -(duck.pose.yaw + (duck.gaze ?: 0.0)); val half = 0.4
        val glow = Brush.radialGradient(4 * d / far to colors.amber.copy(alpha = 0.42f), 1f to colors.amber.copy(alpha = 0f), center = p, radius = far)
        c.drawArc(glow, ((way - half) * 180 / PI).toFloat(), (half * 360 / PI).toFloat(), useCenter = true, topLeft = Offset(p.x - far, p.y - far), size = Size(far * 2, far * 2))
    }
    /** As large as the duck is, but never too small to find. */
    private fun body(pose: Pose): Path {
        val scale = max(camera.scale, if (scene.small) 78.0 else 112.0) * d
        val p = at(pose.spot); val cos = cos(pose.yaw); val sin = sin(pose.yaw)
        fun corner(x: Double, y: Double) = Offset(p.x + ((x * cos - y * sin) * scale).toFloat(), p.y - ((x * sin + y * cos) * scale).toFloat())
        return Path().apply {
            corner(0.15, 0.0).let { moveTo(it.x, it.y) }
            for (at in listOf(corner(-0.1, 0.105), corner(-0.05, 0.0), corner(-0.1, -0.105))) lineTo(at.x, at.y)
            close()
        }
    }
    private fun ghost(pose: Pose) {
        val body = body(pose)
        c.drawPath(body, colors.amber.copy(alpha = 0.25f))
        c.drawPath(body, colors.amber.copy(alpha = 0.7f), style = Stroke(1.5f * d, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * d, 3 * d))))
    }
    private fun arrow(pose: Pose) {
        val body = body(pose)
        shaded(body, Color.White, rim = if (scene.small) 4f else 6f)
        c.drawPath(body, colors.amber, style = Stroke(2 * d, join = StrokeJoin.Round))
        c.drawPath(body, colors.amber)
    }
    /** Stands on the chosen spot. */
    private fun flag(p: Offset) {
        val pin = Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(p.x - 1.5f * d, p.y - 16 * d, p.x + 1.5f * d, p.y, CornerRadius(1.5f * d)))
            addOval(androidx.compose.ui.geometry.Rect(p + Offset(0f, -24 * d), 12 * d))
        }
        shaded(pin, colors.green)
        disc(p + Offset(0f, -24 * d), 4.dp, colors.onGreen)
    }
    /** A shape with a soft shadow. With a `rim` it is only the line around the shape. */
    private fun shaded(path: Path, color: Color, rim: Float = 0f) = c.drawIntoCanvas { canvas ->
        val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        ink.color = color.toArgb()
        ink.setShadowLayer(4 * d, 0f, 2 * d, Color.Black.copy(alpha = 0.28f).toArgb())
        if (rim > 0) { ink.style = Paint.Style.STROKE; ink.strokeWidth = rim * d; ink.strokeJoin = Paint.Join.ROUND }
        canvas.nativeCanvas.drawPath(path.asAndroidPath(), ink)
    }
}
