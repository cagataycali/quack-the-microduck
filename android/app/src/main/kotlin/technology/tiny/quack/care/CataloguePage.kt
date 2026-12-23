package technology.tiny.quack.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.json
import technology.tiny.quack.look.Theme

/** What the robot itself finds. Only to read: whether a network fits is checked in a slot or under Moves. */
@Composable
internal fun CataloguePage(care: Care) {
    var text by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    CarePage(care, CareTopic.policies, "Robot's catalogue") {
        SearchField(text, "Search", search = { asked = text.trim().take(80) }) { text = it }
        if (asked.isEmpty()) Section { note("Search what the robot's own catalogue holds. To use something, open a slot or go to Moves, where it is checked first.") }
        else Reading(care, "policy.search", remember(asked) { json("query" to asked) }) { json ->
            val hits = json["models"].array.orEmpty()
            Section {
                if (hits.isEmpty()) note("No matches.")
                for (hit in hits) item {
                    Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(4.dp)) {
                        Text(hit["id"].string ?: "", style = MaterialTheme.typography.titleMedium)
                        hit["description"].string?.takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Theme.sub) }
                        Text("${hit["origin"].string ?: ""} · ${hit["likes"].int ?: 0} likes · ${hit["downloads"].int ?: 0} downloads", style = MaterialTheme.typography.bodySmall, color = Theme.sub)
                        // The robot names the page. Only its catalogue's own site is opened.
                        hit["preview"].string?.takeIf { it.startsWith("https://huggingface.co/") }?.let { link -> TextButton({ context.browse(link) }) { Text("Preview") } }
                    }
                }
            }
        }
    }
}
