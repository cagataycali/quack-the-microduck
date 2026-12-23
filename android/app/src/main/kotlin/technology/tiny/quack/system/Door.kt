package technology.tiny.quack.system

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import technology.tiny.quack.MainActivity
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.DriveGame
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Order
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.kit.Remote

/** The way from a command to the app's own screens, for what needs its window: a game, a call, a screen. */
internal object Door {
    /** The person has already said yes to a game that walks. */
    fun open(context: Context, order: Order) {
        val model = AppModel.shared
        val duck = order.meant()?.id
        if (duck != null) model.show(duck)
        when (order.kind) {
            Order.Kind.play -> {
                model.go(Screen.drive)
                val game = DriveGame.all.firstOrNull { it.name.name == order.what }
                if (game != null) model.attempt {
                    if (game.real && order.meant()?.isReal == false) throw QuackError.Refused("Only a real duck can play ${game.label}.")
                    linked()
                    Remote.act("play", mapOf("name" to game.name, "on" to true, "alone" to game.alone), duck)
                }
            }
            Order.Kind.talk -> {
                model.go(Screen.call)
                // The microphone opens only for an app on the screen, and the first call asks a question there.
                model.scope.launch { withTimeoutOrNull(10_000) { snapshotFlow { model.visible }.first { it } } ?: return@launch; model.voice.start() }
            }
            else -> model.go(Screen.named(order.what) ?: Screen.duck)
        }
        show(context)
    }
    fun show(context: Context) = context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** Waits until the app's own link is open, because only that one lasts after the command. */
    private suspend fun linked() {
        val limit = Clock.now() + 10
        while (true) {
            val flock = AppModel.shared.flock ?: throw QuackError.Refused("Pair Quack with your dashboard first.")
            if (flock.connection == Flock.Connection.open && flock.about.isNotEmpty()) return
            if (flock.connection == Flock.Connection.signedOut) throw QuackError.SignedOut
            if (Clock.now() > limit) throw QuackError.Unreachable
            delay(50)
        }
    }
}
