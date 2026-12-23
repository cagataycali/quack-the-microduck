package technology.tiny.quack.drive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.kit.titled
import technology.tiny.quack.look.Theme

/** The one sound that lasts as long as it is held. */
internal const val HELD = "wheee"

@Composable
internal fun HeldSound(deck: DriveDeck, enabled: Boolean) {
    val ride = remember(deck) { Ride(deck) }
    val view = LocalView.current
    DisposableEffect(ride) { onDispose { ride.land() } }
    Box(
        Modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .background(if (ride.on) Theme.green else Theme.ink.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .drivePad(enabled) { finger -> if (finger == null) ride.land() else if (!ride.on) { view.buzz(DriveFeel.Buzz.edge); ride.take() } }
            .clearAndSetSemantics {
                contentDescription = "${HELD.titled}, hold"; role = Role.Button
                if (enabled) onClick { ride.short(); true } else disabled()
            },
    ) { SoundFace(HELD, if (ride.on) Theme.onGreen else Theme.ink, "Hold") }
}

/** The dashboard wants to hear ten times a second that it is still held. */
private class Ride(private val deck: DriveDeck) {
    private var job: Job? = null
    var on by mutableStateOf(false); private set

    fun take() {
        if (on) return
        on = true
        job = deck.flock.scope.launch {
            try {
                while (true) { deck.flock.send("sound", mapOf("name" to HELD, "on" to true)); delay(110) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { deck.say(e); on = false }
        }
    }
    fun land() {
        if (!on) return
        on = false
        job?.cancel(); job = null
        DriveSpeaker.hush()
        deck.flock.scope.launch { try { deck.flock.send("sound", mapOf("name" to HELD, "on" to false)) } catch (e: CancellationException) { throw e } catch (_: Exception) {} }
    }
    /** For people who cannot hold. */
    fun short() { take(); deck.flock.scope.launch { delay(1500); land() } }
}
