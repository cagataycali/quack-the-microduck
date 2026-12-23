package technology.tiny.quack.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import technology.tiny.quack.look.LocalQuackColors
import technology.tiny.quack.look.QuackColors
import technology.tiny.quack.look.QuackLook
import technology.tiny.quack.look.Rounded
import technology.tiny.quack.look.Theme
import technology.tiny.quack.settings.AppPreferences

/** Material 3 in Quack's own colours, for the whole app. Never the wallpaper's: green, amber and red mean something here. */
@Composable
fun QuackTheme(dark: Boolean = isDark(), content: @Composable () -> Unit) = QuackLook(dark) { Material(content) }

/** Light or dark as the person chose it in Settings. */
@Composable
fun isDark(): Boolean = when (AppPreferences.appearance) {
    AppPreferences.Appearance.system -> isSystemInDarkTheme()
    AppPreferences.Appearance.light -> false
    AppPreferences.Appearance.dark -> true
}

/** Everything inside is dark, for controls over a camera picture, whatever the rest of the app is. */
@Composable
fun DarkInside(on: Boolean = true, content: @Composable () -> Unit) {
    if (!on || Theme.isDark) content() else CompositionLocalProvider(LocalQuackColors provides QuackColors.dark) { Material(content) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Material(content: @Composable () -> Unit) {
    val colors = Theme.colors
    MaterialExpressiveTheme(remember(colors) { scheme(colors) }, MotionScheme.expressive(), shapes, letters, content)
}

private fun scheme(c: QuackColors): ColorScheme {
    val much = c.ink.copy(alpha = 0.08f).compositeOver(c.base)
    val base = if (c.dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c.green, onPrimary = c.onGreen, primaryContainer = c.mint, onPrimaryContainer = c.ink, inversePrimary = if (c.dark) QuackColors.light.green else QuackColors.dark.green,
        secondary = c.green, onSecondary = c.onGreen, secondaryContainer = c.mint, onSecondaryContainer = c.ink,
        tertiary = c.amberText, onTertiary = if (c.dark) QuackColors.light.ink else Color.White, tertiaryContainer = c.cream, onTertiaryContainer = c.ink,
        error = if (c.dark) Color(0xFFFF8A80) else c.stop, onError = if (c.dark) QuackColors.light.ink else Color.White,
        errorContainer = c.stop.copy(alpha = if (c.dark) 0.3f else 0.12f).compositeOver(c.paper), onErrorContainer = c.ink,
        background = c.stage, onBackground = c.ink, surface = c.stage, onSurface = c.ink, surfaceVariant = c.base, onSurfaceVariant = c.sub, surfaceTint = c.green,
        inverseSurface = c.ink, inverseOnSurface = c.paper, outline = c.sub, outlineVariant = c.line, scrim = Color.Black,
        surfaceBright = c.paper, surfaceDim = c.stage,
        surfaceContainerLowest = c.paper, surfaceContainerLow = c.paper, surfaceContainer = c.paper, surfaceContainerHigh = c.base, surfaceContainerHighest = much,
    )
}

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(Theme.radius), extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Titles are rounded, everything else is the system's font. What the iPhone app calls its styles is here:
 *
 *     largeTitle  headlineLarge      headline     titleMedium     footnote   bodySmall
 *     title       headlineMedium     body         bodyLarge       caption    labelMedium
 *     title2      headlineSmall      callout      bodyLarge       caption2   labelSmall
 *     title3      titleLarge         subheadline  bodyMedium
 */
private val letters: Typography = run {
    fun title(size: Int, line: Int, weight: FontWeight = FontWeight.Bold) = TextStyle(fontFamily = Rounded, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)
    fun text(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)
    Typography(
        displayLarge = title(52, 60), displayMedium = title(44, 52), displaySmall = title(36, 44),
        headlineLarge = title(32, 40), headlineMedium = title(28, 34), headlineSmall = title(24, 30),
        titleLarge = title(21, 27), titleMedium = title(17, 23), titleSmall = title(15, 20),
        bodyLarge = text(16, 23), bodyMedium = text(14, 20), bodySmall = text(13, 18),
        labelLarge = text(14, 20, FontWeight.Medium), labelMedium = text(12, 16, FontWeight.Medium), labelSmall = text(11, 15, FontWeight.Medium),
    )
}

/** For the few places of one height, where bigger words would be cut off. Everywhere else words grow as the person wants. */
@Composable
fun LimitedText(most: Float = 1.3f, content: @Composable () -> Unit) {
    val now = LocalDensity.current
    if (now.fontScale <= most) content() else CompositionLocalProvider(LocalDensity provides Density(now.density, most), content = content)
}
