package technology.tiny.quack.kit

import java.net.ServerSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every command that widgets, tiles, shortcuts and other apps can give, against a local dashboard with a simulated duck. */
class OrderLiveTests {
    /** `flock` only watches here: the orders open their own link, as they do while the app is closed. */
    private fun closed(body: suspend CoroutineScope.(Flock) -> Unit) = alone(240.0) {
        val flock = Flock(API(localDashboard()), this)
        flock.start(); Remote.shared = null
        try {
            until("the link is open", 20.0) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
            flock.rested(flock.about[0].id)
            Vault.save(localDashboard())
            Catalog(flock.ducks.map { Catalog.Entry(it) }, flock.api.settings().sounds, flock.api.settings().lights).save()
            body(flock)
            flock.rested(flock.about[0].id)
        } finally { flock.stop(); Vault.save(null); Catalog.clear(); Glance.clear() }
    }
    private suspend fun says(order: Order): String = order.run().also { assertTrue("$order: ${it.text}", it.finished) }.text

    @Test fun movesAndSaysSo() = closed { flock ->
        val name = flock.ducks[0].name
        assertEquals("$name looks up.", says(Order(Order.Kind.look, what = "up")))
        assertTrue(says(Order(Order.Kind.turn, what = "right", amount = 30.0)).startsWith("Turned"))
        assertTrue(says(Order(Order.Kind.walk, name, "forward", 0.2)).isNotEmpty())
        val sound = Catalog.saved().sounds.first()
        assertEquals("$name: ${sound.titled.lowercase()}.", says(Order.make(ActionEntity(ActionEntity.Kind.sound, sound))))
        assertEquals("$name: ${flock.ducks[0].expressions[0].titled.lowercase()}.", says(Order.make(ActionEntity(ActionEntity.Kind.express, flock.ducks[0].expressions[0]))))
        assertEquals("$name: look left, look ahead.", says(Order(Order.Kind.combo, what = "look left and then look ahead")))
        assertEquals("The light is red.", says(Order(Order.Kind.light, what = "red", amount = 50.0)))
        assertEquals("The light is off.", says(Order(Order.Kind.light, on = false)))
        assertTrue(says(Order(Order.Kind.check)).startsWith(name)); assertEquals(1, Glance.saved()?.birds?.size)
        assertEquals("No duck is playing a game.", says(Order(Order.Kind.endGame)))
        assertTrue("%" in says(Order(Order.Kind.tell, what = "Battery?")))
    }
    @Test fun sitsAndWakes() = closed { flock ->
        val name = flock.ducks[0].name
        if (flock.ducks[0].live.seat == null) return@closed
        assertEquals("$name sits.", says(Order(Order.Kind.wake, on = false)))
        until("it sits", 20.0) { flock.ducks[0].live.seat == true }
        assertEquals("$name stands.", says(Order(Order.Kind.wake, on = true)))
        until("it stands", 20.0) { flock.ducks[0].live.seat == false }
    }
    @Test fun saysWhatIsMissing() = closed { flock ->
        val name = flock.ducks[0].name
        suspend fun why(order: Order) = failure { order.run() }.words
        assertEquals("$name has no place called Attic. Name places on the map in Quack.", why(Order(Order.Kind.send, what = "Attic")))
        assertEquals("There is no duck called Nobody.", why(Order(Order.Kind.look, "Nobody", "up")))
        assertTrue(why(Order(Order.Kind.combo, what = " , ")).startsWith("Name at least one step"))
        assertEquals("Do this in Quack.", why(Order(Order.Kind.play, what = "theremin")))
    }
    @Test fun stopReachesAWalkThatAnotherOrderBegan() = closed { flock ->
        val walk = async { runCatching { Order(Order.Kind.walk, what = "forward", seconds = 9.0).run() } }
        until("it walks", 20.0) { flock.ducks[0].live.control.combo != null }
        assertFalse(says(Order(Order.Kind.stop)).isEmpty())
        until("it stops") { flock.ducks[0].live.control.combo == null }
        assertTrue(walk.await().exceptionOrNull()?.words.orEmpty().contains("Stop"))
    }
    /** Why the app keeps its link open for a command, also when the person leaves meanwhile. */
    @Test fun aWalkEndsWithTheLinkItUses() = closed { flock ->
        val own = Flock(API(localDashboard()), this)
        own.start()
        try {
            until("the app's link is open", 20.0) { own.connection == Flock.Connection.open && own.about.isNotEmpty() }
            Remote.shared = own
            val walk = async { runCatching { Order(Order.Kind.walk, what = "forward", seconds = 9.0).run() } }
            until("it walks", 20.0) { flock.ducks[0].live.control.combo != null }
            own.stop()
            until("it stops") { flock.ducks[0].live.control.combo == null }
            // It must not claim that the duck got there.
            assertEquals("The link to ${flock.ducks[0].name} broke. It stops by itself.", walk.await().exceptionOrNull()?.words)
        } finally { Remote.shared = null; own.stop() }
    }
    /** What a person must know: nobody heard the Stop. */
    @Test fun stopSaysThatNobodyAnswered() = alone {
        val nobody = ServerSocket(0).use { it.localPort }
        Remote.shared = null
        Vault.save(Dashboard("http://127.0.0.1:$nobody".toHttpUrl(), ""))
        try { assertEquals(QuackError.Unreachable, failure { Order(Order.Kind.stop).run() }) } finally { Vault.save(null) }
        assertTrue("Pair" in failure { Order(Order.Kind.stop).run() }.words)
    }
    @Test fun theWidgetsGetTheirNews() = closed { flock ->
        val news = News.load()!!
        assertEquals(flock.ducks[0].id, News.bird(null, news, null)?.id)
        // A moment later the same news is good enough, and without an answer the old news stays.
        assertEquals(news.date.toEpochMilli(), News.load()!!.date.toEpochMilli())
        Vault.save(Dashboard("http://127.0.0.1:${ServerSocket(0).use { it.localPort }}".toHttpUrl(), ""))
        assertEquals(news.date.toEpochMilli(), News.load(fresh = 0.0)!!.date.toEpochMilli())
        Vault.save(null)
    }
}
