package technology.tiny.quack.look

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import kotlin.math.min
import kotlin.math.round
import kotlin.random.Random
import kotlinx.coroutines.delay
import technology.tiny.quack.kit.Shell

/**
 * The logo: the dashboard's pixel duck. Crisp at any size, still by default.
 *
 * @param shell the duck's own colour; without one it is the cream duck of the logo
 * @param animated blinks and quacks by itself now and then, unless animations are switched off
 * @param quacks raise it to make the duck quack once, for example on a tap
 * @param bust also draws the neck and body, as on the app icon, for places where it looks over an edge
 * @param flat paints it in one colour with depth, for places that the system tints
 */
@Composable
fun PixelDuck(modifier: Modifier = Modifier, shell: Shell = Shell.cream, animated: Boolean = false, quacks: Int = 0, bust: Boolean = false, flat: Color? = null) {
    val art = if (bust) DuckPixels.bust else DuckPixels.head
    val still = reduceMotion()
    var open by remember { mutableStateOf(false) }
    var blink by remember { mutableStateOf(false) }
    var heard by remember { mutableIntStateOf(quacks) }

    suspend fun quack() {
        try {
            repeat(2) { open = true; delay(160); open = false; delay(120) }
        } finally { open = false }
    }
    LaunchedEffect(animated, still) {
        while (animated && !still) {
            delay(Random.nextLong(1800, 3600))
            blink = true
            try { delay(130) } finally { blink = false }
            if (Random.nextInt(3) == 0) quack()
        }
    }
    LaunchedEffect(quacks) { if (quacks != heard) { heard = quacks; quack() } }

    Spacer(
        modifier.aspectRatio(art.columns.toFloat() / art.rows).drawWithCache {
            // Whole pixels of the screen: no seams and no blur between the squares.
            val cell = min(size.width / art.columns, size.height / art.rows)
            val left = (size.width - cell * art.columns) / 2
            val top = (size.height - cell * art.rows) / 2
            val layers = art.runs(open, blink).map { (ink, runs) ->
                val path = Path()
                for (run in runs) {
                    path.addRect(Rect(round(left + run.x * cell), round(top + run.y * cell), round(left + (run.x + run.count) * cell), round(top + (run.y + 1) * cell)))
                }
                path to (flat?.copy(alpha = flat.alpha * ink.depth) ?: ink.color(shell))
            }
            onDrawBehind { for ((path, color) in layers) drawPath(path, color) }
        },
    )
}

/** The squares of the duck. `scripts/icon.py` draws the app icon from these same rows. */
class DuckPixels private constructor(under: List<String>) {
    enum class Ink(val letter: Char, /** How strong this part is where the system paints everything in one colour. */ val depth: Float) {
        line('o', 0f), shell('w', 1f), shade('s', 0.78f), brow('v', 0.2f), visor('g', 0.2f), pupil('p', 0.08f), glint('x', 1f),
        light('l', 1f), amber('a', 0.8f), deep('d', 0.6f);

        fun color(of: Shell): Color = when (this) {
            line -> hex(0x1B1D2B)
            brow -> hex(if (of == Shell.graphite) 0x1D1E22 else 0x25272B)
            visor -> hex(if (of == Shell.graphite) 0x26272B else 0x33353A)
            pupil -> hex(0x121415)
            glint -> Color.White
            light -> hex(0xFFC24D)
            amber -> hex(0xFF9A0F)
            deep -> hex(0xD46A00)
            shell -> when (of) { Shell.cream -> hex(0xFFFAF0); Shell.sky -> hex(0xB4E0F8); Shell.lavender -> hex(0xDACEF9); Shell.graphite -> hex(0x74767F) }
            shade -> when (of) { Shell.cream -> hex(0xF2E3C3); Shell.sky -> hex(0x86C9EE); Shell.lavender -> hex(0xBBA8EC); Shell.graphite -> hex(0x585A62) }
        }
    }
    class Run(val x: Int, val y: Int, val count: Int)

    val columns = under[0].length
    val rows = under.size
    /** The beak's lower half moves down by one square when it opens; what is under it shows as the open mouth. */
    private val poses: List<List<Pair<Ink, List<Run>>>> = (0..3).map { pose ->
        val grid = under.map(String::toCharArray)
        if (pose and 2 != 0) for ((y, row) in eyelid) for ((x, ink) in row) grid[y][x] = ink
        jaw.forEachIndexed { y, row -> row.forEachIndexed { x, ink -> if (ink != '.') grid[jawTop + y + (pose and 1)][x] = ink } }
        val found = Ink.entries.associateWith { mutableListOf<Run>() }
        grid.forEachIndexed { y, row ->
            var x = 0
            while (x < row.size) {
                var end = x + 1
                while (end < row.size && row[end] == row[x]) end++
                Ink.entries.firstOrNull { it.letter == row[x] }?.let { found.getValue(it).add(Run(x, y, end - x)) }
                x = end
            }
        }
        found.filterValues { it.isNotEmpty() }.toList()
    }
    fun runs(open: Boolean = false, blink: Boolean = false): List<Pair<Ink, List<Run>>> = poses[(if (open) 1 else 0) + if (blink) 2 else 0]

    /** The same as a picture, for notifications and widgets: `cell` pixels for each square. */
    fun bitmap(cell: Int, shell: Shell = Shell.cream, flat: Color? = null): Bitmap {
        val picture = Bitmap.createBitmap(columns * cell, rows * cell, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        val paint = Paint()
        for ((ink, runs) in runs()) {
            paint.color = (flat?.copy(alpha = flat.alpha * ink.depth) ?: ink.color(shell)).toArgb()
            for (run in runs) canvas.drawRect((run.x * cell).toFloat(), (run.y * cell).toFloat(), ((run.x + run.count) * cell).toFloat(), ((run.y + 1) * cell).toFloat(), paint)
        }
        return picture
    }

    companion object {
        // head
        private val headRows = listOf(
            ".......ooooooo.............",
            ".....oowwwwwwwoooo.........",
            "....owwwwwwwwwwwwwoooo.....",
            "...owwwwwwwwwwwwwwwwwwoo...",
            "..oswwwwwwwwwwvvvvvvvvwwo..",
            ".ossswwwwwwwwwgggglllgggso.",
            ".osssswwwwwwwggggaaallgggso",
            ".ossssswwwwwggggaappxllggso",
            "ossssssssssswgggdapppalggso",
            "oasssssssssswgggddpppaaggso",
            ".oaaaassssssgggggddaaagggso",
            ".oaaaassssssggggggdddgggllo",
            "..ooaaasssssgggggggoooooooo",
            "....oaaaasssgggoooo........",
            ".....ooddaaaaaa............",
            ".......oooooooo............",
            "...........................",
        )
        // jaw
        private val jaw = listOf(
            "...................lllllllo",
            "...............lllllllaaaao",
            "...............aaaaaddoooo.",
            "...............ooooooo.....",
        )
        // body
        private val bodyRows = listOf(
            ".........ovggggvo..........",
            ".........ovggggvo..........",
            ".........ovgggggo..........",
            "......oooovgggggooooo......",
            ".....owwwwwwwwwwwwwwwo.....",
            "....owwwwwwwwwwwwwwwwso....",
            "....owwwwwwwwwwwwwwwsso....",
            "....oswwwwwwwwwwwwwssso....",
            "....ossssssssssssssssso....",
            "....ossssssssssssssssso....",
            "....ossssssssssssssssso....",
        )
        private const val jawTop = 12
        /** The closed eye, drawn over the pupil: row, then column and ink. */
        private val eyelid = listOf(
            7 to listOf(18 to 'l', 19 to 'l', 20 to 'l'), 8 to listOf(18 to 'p', 19 to 'p', 20 to 'p'), 9 to listOf(18 to 'a', 19 to 'a', 20 to 'a'),
        )

        val head by lazy { DuckPixels(headRows) }
        val bust by lazy { DuckPixels(headRows.dropLast(1) + bodyRows) }
    }
}
