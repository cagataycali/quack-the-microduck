package technology.tiny.quack.onboarding

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.Sheet
import technology.tiny.quack.app.low
import technology.tiny.quack.app.windowSize
import technology.tiny.quack.kit.About
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Mode
import technology.tiny.quack.kit.PairingLink
import technology.tiny.quack.kit.PairingProblem
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.kit.place
import technology.tiny.quack.look.PixelDuck
import technology.tiny.quack.look.StatusDot
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Links
import technology.tiny.quack.settings.PrivacyList
import technology.tiny.quack.settings.appSettings

/** What stands between two `**` is bold. */
fun marked(text: String): AnnotatedString = buildAnnotatedString {
    text.split("**").forEachIndexed { i, part -> if (i % 2 == 0) append(part) else withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) } }
}

/** A title and a sentence, the same on every card. TalkBack says the title when the card appears. */
@Composable
fun CardText(title: String, text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().semantics { paneTitle = title }, Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, color = Theme.ink, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Theme.sub, textAlign = TextAlign.Center)
    }
}

/** The one thing to do next, as wide as the card. */
@Composable
fun NextButton(title: String, modifier: Modifier = Modifier, icon: String? = null, enabled: Boolean = true, action: () -> Unit) {
    Button(action, modifier.fillMaxWidth().heightIn(min = 56.dp), enabled) {
        if (icon != null) { Icon(symbol(icon), null); Spacer(Modifier.width(10.dp)) }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}
@Composable
fun OtherButton(title: String, modifier: Modifier = Modifier, enabled: Boolean = true, action: () -> Unit) {
    TextButton(action, modifier.fillMaxWidth().heightIn(min = 48.dp), enabled) { Text(title, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center) }
}

@Composable
fun WelcomeStep(scan: () -> Unit, type: () -> Unit, demo: () -> Unit) {
    var reading by remember { mutableStateOf(false) }
    val open = LocalUriHandler.current
    StepCard({
        NextButton("Scan the dashboard's code", icon = "qrcode.viewfinder", action = scan)
        // Sideways there is no room for one below the other: the sentence above would be cut.
        if (windowSize().low) Row {
            OtherButton("Use a pairing link", Modifier.weight(1f), action = type)
            OtherButton("Try the demo flock", Modifier.weight(1f), action = demo)
        } else {
            OtherButton("Use a pairing link", action = type)
            OtherButton("Try the demo flock", action = demo)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SmallButton("What is a dashboard?") { open.openUri(Links.start) }
            SmallButton("Privacy") { reading = true }
        }
    }) {
        CardText("Your flock, in your pocket", "See what your robot duck sees, drive it, talk to it and stop it, through your own dashboard. The demo needs no robot and no dashboard.")
    }
    if (reading) Sheet({ reading = false }, "Privacy") { PrivacyList(PaddingValues(bottom = 24.dp), Modifier.weight(1f, fill = false)) }
}
@Composable
private fun SmallButton(title: String, action: () -> Unit) =
    TextButton(action, Modifier.heightIn(min = 48.dp)) { Text(title, style = MaterialTheme.typography.labelLarge, color = Theme.sub, textAlign = TextAlign.Center) }

/** Two dashboards can share a computer. Then only their ports differ. */
internal fun Dashboard.isAt(link: PairingLink): Boolean = place == link.place
internal val Dashboard.place: String get() = PairingLink(url, "").place

/** @param old the dashboard this phone would leave, by name and address */
@Composable
fun AskStep(link: PairingLink, old: Dashboard?, pair: () -> Unit, cancel: () -> Unit) {
    val again = old != null && old.isAt(link)
    val words = when {
        old == null -> "Only pair with a dashboard you know. This phone can then see and move its ducks."
        again -> "This phone is already paired with it. Pairing again gives it a new key; you can remove the old one on the dashboard."
        else -> "This phone is paired with ${old.dashboard} at ${old.place}. It keeps one dashboard, so pairing here lets go of that one."
    }
    StepCard({
        NextButton(if (old == null || again) "Pair" else "Replace and pair", action = pair)
        OtherButton("Not now", action = cancel)
    }) { CardText("Pair with ${link.place}?", words) }
}

@Composable
fun WorkingStep(link: PairingLink, cancel: () -> Unit) = StepCard({ OtherButton("Cancel", action = cancel) }) {
    CardText("Pairing…", "Trading the code for this phone's own key at ${link.place}.")
    CircularProgressIndicator(Modifier.padding(vertical = 8.dp))
}

@Composable
fun FailedStep(problem: PairingProblem, scan: () -> Unit, retry: () -> Unit, cancel: () -> Unit) {
    StepCard({
        when {
            problem is PairingProblem.LocalNetwork -> {
                NextButton("Open Settings", icon = "gear", action = appSettings())
                OtherButton("Try again", action = retry)
            }
            problem.canRetry -> {
                NextButton("Try again", icon = "arrow.clockwise", action = retry)
                OtherButton("Scan a new code", action = scan)
            }
            else -> NextButton("Scan a new code", icon = "qrcode.viewfinder", action = scan)
        }
        OtherButton("Cancel", action = cancel)
    }) {
        Sign(
            when (problem) {
                PairingProblem.Used -> "clock.badge.xmark"
                PairingProblem.TooMany -> "hourglass"
                is PairingProblem.NotQuack -> "questionmark.circle"
                is PairingProblem.Down -> "power"
                is PairingProblem.Unreachable, PairingProblem.Offline -> "wifi.exclamationmark"
                is PairingProblem.LocalNetwork -> "hand.raised.fill"
            },
            Theme.amberText, Theme.cream,
        )
        CardText(problem.title, problem.advice)
    }
}
@Composable
internal fun Sign(name: String, ink: androidx.compose.ui.graphics.Color, tile: androidx.compose.ui.graphics.Color) =
    Box(Modifier.size(68.dp).background(tile, CircleShape), Alignment.Center) { Icon(symbol(name), null, Modifier.size(34.dp), tint = ink) }

/** The flock arrives. */
@Composable
fun PairedStep(flock: Flock, dashboard: Dashboard, next: () -> Unit) {
    var slow by remember { mutableStateOf(false) }
    // The key is only in memory when the phone's safe refused it.
    var kept by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        kept = withContext(Dispatchers.IO) { Vault.load() == dashboard }
        delay(8000)
        slow = true
    }
    val about = flock.about
    val words = when {
        about.size > 4 -> "${about.size} ducks are here, and ${about.size - 4} more than fit below."
        about.size == 1 -> "Your duck is here."
        about.isNotEmpty() -> "All ${about.size} ducks are here."
        flock.connection == Flock.Connection.open -> "There are no ducks yet. Add one under Flock."
        slow -> "The key works, but the live link does not open yet. Quack keeps trying."
        else -> "Looking for your ducks…"
    }
    StepCard({ NextButton("Continue", action = next) }) {
        CardText("Paired with ${dashboard.dashboard}", words)
        Box(Modifier.fillMaxWidth().animateContentSize(), Alignment.Center) {
            if (about.isNotEmpty()) Surface(Modifier.fillMaxWidth(), RoundedCornerShape(Theme.radius), Theme.base, Theme.ink) {
                Column {
                    about.take(4).forEachIndexed { i, duck ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 72.dp), color = Theme.line)
                        BirdLine(duck, flock.calm.duck(duck.id)?.live?.online)
                    }
                }
            } else if (flock.connection != Flock.Connection.open && !slow) CircularProgressIndicator()
        }
        if (!kept) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(symbol("exclamationmark.triangle.fill"), null, tint = Theme.amberText)
            Text("The key could not be saved on this phone. You will have to pair again the next time.", style = MaterialTheme.typography.bodySmall, color = Theme.amberText)
        }
        Text(marked("Another dashboard later? Open **Settings → Scan a dashboard's code**."), style = MaterialTheme.typography.bodySmall, color = Theme.sub, textAlign = TextAlign.Center)
    }
}

@Composable
private fun BirdLine(about: About, online: Boolean?) {
    val big = bigText
    val words: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Text(about.name, style = MaterialTheme.typography.titleMedium)
            Text(if (about.mode == Mode.robot) "Real duck" else "Simulated duck", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
        }
    }
    val state: @Composable () -> Unit = {
        if (online != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusDot(online)
            Text(if (online) "Online" else "Offline", style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
        }
    }
    val room = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {}
    if (big) Column(room, Arrangement.spacedBy(6.dp)) { PixelDuck(Modifier.width(42.dp), about.color); words(Modifier); state() }
    else Row(room, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { PixelDuck(Modifier.width(42.dp), about.color); words(Modifier.weight(1f)); state() }
}
