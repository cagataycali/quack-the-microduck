package technology.tiny.quack.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.CareHealth
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

@Composable
fun HealthPage(care: Care) = CarePage(care, CareTopic.health) {
    Reading(care, "robot.health", every = if (care.isBluetooth) null else 5) { json ->
        val h = CareHealth.read(json)
        // The management link can still answer when the duck itself is out of reach. "Is well" would then promise too much.
        val apart = care.apart
        if (apart != null) Section { row(apart.title, apart.text, sign = "wifi.slash") }
        else if (!care.calm.live.online) Section { row("${care.name} is offline", "These numbers come from its settings program and may be old.", sign = "wifi.slash") }
        else Section {
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    val bad = h.degraded || h.healthy == false
                    Icon(symbol(if (bad) "exclamationmark.triangle.fill" else "heart.fill"), null, tint = if (h.degraded) Theme.amber else if (bad) Theme.stop else Theme.green)
                    Text(verdict(care, h), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Section("Power") {
            val percent = h.percent
            if (percent == null) fact("Battery", null) else item {
                Column(Modifier.padding(rowRoom), Arrangement.spacedBy(10.dp)) {
                    FactRow("Battery", "${percent.roundedInt()}%" + (h.volts?.let { " · ${CareWords.fixed(it, 2)} V" } ?: ""))
                    LinearProgressIndicator(
                        { (percent / 100).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth().clearAndSetSemantics {},
                        color = if (percent < 15) Theme.stop else if (percent < 30) Theme.amber else Theme.green, trackColor = Theme.base, drawStopIndicator = {},
                    )
                }
            }
        }
        Section("Temperature") {
            fact("Warmest motor", h.hottestC?.let { CareWords.number(it, "°C") + if (h.hottest.isEmpty()) "" else " · " + CareWords.spoken(h.hottest) })
            fact("Board", h.boardC?.let { CareWords.number(it, "°C") })
            h.slowed?.let { level -> fact("Board speed", if (level == 0) "Full" else h.gigahertz?.let { "Slowed to ${CareWords.fixed(it, 1)} GHz" } ?: "Slowed down") }
        }
        if (h.hz != null || h.busText != null || h.balance != null || h.more.isNotEmpty()) Section("Nerves") {
            h.hz?.let { hz ->
                fact("Control loop", CareWords.number(hz, "Hz") + (h.targetHz?.let { " of ${CareWords.number(it)}" } ?: ""))
                fact("Late", h.late?.toString())
            }
            h.busText?.let { fact("Motor bus", it) }
            h.balance?.let { fact("Balance sensor", it) }
            more("More numbers", h.more)
        }
    }
}
private fun verdict(care: Care, h: CareHealth): String = when {
    h.degraded -> h.reason.ifEmpty { "It works, but a part of its hardware does not." }
    h.healthy == false -> h.reason.ifEmpty { "Something is wrong." }
    h.healthy == true -> "${care.name} is well"
    else -> "${care.name} did not say how it is."
}
