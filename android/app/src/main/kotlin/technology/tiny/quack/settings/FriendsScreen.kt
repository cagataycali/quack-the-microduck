package technology.tiny.quack.settings

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.LocalPath
import technology.tiny.quack.app.Loading
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.RowLine
import technology.tiny.quack.app.Section
import technology.tiny.quack.app.Unavailable
import technology.tiny.quack.kit.About
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Friend
import technology.tiny.quack.kit.instant
import technology.tiny.quack.kit.words
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol
import technology.tiny.quack.onboarding.bigText

/** Who may see and drive the ducks in a browser, for how long, and how to end it. */
@Composable
fun FriendsScreen() {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val path = LocalPath.current
    var friends by retain { mutableStateOf<List<Friend>?>(null) }
    var error by remember { mutableStateOf("") }
    var leaving by remember { mutableStateOf<Friend?>(null) }
    // The local preview answers only its own computer, so nobody else could open a link to it.
    val preview = model.settings?.preview == true
    val invite = { path.push("invite") { InvitePage() } }

    LaunchedEffect(flock.connection == Flock.Connection.open) {
        while (true) {
            try { friends = flock.api.friends(); error = "" } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.words }
            delay(4000)
        }
    }

    Page("Friends", actions = { IconButton(invite, enabled = !preview && flock.about.isNotEmpty()) { Icon(symbol("person.badge.plus"), "Invite a friend") } }) { room ->
        val all = friends
        when {
            all == null && error.isEmpty() && !preview -> Loading("Looking who is here…", Modifier.padding(room))
            all?.isEmpty() == true && error.isEmpty() && !preview -> Unavailable(
                "Nobody is invited", "person.2", room = room, text = "A friend sees and drives only the ducks you pick, in a browser. They cannot chat, add moves or change settings.",
            ) { Button(invite, Modifier.padding(top = 8.dp).heightIn(min = 52.dp), enabled = flock.about.isNotEmpty()) { Text("Invite a friend", style = MaterialTheme.typography.titleMedium) } }
            else -> Groups(room) {
                if (preview) item { Section { item { RowLine("Friends can join a deployed dashboard, not this local preview.", sign = "info.circle", color = Theme.sub) } } }
                if (error.isNotEmpty()) item {
                    Section {
                        item { Trouble(error) }
                        if (flock.connection == Flock.Connection.lost || flock.connection == Flock.Connection.signedOut) scanCode()
                    }
                }
                for ((title, some) in listOf("Here now" to all.orEmpty().filter { it.online }, "Invited" to all.orEmpty().filter { !it.online })) {
                    if (some.isNotEmpty()) item(title) { Section(title) { for (friend in some) item { FriendRow(friend, flock.about) { leaving = friend } } } }
                }
            }
        }
    }
    leaving?.let { friend ->
        Question(
            if (friend.joined) "End ${friend.name}'s visit?" else "Take back ${friend.name}'s invitation?",
            if (friend.joined) "What they do stops at once, and the link no longer works." else "The link stops working.",
            if (friend.joined) "End visit" else "Take back", { leaving = null }, danger = true,
        ) {
            model.attempt {
                friends = flock.api.endVisit(friend.id)
                if (friend.joined) "${friend.name}'s visit ended" else "Invitation taken back"
            }
        }
    }
}

@Composable
private fun FriendRow(friend: Friend, ducks: List<About>, end: () -> Unit) {
    val big = bigText
    val goodbye: @Composable () -> Unit = {
        FilledTonalButton(
            end, Modifier.heightIn(min = 48.dp).semantics { contentDescription = if (friend.joined) "End ${friend.name}'s visit" else "Take back ${friend.name}'s invitation" },
            colors = ButtonDefaults.filledTonalButtonColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.error),
        ) { Text(if (friend.joined) "End" else "Take back", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge) }
    }
    Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (!big) Box(Modifier.size(44.dp).background(Theme.mint, CircleShape).clearAndSetSemantics {}, Alignment.Center) { Text(friend.name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = Theme.green) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Text(friend.name, style = MaterialTheme.typography.titleMedium)
            Text(rights(friend, ducks), style = MaterialTheme.typography.bodyMedium, color = Theme.sub)
            Text(times(friend), style = MaterialTheme.typography.bodySmall, color = Theme.sub)
            if (big) goodbye()
        }
        if (!big) goodbye()
    }
}
private fun rights(friend: Friend, ducks: List<About>): String {
    val names = friend.ducks.map { id -> ducks.firstOrNull { it.id == id }?.name ?: id }
    val may = if (!friend.control) "only watches" else if (friend.supervised) "drives while you are here" else "may drive"
    return (if (names.isEmpty()) "No duck" else names.together()) + " · " + may
}
@Composable
private fun times(friend: Friend): String {
    val ends = rememberDates("EEEdMMMjm")(instant(friend.expires))
    if (friend.online) return "Until $ends"
    // The chosen time starts when the link is opened; until then `expires` is the link's own end.
    if (!friend.joined) return "Not opened yet. The link works until $ends, the visit then lasts ${stay(friend.hours)}."
    val seen = (friend.seen * 1000).toLong()
    val now = System.currentTimeMillis()
    val ago = if (now - seen < 60_000) "a moment ago" else DateUtils.getRelativeTimeSpanString(seen, now, DateUtils.MINUTE_IN_MILLIS).toString()
    return "Last here $ago · until $ends"
}
internal fun stay(hours: Double): String {
    val (n, unit) = if (hours < 24) hours.roundToInt() to "hour" else (hours / 24).roundToInt() to "day"
    return "$n $unit" + if (n == 1) "" else "s"
}
