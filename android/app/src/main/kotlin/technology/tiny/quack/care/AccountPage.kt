package technology.tiny.quack.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.CareAccount
import technology.tiny.quack.kit.CareTopic
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.json
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.talk.copy

@Composable
fun AccountPage(care: Care) {
    val sure = rememberSure()
    val busy = care.isBusy(CareTopic.account)
    CarePage(care, CareTopic.account) {
        val waits = care.last("account.status")?.let(CareAccount::read)?.login != null
        Reading(care, "account.status", every = if (waits) 4 else null) { json ->
            val account = CareAccount.read(json)
            Section(
                "Hugging Face",
                footer = "Signed in, the robot can publish its lifetime card, and it is registered with Pollen's relay for remote access through this account. Relayed video uses the account's bandwidth. Sign out to remove it from the relay. Quack cannot check the relay.",
            ) {
                fact("Signed in as", account.name ?: "Nobody")
                if (account.expired) warning("The sign-in has expired.")
                val login = account.login
                if (login != null) item { Code(login) } else if (account.error.isNotEmpty()) warning(account.error)
                action(if (account.name != null) "Change account" else if (login != null) "New code" else "Sign in", "person.crop.circle.badge.plus", enabled = !busy) { sure.value = care.signing(account) }
                if (account.name != null) action("Sign out", "xmark.circle", danger = true, enabled = !busy) {
                    care.run("Signing out", on = CareTopic.account) { care.ask("account.logout"); care.look("account.status"); "Signed out" }
                }
            }
        }
        JobNote(care, CareTopic.account)
        Reading(care, "telemetry.status") { json ->
            Section("Privacy", footer = "Anonymous usage data goes from the robot to Pollen, its maker.") {
                switch("Share usage data", json["enabled"].bool == true, enabled = !busy) { on ->
                    care.run("Saving", on = CareTopic.account) { care.keep(care.ask("telemetry.set", json("enabled" to on)), "telemetry.status"); "" }
                }
            }
        }
    }
    SureSheet(sure)
}

/** The code that signs the robot in, typed on a page of Hugging Face. */
@Composable
private fun Code(login: CareAccount.Login) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        Text("Enter this code at ${login.place}", style = MaterialTheme.typography.bodyMedium, color = Theme.sub, textAlign = TextAlign.Center)
        SelectionContainer {
            // Letter by letter, as somebody types it.
            Text(login.code, Modifier.semantics { contentDescription = login.code.toList().joinToString(" ") }, style = MaterialTheme.typography.headlineLarge, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        login.page?.let { page ->
            Button({ context.copy(login.code); context.browse(page.toString()) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Copy and open", style = MaterialTheme.typography.titleMedium)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(symbol("hourglass"), null, Modifier.size(18.dp), tint = Theme.sub)
            Text("This page notices when you are done.", style = MaterialTheme.typography.bodySmall, color = Theme.sub)
        }
    }
}

private fun Care.signing(account: CareAccount) = Sure(
    account.name?.let { "Replace $it?" } ?: "Sign the robot in?", "The robot gets remote access through Pollen's relay, and video through it uses this account's bandwidth.", "Get a code", "person.crop.circle.badge.plus", danger = false,
) {
    run("Asking for a code", on = CareTopic.account) {
        val login = ask("account.login", json("force" to (account.name != null || account.login != null)))
        keep((last("account.status") ?: JSON.Null).with(mapOf("login" to login)), "account.status")
        ""
    }
}
