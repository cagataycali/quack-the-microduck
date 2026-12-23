package technology.tiny.quack.flock

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Sense
import technology.tiny.quack.look.DuckBadge
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** Finds everything the app can do, and every duck, move, sound, expression and place. */
@Composable
internal fun FlockSearch(query: String, type: (String) -> Unit, room: PaddingValues, close: () -> Unit, edit: (String) -> Unit, add: () -> Unit) {
    val flock = LocalFlock.current
    val hand = LocalFocusManager.current
    val side = LocalLayoutDirection.current
    val field = remember { FocusRequester() }
    var asking by remember { mutableStateOf<Found?>(null) }
    val words by rememberUpdatedState(query)
    val finds = remember(flock) { FlockFinds(AppModel.shared, flock, edit, add) }
    // Built again only when the words, the ducks or what they do change, not with every reading.
    val groups by remember(finds) { derivedStateOf { finds.of(words) } }
    BackHandler { close() }
    // The names of places only come while somebody watches the map.
    DisposableEffect(flock) { flock.watch("flock search", Sense.map); onDispose { flock.watch("flock search", null) } }
    LaunchedEffect(Unit) { if (query.isEmpty()) field.requestFocus() }

    // It lies over the page, so no finger may reach what is under it.
    Column(
        Modifier.fillMaxSize().background(Theme.stage).pointerInput(Unit) {}.padding(top = room.calculateTopPadding() + 4.dp, start = room.calculateStartPadding(side), end = room.calculateEndPadding(side)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val column = Modifier.widthIn(max = 840.dp).fillMaxWidth()
        Surface(column.padding(horizontal = 16.dp), RoundedCornerShape(28.dp), Theme.paper, Theme.ink) {
            Row(Modifier.heightIn(min = 52.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(symbol("arrow.left"), "Close the search", tint = Theme.sub) }
                BasicTextField(
                    query, type, Modifier.weight(1f).focusRequester(field).semantics { contentDescription = "Search ducks, moves, places and settings" }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Theme.ink), cursorBrush = SolidColor(Theme.green),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { hand.clearFocus() }),
                    decorationBox = { inner -> Box { if (query.isEmpty()) Text("Ducks, moves, places, settings", style = MaterialTheme.typography.bodyLarge, color = Theme.sub, maxLines = 1, overflow = TextOverflow.Ellipsis); inner() } },
                )
                if (query.isNotEmpty()) IconButton({ type(""); field.requestFocus() }) { Icon(symbol("xmark"), "Clear", tint = Theme.sub) }
            }
        }
        if (groups.isEmpty()) {
            if (flock.connection != Flock.Connection.open) Unavailable("Not connected", "wifi.slash", text = "Ducks, moves and places can be found once the dashboard answers.", room = PaddingValues(bottom = room.calculateBottomPadding()))
            else Unavailable("No matches", "magnifyingglass", text = "Try a duck's name, a move, or a word like “battery” or “Wi-Fi”.", room = PaddingValues(bottom = room.calculateBottomPadding()))
        } else LazyColumn(column, contentPadding = PaddingValues(top = 8.dp, bottom = room.calculateBottomPadding() + 16.dp)) {
            for ((kind, rows) in groups) {
                item(kind) { Text(kind.title, Modifier.padding(start = 24.dp, top = 16.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Theme.green) }
                // A place and a duck may share a name, and two places as well.
                items(rows) { row -> Line(row) { hand.clearFocus(); if (row.question == null) row.run() else asking = row } }
            }
        }
    }
    asking?.let { row -> Question(row.title, row.question.orEmpty(), "Play now", { asking = null }) { row.run() } }
}

@Composable
private fun Line(row: Found, choose: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = choose).heightIn(min = 60.dp).padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    if (row.shell != null) DuckBadge(row.shell, 40.dp)
    else Box(Modifier.size(40.dp).background(Theme.mint, RoundedCornerShape(12.dp)), Alignment.Center) { Icon(symbol(row.sign), null, Modifier.size(22.dp), tint = Theme.green) }
    Column(Modifier.weight(1f)) {
        Text(row.title, style = MaterialTheme.typography.bodyLarge, color = Theme.ink)
        if (row.detail.isNotEmpty()) Text(row.detail, style = MaterialTheme.typography.bodySmall, color = Theme.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Icon(symbol(if (row.question == null) "chevron.right" else "play.fill"), null, Modifier.size(20.dp), tint = Theme.sub.copy(alpha = 0.7f))
}
