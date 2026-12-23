package technology.tiny.quack.wear

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import technology.tiny.quack.kit.WristModel
import technology.tiny.quack.look.QuackColors
import technology.tiny.quack.look.QuackLook
import technology.tiny.quack.look.Rounded

val LocalWatch = staticCompositionLocalOf<WristModel> { error("Only inside the watch app") }

/** Text styles of the watch. They grow with the person's text size. */
object WatchFont {
    val name: TextStyle @Composable get() = MaterialTheme.typography.titleLarge.copy(fontFamily = Rounded, fontWeight = FontWeight.ExtraBold)
    val title: TextStyle @Composable get() = MaterialTheme.typography.titleMedium.copy(fontFamily = Rounded, fontWeight = FontWeight.Bold)
    val body: TextStyle @Composable get() = MaterialTheme.typography.bodyLarge
    val label: TextStyle @Composable get() = MaterialTheme.typography.labelMedium
    val small: TextStyle @Composable get() = MaterialTheme.typography.bodySmall
    val stop: TextStyle @Composable get() = MaterialTheme.typography.titleMedium.copy(fontFamily = Rounded, fontWeight = FontWeight.ExtraBold)
}

/** Quack's own colours for the parts that come from Wear Material. A watch is always dark. */
@Composable
fun WatchTheme(content: @Composable () -> Unit) {
    val c = QuackColors.dark
    val colors = ColorScheme(
        primary = c.green, primaryDim = c.green, primaryContainer = c.mint, onPrimary = c.onGreen, onPrimaryContainer = c.ink,
        secondary = c.green, secondaryDim = c.green, secondaryContainer = c.mint, onSecondary = c.onGreen, onSecondaryContainer = c.ink,
        tertiary = c.amber, tertiaryDim = c.amber, tertiaryContainer = c.cream, onTertiary = c.onGreen, onTertiaryContainer = c.amberText,
        surfaceContainerLow = c.paper, surfaceContainer = c.base, surfaceContainerHigh = c.line,
        onSurface = c.ink, onSurfaceVariant = c.sub, outline = c.sub, outlineVariant = c.line,
        background = Color.Black, onBackground = c.ink,
        error = c.stop, errorDim = c.stop, errorContainer = c.stop, onError = Color.White, onErrorContainer = Color.White,
    )
    MaterialTheme(colorScheme = colors) { QuackLook(dark = true, content = content) }
}
