package technology.tiny.quack.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/**
 * A group of rows with a heading and an explanation, as in the phone's own settings. What `Section` in a List or Form is
 * on iPhone. Put it into a Column or an item of a LazyColumn. In a sheet, which is `Theme.paper` itself, take `Theme.base` as the colour.
 *
 *     Section("This app", footer = "The pace is what Drive starts with.") {
 *         choice("Driving pace", pace, Pace.entries, { it.title }) { pace = it }
 *         switch("Haptics", AppPreferences.haptics) { AppPreferences.haptics = it }
 *         row("Privacy", onClick = { path.push("privacy") { PrivacyPage() } })
 *         item { … anything … }
 *     }
 */
@Composable
fun Section(title: String = "", modifier: Modifier = Modifier, footer: String = "", color: Color = Theme.paper, content: SectionScope.() -> Unit) {
    val items = SectionScope().apply(content).items
    Column(modifier.fillMaxWidth()) {
        if (title.isNotEmpty()) Text(title, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Theme.green)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items.forEachIndexed { i, item ->
                val top = if (i == 0) Theme.radius else 6.dp
                val bottom = if (i == items.lastIndex) Theme.radius else 6.dp
                val shape = RoundedCornerShape(top, top, bottom, bottom)
                if (item.onClick != null) Surface(item.onClick, Modifier.fillMaxWidth(), item.enabled, shape, color, Theme.ink) { item.view() }
                else Surface(Modifier.fillMaxWidth(), shape, color, Theme.ink) { item.view() }
            }
        }
        if (footer.isNotEmpty()) Text(footer, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), style = MaterialTheme.typography.bodySmall, color = Theme.sub)
    }
}

class SectionScope internal constructor() {
    internal class Item(val onClick: (() -> Unit)?, val enabled: Boolean, val view: @Composable () -> Unit)
    internal val items = mutableListOf<Item>()

    /** Anything on a row of its own. */
    fun item(onClick: (() -> Unit)? = null, enabled: Boolean = true, view: @Composable () -> Unit) { items += Item(onClick, enabled, view) }

    /**
     * One line, with more under it when there is more to say. With `onClick` it leads somewhere and shows an arrow, unless
     * `trailing` shows something else.
     */
    fun row(
        title: String, detail: String = "", sign: String? = null, value: String = "", color: Color? = null, enabled: Boolean = true, onClick: (() -> Unit)? = null,
        leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
    ) = item(onClick, enabled) {
        RowLine(title, detail, sign, value, color, leading, Modifier.alpha(if (enabled) 1f else 0.5f), trailing ?: if (onClick == null) null else ({ Icon(symbol("chevron.right"), null, tint = Theme.sub) }))
    }

    /** Does something here and now, such as "Add a duck". Green, or red when it takes something away. */
    fun action(title: String, sign: String? = null, danger: Boolean = false, enabled: Boolean = true, detail: String = "", onClick: () -> Unit) = item(onClick, enabled) {
        val color = if (danger) MaterialTheme.colorScheme.error else Theme.green
        RowLine(title, detail, sign, color = color, modifier = Modifier.alpha(if (enabled) 1f else 0.5f))
    }

    /** Opens a page in the browser. */
    fun link(title: String, address: String, detail: String = "", sign: String? = null) = item {
        val open = LocalUriHandler.current
        Surface({ open.openUri(address) }, color = Color.Transparent) { RowLine(title, detail, sign) { Icon(symbol("arrow.up.right"), "Opens in the browser", Modifier.size(18.dp), tint = Theme.sub) } }
    }

    fun switch(title: String, on: Boolean, detail: String = "", sign: String? = null, enabled: Boolean = true, change: (Boolean) -> Unit) = item {
        RowLine(title, detail, sign, modifier = Modifier.toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = change).alpha(if (enabled) 1f else 0.5f)) { Switch(on, null, enabled = enabled) }
    }

    /** One of a few. The list opens on the row. */
    fun <T> choice(title: String, now: T, all: List<T>, name: (T) -> String, detail: String = "", sign: String? = null, enabled: Boolean = true, choose: (T) -> Unit) = item {
        var open by remember { mutableStateOf(false) }
        Surface({ open = true }, enabled = enabled, color = Color.Transparent, contentColor = Theme.ink) {
            RowLine(title, detail, sign, name(now), modifier = Modifier.alpha(if (enabled) 1f else 0.5f)) {
                Icon(symbol("chevron.down"), null, tint = Theme.sub)
                DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
                    for (one in all) DropdownMenuItem({ Text(name(one)) }, { open = false; choose(one) }, trailingIcon = if (one == now) ({ Icon(symbol("checkmark"), "Chosen", tint = Theme.green) }) else null)
                }
            }
        }
    }
}

/** The inside of a row: a sign, a title with details under it, a value and something at the end. */
@Composable
fun RowLine(
    title: String, detail: String = "", sign: String? = null, value: String = "", color: Color? = null, leading: (@Composable () -> Unit)? = null, modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (leading != null) leading() else if (sign != null) Icon(symbol(sign), null, tint = color ?: Theme.sub)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = color ?: Theme.ink)
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
        }
        if (value.isNotEmpty()) Text(value, Modifier.widthIn(max = 180.dp), style = MaterialTheme.typography.bodyMedium, color = Theme.sub, textAlign = TextAlign.End)
        if (trailing != null) trailing()
    }
}
