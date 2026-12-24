package technology.tiny.quack.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal fun DemoShot.jpeg(painter: Painter, wide: Int = 640): ByteArray {
    val tall = wide * 3 / 4
    return painter.jpeg(wide, tall) { DemoBrush(it, eye, wide.toDouble(), tall.toDouble()).paint(this) }
}

/** Draws a room from far to near. Flat shaded faces with soft light: simple, friendly and cheap. */
private class DemoBrush(private val page: DemoPage, private val eye: DemoEye, private val wide: Double, private val tall: Double) {
    private fun color(rgb: Int, light: Double = 1.0, alpha: Double = 1.0, far: Double = 0.0): Int {
        // Things further away take on a little of the warm light in the room.
        val haze = min(0.28, far * 0.045)
        fun part(shift: Int, air: Double): Int { val v = ((rgb shr shift) and 255) / 255.0 * light; return ((v + (air - v) * haze).coerceIn(0.0, 1.0) * 255 + 0.5).toInt() shl shift }
        return ((alpha * 255 + 0.5).toInt() shl 24) or part(16, 0.95) or part(8, 0.92) or part(0, 0.86)
    }
    private fun DemoView.across() = (x * wide).toFloat()
    private fun DemoView.down() = (y * tall).toFloat()

    /** The part of a flat shape in front of the camera, in the picture. */
    private fun outline(corners: List<DemoView>): FloatArray? {
        if (corners.none { it.ahead > NEAR }) return null
        val out = FloatArray(corners.size * 4)
        var n = 0
        fun put(p: DemoView) { out[n++] = p.across(); out[n++] = p.down() }
        for ((i, a) in corners.withIndex()) {
            val b = corners[(i + 1) % corners.size]
            if (a.ahead > NEAR) put(a)
            if ((a.ahead > NEAR) != (b.ahead > NEAR)) put(between(a, b, NEAR))
        }
        return out.copyOf(n)
    }
    /** Where the way from `a` to `b` is this far ahead. */
    private fun between(a: DemoView, b: DemoView, ahead: Double): DemoView {
        val t = (ahead - a.ahead) / (b.ahead - a.ahead)
        return DemoView(ahead, a.left + (b.left - a.left) * t, a.up + (b.up - a.up) * t)
    }
    private fun fill(color: Int, corners: List<DemoView>) {
        val points = outline(corners) ?: return
        if (points.size > 4) page.fill(points, color)
    }
    private fun fill(color: Int, vararg corners: DemoView) = fill(color, corners.asList())
    private fun line(a: DemoView, b: DemoView, color: Int) {
        val p = outline(listOf(a, b)) ?: return
        if (p.size >= 4) page.line(p[0], p[1], p[2], p[3], 1.1f, color)
    }
    private fun far(s: DemoSolid): Double {
        val x = eye.x.coerceIn(s.x0, s.x1) - eye.x
        val y = eye.y.coerceIn(s.y0, s.y1) - eye.y
        val z = eye.z.coerceIn(s.z0, s.z1) - eye.z
        return sqrt(x * x + y * y + z * z)
    }

    fun paint(shot: DemoShot) {
        val all = floatArrayOf(0f, 0f, wide.toFloat(), 0f, wide.toFloat(), tall.toFloat(), 0f, tall.toFloat())
        page.fill(all, color(0xF7F3EA))
        shot.room.floor.forEach(::floor)
        val solids = shot.room.solids + listOfNotNull(shot.ball?.let { DemoSolid.ball(it.x, it.y, 0.03, 0.03, 0xF08A24) })
        for (solid in solids) if (solid.z0 < 0.12 && solid.z1 < 2.3) shadow(solid)
        order(solids).forEach(::draw)
        shot.dot?.let(::laser)
        for (tag in shot.tags) tag.paint(page, wide / 640)
        // A small lens is darker towards its edges.
        page.fill(all, DemoLight((wide / 2).toFloat(), (tall / 2).toFloat(), (wide * 0.64).toFloat(), intArrayOf(0, 0, 0x33000000), floatArrayOf(0f, 0.55f, 1f)))
    }

    private fun floor(part: DemoPatch) {
        val (left, right) = part.x.start to part.x.endInclusive
        val (low, high) = part.y.start to part.y.endInclusive
        fill(color(part.rgb), eye.see(left, low, 0.0), eye.see(right, low, 0.0), eye.see(right, high, 0.0), eye.see(left, high, 0.0))
        if (!part.planks && !part.tiles) return
        val step = if (part.planks) 0.13 else 0.3
        // Lines further away than this would only flicker.
        val xs = max(left, eye.x - 2.6)..min(right, eye.x + 2.6)
        val ys = max(low, eye.y - 2.6)..min(high, eye.y + 2.6)
        if (xs.isEmpty() || ys.isEmpty()) return
        for (n in ceil(ys.start / step).toInt()..floor(ys.endInclusive / step).toInt()) {
            val y = n * step
            line(eye.see(xs.start, y, 0.0), eye.see(xs.endInclusive, y, 0.0), color(0x6B4F33, 1.0, 0.2 * (1 - abs(y - eye.y) / 2.7)))
            if (!part.planks) continue
            // Boards end at different places in each row.
            var joint = floor(xs.start) + (n * 7 % 5 + 5) % 5 * 0.23
            while (joint <= xs.endInclusive) {
                if (joint in xs && abs(joint - eye.x) < 1.8) line(eye.see(joint, y, 0.0), eye.see(joint, min(y + step, ys.endInclusive), 0.0), color(0x6B4F33, 1.0, 0.2))
                joint += 1.15
            }
        }
        if (part.tiles) for (n in ceil(xs.start / step).toInt()..floor(xs.endInclusive / step).toInt()) {
            val x = n * step
            line(eye.see(x, ys.start, 0.0), eye.see(x, ys.endInclusive, 0.0), color(0x5F6C6C, 1.0, 0.2 * (1 - abs(x - eye.x) / 2.7)))
        }
    }
    /** Where something stands, the floor is darker around it. */
    private fun shadow(s: DemoSolid) {
        if (far(s) >= 4) return
        for ((wider, dark) in SHADOWS) {
            val corners = if (s.form is DemoSolid.Form.Box) {
                val cut = min(wider, min(s.x1 - s.x0, s.y1 - s.y0) / 2 + wider) * 0.8
                val x0 = s.x0 - wider; val x1 = s.x1 + wider; val y0 = s.y0 - wider; val y1 = s.y1 + wider
                listOf(
                    eye.see(x0 + cut, y0, 0.0), eye.see(x1 - cut, y0, 0.0), eye.see(x1, y0 + cut, 0.0), eye.see(x1, y1 - cut, 0.0),
                    eye.see(x1 - cut, y1, 0.0), eye.see(x0 + cut, y1, 0.0), eye.see(x0, y1 - cut, 0.0), eye.see(x0, y0 + cut, 0.0),
                )
            } else {
                val r = (s.x1 - s.x0) / 2 + wider * 0.7
                val q = (s.y1 - s.y0) / 2 + wider * 0.7
                (0..<14).map { val a = it / 7.0 * PI; eye.see(s.x + r * cos(a), s.y + q * sin(a), 0.0) }
            }
            fill(color(0x38261A, 1.0, dark), corners)
        }
    }

    // Order

    private inner class Frame(val solid: DemoSolid, val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
        val far = far(solid)
        /** What has to be on the page before this. */
        val before = mutableListOf<Frame>()
        var drawn = false
        fun meets(b: Frame) = x0 < b.x1 && b.x0 < x1 && y0 < b.y1 && b.y0 < y1
    }
    /**
     * From far to near. Two things that stand clear of each other always have a plane between them, and the one on the
     * camera's side of it is drawn later. Distance decides only for things that touch or overlap.
     */
    private fun order(all: List<DemoSolid>): List<DemoSolid> {
        val seen = all.mapNotNull(::frame).sortedByDescending { it.far }
        for ((i, a) in seen.withIndex()) for (j in i + 1..<seen.size) {
            val b = seen[j]
            if (a.meets(b)) when (hides(a.solid, b.solid)) { true -> a.before += b; false -> b.before += a; null -> {} }
        }
        val out = mutableListOf<DemoSolid>()
        fun visit(one: Frame) {
            if (one.drawn) return
            one.drawn = true
            one.before.forEach(::visit)
            out += one.solid
        }
        seen.forEach(::visit)
        return out
    }
    /** The part of the picture a thing may cover. Null when it is out of sight. */
    private fun frame(s: DemoSolid): Frame? {
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        var ahead = 0
        for (n in 0..7) {
            val p = eye.see(if (n and 1 == 0) s.x0 else s.x1, if (n and 2 == 0) s.y0 else s.y1, if (n and 4 == 0) s.z0 else s.z1)
            if (p.ahead <= NEAR) continue
            ahead += 1
            x0 = min(x0, p.across()); x1 = max(x1, p.across()); y0 = min(y0, p.down()); y1 = max(y1, p.down())
        }
        return when {
            ahead == 0 -> null
            // It passes beside the camera, so its corners do not say where it ends.
            ahead < 8 -> Frame(s, 0f, 0f, wide.toFloat(), tall.toFloat())
            x1 < -1 || y1 < -1 || x0 > wide + 1 || y0 > tall + 1 -> null
            else -> Frame(s, x0, y0, x1, y1)
        }
    }
    /** True when `a` can only be in front of `b`, false when it can only be behind it, null when it makes no difference. */
    private fun hides(a: DemoSolid, b: DemoSolid): Boolean? {
        var front = false
        var back = false
        fun look(a0: Double, a1: Double, b0: Double, b1: Double, e: Double) {
            if (a1 <= b0 + 1e-6) { if (e <= b0) front = true; if (e >= a1) back = true }
            if (b1 <= a0 + 1e-6) { if (e >= b1) front = true; if (e <= a0) back = true }
        }
        look(a.x0, a.x1, b.x0, b.x1, eye.x); look(a.y0, a.y1, b.y0, b.y1, eye.y); look(a.z0, a.z1, b.z0, b.z1, eye.z)
        return if (front != back) front else if (front) null else far(a) < far(b)
    }

    // Things

    private fun draw(s: DemoSolid) {
        when (val form = s.form) {
            is DemoSolid.Form.Box -> box(s)
            is DemoSolid.Form.Column -> round(s, form.r, form.r)
            is DemoSolid.Form.Cone -> round(s, form.r, form.r * 0.12)
            is DemoSolid.Form.Ball -> ball(eye.see(s.x, s.y, (s.z0 + s.z1) / 2), form.r, s.rgb)
            is DemoSolid.Form.Limb -> limb(eye.see(form.a[0], form.a[1], form.a[2]), eye.see(form.b[0], form.b[1], form.b[2]), form.r, s.rgb)
        }
    }
    private fun box(s: DemoSolid) {
        val away = far(s)
        val wall = s.z1 > 2.3
        fun side(name: String, light: Double, from: Double, to: Double, point: (Double, Double) -> DemoView) {
            fun rect(from: Double, to: Double, low: Double, high: Double, rgb: Int, light: Double) =
                fill(color(rgb, light, far = away), point(from, low), point(to, low), point(to, high), point(from, high))
            rect(from, to, s.z0, s.z1, s.rgb, light)
            if (wall) {
                rect(from, to, 0.0, 0.075, 0xFFFDF8, light)
                rect(from, to, 0.0, 0.012, 0xB9A78E, light)
            }
            for (d in s.decals) if (d.side == name) {
                // A frame around it, lighter for a window and darker for a door.
                if (wall) rect(d.from - 0.035, d.to + 0.035, d.low - 0.035, d.high + 0.035, 0xFFFDF8, light * 0.98)
                rect(d.from, d.to, d.low, d.high, d.rgb, light)
            }
        }
        if (eye.x < s.x0) side("-x", 0.9, s.y0, s.y1) { a, z -> eye.see(s.x0, a, z) }
        if (eye.x > s.x1) side("+x", 0.95, s.y0, s.y1) { a, z -> eye.see(s.x1, a, z) }
        if (eye.y < s.y0) side("-y", 1.0, s.x0, s.x1) { a, z -> eye.see(a, s.y0, z) }
        if (eye.y > s.y1) side("+y", 0.85, s.x0, s.x1) { a, z -> eye.see(a, s.y1, z) }
        fun lid(z: Double, light: Double) = fill(color(s.rgb, light, far = away), eye.see(s.x0, s.y0, z), eye.see(s.x1, s.y0, z), eye.see(s.x1, s.y1, z), eye.see(s.x0, s.y1, z))
        if (eye.z > s.z1) lid(s.z1, 1.08)
        if (eye.z < s.z0) lid(s.z0, 0.6)
    }
    private fun round(s: DemoSolid, low: Double, high: Double) {
        val n = 18
        val away = far(s)
        fun ring(i: Int, r: Double, z: Double): DemoView { val a = i.toDouble() / n * 2 * PI; return eye.see(s.x + r * cos(a), s.y + r * sin(a), z) }
        /** Its outside from one height to another, for the faces that look at the camera. */
        fun coat(r0: Double, z0: Double, r1: Double, z1: Double, edge: Double, shade: (Double) -> Int) {
            for (i in 0..<n) {
                val a = (i + 0.5) / n * 2 * PI
                if ((eye.x - s.x) * cos(a) + (eye.y - s.y) * sin(a) > edge) fill(shade(a), ring(i, r0, z0), ring(i + 1, r0, z0), ring(i + 1, r1, z1), ring(i, r1, z1))
            }
        }
        coat(low, s.z0, high, s.z1, (low + high) / 2 * 0.9) { color(s.rgb, 0.93 - 0.12 * sin(it) - 0.06 * cos(it), far = away) }
        if (eye.z > s.z1) fill(color(s.rgb, 1.1, far = away), (0..<n).map { ring(it, high, s.z1) })
        // A white band makes a cone a traffic cone.
        if (high < low) coat(low * 0.61, s.z0 + (s.z1 - s.z0) * 0.45, low * 0.43, s.z0 + (s.z1 - s.z0) * 0.65, 0.0) { color(0xFDFBF5, 0.95 - 0.1 * sin(it), far = away) }
    }
    private fun size(r: Double, ahead: Double) = r / ahead / DemoEye.TANGENT * tall / 2
    private fun ball(at: DemoView, r: Double, rgb: Int) {
        if (at.ahead <= max(NEAR, r * 0.6)) return
        val x = at.x * wide
        val y = at.y * tall
        val radius = size(r, at.ahead)
        val shades = intArrayOf(color(rgb, 1.14, far = at.ahead), color(rgb, 1.0, far = at.ahead), color(rgb, 0.74, far = at.ahead))
        page.fill(oval(x, y, radius, radius), DemoLight((x - radius * 0.3).toFloat(), (y - radius * 0.38).toFloat(), (radius * 1.45).toFloat(), shades, floatArrayOf(0f, 0.5f, 1f)))
    }
    /** A rounded stick: legs, arms, leaves and tails. */
    private fun limb(a: DemoView, b: DemoView, r: Double, rgb: Int) {
        if (max(a.ahead, b.ahead) <= 0.08) return
        val p = if (a.ahead < 0.08) between(a, b, 0.08) else a
        val q = if (b.ahead < 0.08) between(b, a, 0.08) else b
        val ahead = (p.ahead + q.ahead) / 2
        fun layer(part: Double, dx: Double, dy: Double, color: Int) {
            val r0 = size(r, p.ahead) * part
            val r1 = size(r, q.ahead) * part
            page.fill(capsule(p.x * wide + dx * r0, p.y * tall + dy * r0, r0, q.x * wide + dx * r1, q.y * tall + dy * r1, r1), color)
        }
        layer(1.0, 0.0, 0.0, color(rgb, 0.8, far = ahead))
        layer(0.78, -0.14, -0.16, color(rgb, 0.98, far = ahead))
        layer(0.4, -0.28, -0.32, color(rgb, 1.1, far = ahead))
    }
    private fun laser(dot: DemoSpot) {
        val at = eye.see(dot.x, dot.y, 0.002)
        if (at.ahead <= 0.05) return
        val r = max(2.5, size(0.012, at.ahead))
        for ((wider, color) in LASER) page.fill(oval(at.x * wide, at.y * tall, r * wider, r * wider * 0.6), color)
    }

    // Outlines

    private fun oval(x: Double, y: Double, rx: Double, ry: Double): FloatArray {
        val n = corners(max(rx, ry), 2 * PI)
        return FloatArray(n * 2) { val a = (it / 2) * 2 * PI / n; (if (it % 2 == 0) x + rx * cos(a) else y + ry * sin(a)).toFloat() }
    }
    /** Around two circles, along the lines that touch both. */
    private fun capsule(x0: Double, y0: Double, r0: Double, x1: Double, y1: Double, r1: Double): FloatArray {
        val away = hypot(x1 - x0, y1 - y0)
        if (away < abs(r0 - r1) + 0.01) return if (r0 > r1) oval(x0, y0, r0, r0) else oval(x1, y1, r1, r1)
        val way = atan2(y1 - y0, x1 - x0)
        val lean = acos((r0 - r1) / away)
        return arc(x0, y0, r0, way + lean, 2 * PI - 2 * lean) + arc(x1, y1, r1, way - lean, 2 * lean)
    }
    private fun arc(x: Double, y: Double, r: Double, from: Double, turn: Double): FloatArray {
        val n = corners(r, turn)
        return FloatArray(n * 2 + 2) { val a = from + turn * (it / 2) / n; (if (it % 2 == 0) x + r * cos(a) else y + r * sin(a)).toFloat() }
    }
    /** So many that nobody sees them: the edge is never further than a twentieth of a pixel from the circle. */
    private fun corners(r: Double, turn: Double): Int = max(3, ceil(turn / (2 * acos(1 - min(0.5, 0.05 / max(0.1, r))))).toInt())

    private companion object {
        const val NEAR = 0.03
        val SHADOWS = listOf(0.05 to 0.07, 0.022 to 0.1)
        val LASER = listOf(4.0 to 0x1FFF1A1F, 2.2 to 0x4CFF1A1F, 1.0 to 0xF2FF594C.toInt())
    }
}
