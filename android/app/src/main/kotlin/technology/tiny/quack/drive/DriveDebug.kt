package technology.tiny.quack.drive

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import technology.tiny.quack.BuildConfig
import technology.tiny.quack.app.Args
import technology.tiny.quack.kit.DriveGame
import technology.tiny.quack.kit.Flock

/**
 * What a debug build was started with, for pictures and checks without a finger, for example
 * `scripts/shot.sh drive -- --es push 1 --es tray faces`. Always nothing in a release.
 */
internal object DriveDebug {
    private var done = false
    suspend fun start(deck: DriveDeck) {
        if (!BuildConfig.DEBUG || done) return
        done = true
        val flock = deck.flock
        DriveDeck.Scene.named(Args.string("show"))?.let(deck::show)
        DriveTray.named(Args.string("tray"))?.let(deck::open)
        Args.string("steps")?.split("|")?.forEach { deck.combo = deck.combo.add(it) }
        if (Args.bool("looking")) deck.looking = true
        Args.string("ducks")?.toIntOrNull()?.let { many ->
            until { flock.about.isNotEmpty() }
            flock.show(null)
            flock.targets.drop(many).forEach { flock.toggle(it.id) }
        }
        if (Args.bool("ask")) { until { flock.focus?.free == true }; DriveGame.all.firstOrNull { it.walks }?.let(deck::start) }
        val push = Args.string("push")?.toDoubleOrNull() ?: return
        until { flock.connection == Flock.Connection.open && flock.targets.any { it.canWalk } }
        delay(1000)
        // Long enough for a picture, then let go like a thumb would.
        deck.left(DrivePoint(0.0, push)); deck.right(DrivePoint(push / 2, push / 2))
        try { delay(((Args.string("pushFor")?.toDoubleOrNull() ?: 1.0).coerceAtLeast(1.0) * 1000).toLong()) } finally { deck.left(null); deck.right(null) }
    }
    private suspend fun until(isSo: () -> Boolean) = withTimeoutOrNull(10_000) { while (!isSo()) delay(100) }
}
