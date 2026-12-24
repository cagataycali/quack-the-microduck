package technology.tiny.quack.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.kit.CareNet
import technology.tiny.quack.kit.CareNetwork
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.CareWords
import technology.tiny.quack.kit.DuckForm
import technology.tiny.quack.kit.Mode
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.json
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** The network somebody wants to join. Without one, they type its name. */
private class Joining(val network: CareNetwork?)

@Composable
fun WifiPage(care: Care) {
    var joining by retain { mutableStateOf<Joining?>(null) }
    val sure = rememberSure()
    val net = care.last("net.status")?.let(CareNet::read)
    val found = care.last("net.scan")?.let(CareNetwork::list)
    val busy = care.isBusy(CareTopic.wifi)
    CarePage(care, CareTopic.wifi) {
        Reading(care, "net.status") {
            if (net != null) Section("Now") {
                fact("Network", if (net.joining.isNotEmpty()) "Joining ${net.joining}…" else net.ssid.ifEmpty { CareWords.spoken(net.state) })
                fact("Signal", net.signal?.let { "${it.roundedInt()}%" })
                fact("Address", net.address)
                if (net.mac.isNotEmpty()) fact("Hardware address", net.mac)
                val ip = net.ip4; val links = care.links
                if (care.calm.away) note("On another Wi-Fi. You reach it over the internet, so it answers a little later.", "globe")
                // An address of that other network leads nowhere from here.
                else if (ip != null && links != null && !links.locked && links.host != ip) action("Use $ip for this duck", enabled = !busy) { sure.value = care.moving(to = ip, from = links.host) }
            }
        }
        JobNote(care, CareTopic.wifi)
        Section("Networks it sees", footer = care.near) {
            for (network in found.orEmpty()) item { NetworkRow(network, net?.ssid ?: "", care.isNear && !busy, { joining = Joining(network) }) { sure.value = care.forgetting(network, net?.ssid ?: "") } }
            if (found?.isEmpty() == true) note("It sees no networks.")
            action(if (found == null) "Find networks" else "Look again", "arrow.clockwise", enabled = !busy) {
                care.run("Looking for networks", on = CareTopic.wifi) { if (CareNetwork.list(care.ask("net.scan")).isEmpty()) "It sees no networks" else "" }
            }
            action("Join another network…", "plus", enabled = care.isNear && !busy) { joining = Joining(null) }
        }
    }
    SureSheet(sure)
    joining?.let { JoinSheet(care, it.network, { joining = null }, care::join) }
}

@Composable
private fun NetworkRow(network: CareNetwork, now: String, enabled: Boolean, join: () -> Unit, forget: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val inUse = network.ssid == now && now.isNotEmpty()
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Icon(symbol("wifi"), null, Modifier.alpha((network.signal / 100).toFloat().coerceIn(0.3f, 1f)), tint = Theme.green)
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(network.ssid.ifEmpty { "Hidden network" }, style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(if (inUse) "In use" else if (network.saved) "Saved" else null, if (network.open) "Open" else null, "${network.signal.roundedInt()}%").joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = Theme.sub,
            )
        }
        if (network.ssid != now && network.ssid.isNotEmpty()) RowButton("Join", enabled, join)
        if (network.saved) IconButton({ menu = true }, enabled = enabled) {
            Icon(symbol("ellipsis"), "More for ${network.ssid}")
            DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(16.dp), containerColor = Theme.paper) {
                DropdownMenuItem({ Text("Forget") }, { menu = false; forget() }, leadingIcon = { Icon(symbol("trash"), null) })
            }
        } else Spacer(Modifier) // The buttons end where they would without a menu beside them.
    }
}

private fun Care.join(ssid: String, password: String) = run("Joining $ssid", on = CareTopic.wifi) {
    val answer = ask("net.connect", if (password.isEmpty()) json("ssid" to ssid) else json("ssid" to ssid, "psk" to password))
    val net = try { CareNet.read(ask("net.status")) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    refresh()
    if (net != null && net.ssid == ssid && net.joining.isEmpty() && net.ip4 != null) "Joined $ssid"
    else if (answer["started"].bool == true) CareWords.away else "It is still joining. Pull down in a moment to see its address."
}
private fun Care.forgetting(network: CareNetwork, now: String): Sure {
    val inUse = network.ssid == now
    return Sure(
        "Forget ${network.ssid}?",
        if (inUse) "$name uses this network now. It will leave the dashboard, and Quack loses it until it joins a network again over Bluetooth." else "To use it again, the robot needs its password again.",
        "Forget", "wifi.slash", first = if (inUse) "I can reach it over Bluetooth" else null,
    ) {
        run("Forgetting ${network.ssid}", on = CareTopic.wifi) {
            val answer = ask("net.forget", json("ssid" to network.ssid))
            look("net.scan")
            refresh()
            if (answer["started"].bool == true) CareWords.away else "Forgot ${network.ssid}"
        }
    }
}
/** The robot got a new address: the dashboard should look for it there. */
private fun Care.moving(to: String, from: String) = Sure("Use $to?", "The dashboard connects to $name at its new address and forgets the old one.", "Use it", "network", danger = false) {
    run("Changing the address", on = CareTopic.wifi) {
        val api = desk.flock.api
        val now = api.duckRecords().firstOrNull { it.id == id }
        if (now == null || now.mode != Mode.robot || now.host != from || now.locked) throw QuackError.Refused("Its settings changed. Go back and open Care again.")
        api.change(id, DuckForm(now.name, now.color, now.mode, host = to, allowMotion = now.allowMotion))
        refresh()
        "Address saved"
    }
}

/** Which link carries a change, and why there is none. For under a group. */
val Care.near: String
    get() {
        val links = links ?: return ""
        return if (!isNear) links.why.ifEmpty { "This needs a link to the robot that is not there now." }
        else if (isBluetooth) "Changes go over Bluetooth. Keep the duck near the dashboard's computer." else ""
    }

@Composable
private fun JoinSheet(care: Care, network: CareNetwork?, onDismiss: () -> Unit, join: (String, String) -> Unit) {
    var ssid by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val name = network?.ssid ?: ssid.trim(); val needs = network?.open != true; val saved = network?.saved == true
    val ready = name.isNotEmpty() && (password.isEmpty() || password.length >= 8)
    // An open network has nothing to type.
    LaunchedEffect(Unit) { if (network == null || needs) focus.requestFocus() }
    Sheet(onDismiss, if (network == null) "Another network" else "Join") { close ->
        fun go() { if (ready) { join(name, password); close(onDismiss) } }
        val plain = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 20.dp), Arrangement.spacedBy(16.dp)) {
            if (network != null) FactRow("Network", network.ssid)
            else OutlinedTextField(
                ssid, { ssid = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(16.dp),
                keyboardOptions = plain.copy(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
            )
            if (needs) OutlinedTextField(
                password, { password = it }, if (network == null) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().focusRequester(focus), label = { Text("Password") }, singleLine = true, shape = RoundedCornerShape(16.dp),
                visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(), keyboardOptions = plain.copy(imeAction = ImeAction.Go), keyboardActions = KeyboardActions { go() },
                trailingIcon = { IconButton({ shown = !shown }) { Icon(symbol(if (shown) "eye.slash" else "eye"), if (shown) "Hide the password" else "Show the password") } },
            )
            Text(
                if (saved) "It knows this network. Leave the password empty to use the saved one." else if (needs) "The password goes to the robot and is not kept in Quack." else "An open network: anyone nearby can use it.",
                style = MaterialTheme.typography.bodyMedium, color = Theme.sub,
            )
            SmallWarning("${care.name} must stay on the dashboard's network, or Quack loses it.")
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) {
                TextButton({ close(onDismiss) }) { Text("Cancel") }
                Button(::go, enabled = ready) { Text("Join") }
            }
        }
    }
}
