package technology.tiny.quack.look

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import technology.tiny.quack.kit.Shell

/** Quack's look, the dashboard's own colours: paper and mint, green for go, the duck's amber, red only for Stop. */
@Immutable
class QuackColors(
    val dark: Boolean,
    val green: Color, val onGreen: Color, val mint: Color,
    val amber: Color, val amberText: Color, val cream: Color,
    val stop: Color,
    val ink: Color, val sub: Color,
    val paper: Color, val base: Color, val stage: Color, val line: Color,
    /** Behind words that float over a moving picture, so they stay readable on a white wall and in a dark room. */
    val pane: Color, val faint: Color,
) {
    companion object {
        val light = QuackColors(
            dark = false,
            green = hex(0x008249), onGreen = hex(0xFFFFFF), mint = hex(0xE4F5EB),
            amber = hex(0xE89306), amberText = hex(0x875200), cream = hex(0xFFF6DF),
            stop = hex(0xBE2A2A),
            ink = hex(0x171C1A), sub = hex(0x626C66),
            paper = hex(0xFFFFFF), base = hex(0xF5F7F5), stage = hex(0xF3F6F3), line = hex(0xDEE3DF),
            pane = hex(0xFFFFFF).copy(alpha = 0.84f), faint = hex(0x14201B).copy(alpha = 0.72f),
        )
        val dark = QuackColors(
            dark = true,
            green = hex(0x48D98C), onGreen = hex(0x101B15), mint = hex(0x153C2B),
            amber = hex(0xFFB92E), amberText = hex(0xFFCD69), cream = hex(0x392F19),
            stop = hex(0xD33B3B),
            ink = hex(0xF1F6F1), sub = hex(0xADB7B0),
            paper = hex(0x181C1A), base = hex(0x212724), stage = hex(0x111714), line = hex(0x313934),
            pane = hex(0x0B1512).copy(alpha = 0.72f), faint = hex(0xF1F6F1).copy(alpha = 0.72f),
        )
    }
}

/** The watch is always dark, and so is whoever forgets to say. */
val LocalQuackColors = staticCompositionLocalOf { QuackColors.dark }

/** `Theme.green` in any composable. Where nothing is composed, such as in a draw block, keep `Theme.colors` before it. */
object Theme {
    val colors: QuackColors @Composable @ReadOnlyComposable get() = LocalQuackColors.current
    val isDark: Boolean @Composable @ReadOnlyComposable get() = colors.dark
    val green: Color @Composable @ReadOnlyComposable get() = colors.green
    val onGreen: Color @Composable @ReadOnlyComposable get() = colors.onGreen
    val mint: Color @Composable @ReadOnlyComposable get() = colors.mint
    val amber: Color @Composable @ReadOnlyComposable get() = colors.amber
    val amberText: Color @Composable @ReadOnlyComposable get() = colors.amberText
    val cream: Color @Composable @ReadOnlyComposable get() = colors.cream
    val stop: Color @Composable @ReadOnlyComposable get() = colors.stop
    val ink: Color @Composable @ReadOnlyComposable get() = colors.ink
    val sub: Color @Composable @ReadOnlyComposable get() = colors.sub
    val paper: Color @Composable @ReadOnlyComposable get() = colors.paper
    val base: Color @Composable @ReadOnlyComposable get() = colors.base
    val stage: Color @Composable @ReadOnlyComposable get() = colors.stage
    val line: Color @Composable @ReadOnlyComposable get() = colors.line
    val pane: Color @Composable @ReadOnlyComposable get() = colors.pane
    val faint: Color @Composable @ReadOnlyComposable get() = colors.faint

    /** Corner radius of cards. */
    val radius = 20.dp
    /** The room beside everything on a screen, and between two cards. */
    val edge = 16.dp
    val gap = 14.dp
}

/** Gives everything inside it Quack's colours. */
@Composable
fun QuackLook(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalQuackColors provides if (dark) QuackColors.dark else QuackColors.light, content = content)
}

/** `hex(0x008249)` */
fun hex(rgb: Int): Color = Color(0xFF000000 or rgb.toLong())

/** For titles and names. Android has no rounded letters of its own on every phone. Anything Nunito lacks comes from the system. */
val Rounded = FontFamily(
    listOf(FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold).map {
        Font(R.font.nunito, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

/** The duck's own colour. */
val Shell.color: Color
    get() = when (this) {
        Shell.cream -> hex(0xFFEFD0)
        Shell.sky -> hex(0x86C9EE)
        Shell.lavender -> hex(0xC1B0EE)
        Shell.graphite -> hex(0x44454A)
    }
/** What Swift calls `name`, which every Kotlin enum has already. */
val Shell.title: String get() = name.replaceFirstChar(Char::uppercase)

/** The person has switched animations off. Things that move by themselves then stand still. */
@Composable
fun reduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}
