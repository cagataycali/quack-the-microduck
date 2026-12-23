package technology.tiny.quack.drive

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import kotlin.math.min
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.hex

private enum class Eye { plain, happy, closed, sad, angry }
private class Face(val eye: Eye = Eye.plain, val open: Boolean = false, val tilt: Float = 0f, val glance: Boolean = false, val lively: Boolean = false, val tear: Boolean = false, val shakes: Boolean = false)
private val plain = Face()
private val faces = mapOf(
    "curious" to Face(tilt = -13f, glance = true), "defiant" to Face(Eye.angry, tilt = -13f), "angry" to Face(Eye.angry, open = true),
    "sad" to Face(Eye.sad, tilt = 11f, tear = true), "devastated" to Face(Eye.sad, open = true, tilt = 11f, tear = true), "mock" to Face(open = true, tilt = 11f),
    "excited" to Face(Eye.happy, open = true, lively = true), "laugh" to Face(Eye.happy, open = true), "yes" to Face(Eye.happy), "yes_fast" to Face(Eye.happy, lively = true),
    "no" to Face(Eye.closed, shakes = true), "impatient" to Face(Eye.closed, lively = true), "mmh" to Face(Eye.closed),
)

/** The dashboard's small drawings of the duck's face. They are only pictures: an expression without one gets the plain face. */
@Composable
fun FaceArt(name: String, modifier: Modifier = Modifier) {
    val line = if (Theme.isDark) hex(0xF1F6F1) else Ink
    Canvas(modifier.semantics { hideFromAccessibility() }) {
        val k = min(size.width / 42, size.height / 35)
        withTransform({ translate((size.width - 42 * k) / 2, (size.height - 35 * k) / 2); scale(k, k, Offset.Zero) }) { face(faces[name] ?: plain, line) }
    }
}

private val Ink = hex(0x2A2622)
private val thin = Stroke(1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun poly(vararg at: Pair<Int, Int>) = Path().apply { at.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat()) }; close() }
private fun DrawScope.shape(path: Path, fill: Color) { drawPath(path, fill); drawPath(path, Ink, style = thin) }

private fun DrawScope.face(look: Face, line: Color) {
    rotate(look.tilt, Offset(21f, 18f)) {
        shape(Path().apply { moveTo(5f, 20f); lineTo(5f, 18f); cubicTo(5f, 9f, 10f, 5f, 19f, 5f); lineTo(23f, 5f); cubicTo(32f, 5f, 37f, 9f, 37f, 18f); lineTo(37f, 20f); close() }, hex(0xFFEFD0))
        shape(Path().apply { moveTo(10f, 20f); cubicTo(10f, 12f, 14f, 8f, 21f, 8f); cubicTo(28f, 8f, 32f, 12f, 32f, 20f); close() }, hex(0x404348))
        drawCircle(hex(0xFFB31C), 5.4f, Offset(21f, 14.4f))
        eye(look)
        if (look.open) shape(poly(6 to 20, 36 to 20, 34 to 27, 8 to 27), hex(0x4B2B1A))
        shape(poly(4 to 20, 38 to 20, 38 to 23, 4 to 23), hex(0xFFA51B))
        shape(if (look.open) poly(6 to 27, 36 to 27, 33 to 30, 9 to 30) else poly(5 to 23, 37 to 23, 34 to 27, 8 to 27), hex(0xFF9624))
    }
    if (look.glance) drawPath(
        Path().apply { moveTo(34f, 5f); quadraticTo(35f, 1f, 38f, 3f); quadraticTo(41f, 5f, 37f, 8f); lineTo(37f, 9f); moveTo(37f, 12f); lineTo(37.01f, 12f) },
        line, style = Stroke(1.9f, cap = StrokeCap.Round),
    )
    if (look.lively) for ((a, b) in listOf(Offset(4f, 10f) to Offset(1f, 8f), Offset(7f, 7f) to Offset(5f, 3f), Offset(38f, 10f) to Offset(41f, 8f), Offset(35f, 7f) to Offset(37f, 3f))) {
        drawLine(hex(0xEC9800), a, b, 2f, StrokeCap.Round)
    }
    if (look.tear) drawPath(Path().apply { moveTo(36f, 17f); cubicTo(28f, 25f, 37f, 26f, 37f, 21f); close() }, hex(0x57AFEA))
    if (look.shakes) drawPath(
        Path().apply { moveTo(3f, 11f); quadraticTo(-1f, 17f, 2f, 20f); moveTo(39f, 11f); quadraticTo(43f, 17f, 40f, 20f) },
        line, style = Stroke(1.6f, cap = StrokeCap.Round),
    )
}
private fun DrawScope.eye(look: Face) {
    fun stroke(make: Path.() -> Unit) = drawPath(Path().apply(make), Ink, style = thin)
    when (look.eye) {
        Eye.happy -> stroke { moveTo(18f, 15f); quadraticTo(21f, 9f, 24f, 15f) }
        Eye.closed -> stroke { moveTo(18f, 14.5f); lineTo(24f, 14.5f) }
        Eye.sad -> stroke { moveTo(18f, 13f); quadraticTo(21f, 18f, 24f, 13f) }
        Eye.angry -> stroke { moveTo(18f, 12f); lineTo(23f, 15f); lineTo(18f, 17f) }
        Eye.plain -> {
            drawCircle(hex(0x121518), 3.4f, Offset(if (look.glance) 22.4f else 21f, 14.4f))
            drawOval(Color.White, Offset(21.35f, 11.85f), Rect(0f, 0f, 2.3f, 2.3f).size)
        }
    }
}
