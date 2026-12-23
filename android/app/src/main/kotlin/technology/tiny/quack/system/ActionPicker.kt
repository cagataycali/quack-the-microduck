package technology.tiny.quack.system

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.RowLine
import technology.tiny.quack.kit.Order
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** One command to choose, under a heading. */
class Pick(val group: String, val title: String, val sign: String, val order: Order?)

/** A long list of commands to choose from, with a search. For a widget's buttons, a tile and an icon on the home screen. */
@Composable
fun ActionPicker(picks: List<Pick>, chosen: Order?, room: PaddingValues, modifier: Modifier = Modifier, head: String = "", choose: (Pick) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val groups = remember(picks, search) { picks.filter { search.isBlank() || it.title.contains(search.trim(), ignoreCase = true) }.groupBy { it.group } }
    LazyColumn(modifier, contentPadding = room) {
        if (head.isNotEmpty()) item("head") { Text(head, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Theme.sub) }
        if (picks.size > 12) item("search") {
            OutlinedTextField(
                search, { search = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), placeholder = { Text("Search") }, leadingIcon = { Icon(symbol("magnifyingglass"), null) },
                singleLine = true, shape = CircleShape, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        for ((group, some) in groups) {
            if (group.isNotEmpty()) item("group $group") { Text(group, Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Theme.green) }
            items(some, { "$group ${it.title} ${it.order?.json?.line}" }) { pick ->
                Column(Modifier.clickable(role = Role.Button) { choose(pick) }) {
                    RowLine(pick.title, sign = pick.sign, trailing = if (pick.order == chosen) ({ Icon(symbol("checkmark"), "Chosen", tint = Theme.green) }) else null)
                }
            }
        }
        if (groups.isEmpty()) item("none") { Text("Nothing is called “${search.trim()}”.", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge, color = Theme.sub) }
    }
}
