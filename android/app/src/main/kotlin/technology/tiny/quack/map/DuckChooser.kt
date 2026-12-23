package technology.tiny.quack.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Card
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Readings
import technology.tiny.quack.look.BatteryLabel
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.StatusDot
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.color
import technology.tiny.quack.look.monospacedDigit
import technology.tiny.quack.look.symbol

/** Asks which duck is meant where only one can be shown. `readings` adds the main readings of each duck. */
@Composable
fun DuckChooser(title: String, text: String, room: PaddingValues, readings: Boolean = false) {
    val ducks = LocalFlock.current.calm.ducks
    val none = ducks.isEmpty()
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PixelDuck(Modifier.size(56.dp))
            Spacer(Modifier.height(14.dp))
            Text(if (none) "Looking for your ducks" else title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(if (none) "Quack is connecting to the dashboard." else text, style = MaterialTheme.typography.bodyMedium, color = Theme.sub, textAlign = TextAlign.Center)
            Spacer(Modifier.height(22.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { for (duck in ducks) Choice(duck, readings) }
            if (none) CircularProgressIndicator(Modifier.padding(top = 12.dp))
        }
    }
}
@Composable
private fun Choice(duck: Duck, readings: Boolean) {
    val flock = LocalFlock.current
    val numbers by remember(duck.id) { derivedStateOf { flock.duck(duck.id)?.live?.let { live ->
        listOf(Readings.Value.loop, Readings.Value.temperature, Readings.Value.speed).mapNotNull { which -> Readings.value(which, live)?.let(which::words) }.joinToString(" · ")
    }.orEmpty() } }
    Card(Modifier.fillMaxWidth(), { AppModel.shared.show(duck.id) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(40.dp).background(duck.color.color, CircleShape).border(1.dp, Theme.line, CircleShape))
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text(duck.name, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(duck.live.online, warn = duck.mood.warn)
                    Text(duck.mood.text, style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
                }
                if (readings && numbers.isNotEmpty()) Text(numbers, style = MaterialTheme.typography.labelMedium.monospacedDigit(), color = Theme.sub)
            }
            BatteryLabel(if (duck.live.online) duck.battery else null, style = MaterialTheme.typography.bodyMedium)
            Icon(symbol("chevron.right"), null, tint = Theme.sub)
        }
    }
}
