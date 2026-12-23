package technology.tiny.quack.settings

import android.content.Intent
import android.icu.text.ListFormatter
import android.net.Uri
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import technology.tiny.quack.BuildConfig
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.SectionScope
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** Pages of this project on the web. */
object Links {
    private const val site = "https://cagataycali.github.io/quack-the-microduck/"
    const val guide = site + "android-app/"
    const val support = site + "android-support/"
    const val start = site + "android-support/#what-you-need-for-your-own-ducks"
    const val privacy = site + "android-privacy/"
    const val source = "https://github.com/cagataycali/quack-the-microduck"
    val version: String get() = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
}

/** The corners of a row in a list too long for a `Section`, which would build all its rows at once. */
internal fun rowShape(first: Boolean, last: Boolean): RoundedCornerShape {
    val top = if (first) Theme.radius else 6.dp
    val bottom = if (last) Theme.radius else 6.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

/** The groups of a page of settings, in one column that never gets wider than a line is good to read. */
@Composable
internal fun Groups(room: PaddingValues, modifier: Modifier = Modifier, gap: Dp = 24.dp, content: LazyListScope.() -> Unit) {
    val direction = LocalLayoutDirection.current
    BoxWithConstraints(modifier.imePadding()) {
        val start = room.calculateStartPadding(direction)
        val end = room.calculateEndPadding(direction)
        val side = ((maxWidth - start - end - 680.dp) / 2).coerceAtLeast(16.dp)
        LazyColumn(
            contentPadding = PaddingValues(start + side, room.calculateTopPadding() + 8.dp, end + side, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(gap), content = content,
        )
    }
}

/** Something went wrong, in the dashboard's words. */
@Composable
internal fun Trouble(text: String, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Icon(symbol("exclamationmark.triangle.fill"), null, tint = Theme.amberText)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Theme.amberText)
}

/** The way back to the scanner. The code is on the dashboard, under Settings → Phones. */
internal fun SectionScope.scanCode() = action("Scan a dashboard's code", "qrcode.viewfinder") { AppModel.shared.go(Screen.pair) }

/** Opens this app's page in the phone's own settings, where permissions are. */
@Composable
fun appSettings(): () -> Unit {
    val context = LocalContext.current
    return { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
}

/** Dates and times as this phone shows them. `parts` as in "EEEdMMMjm", where j is the hour with or without am and pm. */
@Composable
internal fun rememberDates(parts: String): (Instant) -> String {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val hours = if (DateFormat.is24HourFormat(context)) "H" else "h"
    return remember(parts, locale, hours) {
        val format = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, parts.replace("j", hours)), locale).withZone(ZoneId.systemDefault());
        { format.format(it) }
    }
}
/** "Pip, Sunny, and Olive" */
internal fun List<String>.together(): String = ListFormatter.getInstance().format(this)
