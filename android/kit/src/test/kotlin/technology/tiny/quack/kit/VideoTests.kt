package technology.tiny.quack.kit

import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTests {
    private val quick = VideoFeed.Timing(stale = 0.15, gone = 0.5, answer = 0.3, retry = 0.03, slowest = 0.2, linger = 0.05, tick = 0.02)
    private fun camera(width: Int = 64, height: Int = 48) = SocketFrame.Data(picture(width, height))

    @Test fun asksForOnePictureAtATime() = alone {
        val (api, transport) = scriptedAPI { it.onSend = { socket, text -> if (text == "next") socket.say(camera()) } }
        val feed = VideoFeed("pip pip", api, this, quick)
        assertTrue(transport.sockets.isEmpty() && feed.state == VideoFeed.State.waiting)
        val view = launch { feed.hold() }
        until("three pictures came") { (feed.frame?.number ?: 0) >= 3 }
        val frame = feed.frame!!
        assertTrue(feed.state == VideoFeed.State.fresh && frame.image.width == 64 && frame.aspect == 64.0 / 48 && frame.glow != null)
        assertTrue(transport.sockets.size == 1 && transport.sockets[0].path.startsWith("/ws/video?duck=pip"))
        assertTrue(transport.sockets[0].sent.all { it == "next" })
        view.cancel()
        until("the camera closes") { transport.sockets[0].isClosed }
        assertTrue(feed.frame == null && feed.state == VideoFeed.State.waiting && feed.viewers == 0)
    }
    @Test fun viewsShareOneConnection() = alone {
        val (api, transport) = scriptedAPI { it.onSend = { socket, _ -> socket.say(camera()) } }
        val flock = Flock(api, this)
        val feed = VideoFeed.shared("duck", flock)
        assertSame(feed, VideoFeed.shared("duck", flock))
        assertNotSame(feed, VideoFeed.shared("other", flock))
        // Long times, so that a slow computer does not end what a view just let go.
        feed.timing = VideoFeed.Timing(stale = 20.0, gone = 30.0, answer = 20.0, linger = 1.0, tick = 0.02)
        val one = launch { feed.hold() }
        val two = launch { feed.hold() }
        until("both views have a picture") { feed.state == VideoFeed.State.fresh && feed.viewers == 2 }
        one.cancel()
        until("one view is gone") { feed.viewers == 1 }
        val seen = feed.frame!!.number
        until("the other still gets pictures") { feed.frame!!.number > seen + 2 }
        assertTrue(feed.state == VideoFeed.State.fresh && transport.sockets.size == 1)
        // The big and the small picture change places: the last view goes before the next one comes.
        two.cancel()
        until("no view is left") { feed.viewers == 0 }
        val three = launch { feed.hold() }
        until("a new view is there") { feed.viewers == 1 }
        val later = feed.frame!!.number
        until("it gets pictures too") { feed.frame!!.number > later + 2 }
        assertTrue(transport.sockets.size == 1 && !transport.sockets[0].isClosed && feed.state == VideoFeed.State.fresh)
        three.cancel()
        until("the camera closes") { transport.sockets[0].isClosed }
    }
    @Test fun saysWhenThePictureIsOldAndThenGone() = alone {
        val (api, _) = scriptedAPI { it.onSend = { socket, _ -> if (socket.sent.size <= 1) socket.say(camera()) } }
        val feed = VideoFeed("duck", api, this, quick.copy(answer = 20.0, gone = 2.0))
        val view = launch { feed.hold() }
        until("a picture comes") { feed.state == VideoFeed.State.fresh }
        until("it is old") { feed.state == VideoFeed.State.stale }
        assertNotNull("an old picture stays, and says so", feed.frame)
        until("it is gone") { feed.state == VideoFeed.State.gone }
        assertNull(feed.frame)
        view.cancel()
    }
    @Test fun comesBackByItselfButNotTooOften() = alone {
        // 1013: the robot sends no pictures now.
        val (api, transport) = scriptedAPI { it.onSend = { socket, _ -> socket.end(1013) } }
        val feed = VideoFeed("duck", api, this, quick)
        val began = Clock.now()
        val view = launch { feed.hold() }
        until("it tried four times") { transport.sockets.size >= 4 }
        // 30, 51 and 87 ms of rest between them.
        assertTrue(Clock.now() - began > 0.165)
        until("the feed gives up") { feed.state == VideoFeed.State.gone }
        view.cancel()
    }
    @Test fun leavesASilentLinkAndABrokenPicture() = alone {
        val (api, transport) = scriptedAPI { }
        val feed = VideoFeed("duck", api, this, quick)
        val view = launch { feed.hold() }
        until("it left the silent link") { transport.sockets.size == 2 }
        assertTrue(transport.sockets[0].isClosed)
        transport.sockets[1].say(SocketFrame.Data("not a picture".encodeToByteArray()))
        until("it left the broken one") { transport.sockets.size == 3 }
        assertNull(feed.frame)
        view.cancel()
    }
    @Test fun aRemovedPhoneStopsAsking() = alone {
        val (api, transport) = scriptedAPI { it.end(4401) }
        val feed = VideoFeed("duck", api, this, quick)
        val view = launch { feed.hold() }
        // Long enough for many more tries.
        until("the feed gives up") { feed.state == VideoFeed.State.gone }
        assertEquals(1, transport.sockets.size)
        view.cancel()
    }
    private fun header(size: Int = 64, vararg ids: Int) = json("unavailable" to false, "apriltags" to json("size" to listOf(size, 48), "tags" to ids.map { id ->
        json("id" to id, "corners_px" to listOf(listOf(1, 1), listOf(9, 1), listOf(9, 9), listOf(1, 9)), "center_px" to listOf(5, 5))
    }))
    @Test fun asksForTagsWhileALargeViewWantsThem() = alone {
        val (api, transport) = scriptedAPI { it.onSend = { socket, text -> if (text == "tags") socket.say(header(64, 198)); socket.say(camera()) } }
        val feed = VideoFeed("duck", api, this, quick.copy(stale = 20.0, gone = 30.0, answer = 20.0))
        launch { feed.hold() }
        until("a small view gets pictures") { (feed.frame?.number ?: 0) >= 2 }
        assertNull(feed.frame!!.tags)
        val one = launch { feed.readTags() }
        val two = launch { feed.readTags() }
        until("the tags come") { feed.frame?.tags != null }
        assertEquals(listOf(198), feed.frame!!.tags!!.tags.map { it.id })
        one.cancel()
        until("one large view is left") { feed.readers == 1 }
        val later = feed.frame!!.number
        until("it still gets them") { feed.frame!!.number > later + 2 }
        assertNotNull(feed.frame!!.tags)
        two.cancel()
        until("they are gone") { feed.frame?.tags == null }
        val sent = transport.sockets.single().sent
        assertTrue("$sent", sent.first() == "next" && "tags" in sent)
        // One request for each picture, also when a text comes before it.
        assertTrue(sent.size in feed.frame!!.number..feed.frame!!.number + 1)
    }
    @Test fun tagsOfAnotherPictureAreNotDrawn() = alone {
        val (api, _) = scriptedAPI { it.onSend = { socket, _ -> socket.say(header(65, 198)); socket.say(camera()) } }
        val feed = VideoFeed("duck", api, this, quick)
        launch { feed.hold() }
        launch { feed.readTags() }
        until("pictures come") { (feed.frame?.number ?: 0) >= 2 }
        assertNull(feed.frame!!.tags)
    }
    @Test fun anOlderDashboardGoesOnWithoutTags() = alone {
        val (api, transport) = scriptedAPI { it.onSend = { socket, text -> if (text == "next") socket.say(camera()) else socket.end(1008) } }
        val feed = VideoFeed("duck", api, this, quick.copy(answer = 20.0, gone = 30.0))
        val view = launch { feed.hold() }
        launch { feed.readTags() }
        until("pictures come") { (feed.frame?.number ?: 0) >= 3 }
        assertEquals(listOf("tags"), transport.sockets[0].sent)
        assertTrue(transport.sockets.size == 2 && transport.sockets[1].sent.all { it == "next" } && feed.frame!!.tags == null)
        view.cancel()
        until("the camera closes") { feed.viewers == 0 && transport.sockets[1].isClosed }
        // It may be a newer one by now.
        launch { feed.hold() }
        until("it asks once more") { transport.sockets.size >= 3 && transport.sockets[2].sent.isNotEmpty() }
        assertEquals("tags", transport.sockets[2].sent.first())
    }
    @Test fun waitsLongerThanTheDashboard() = assertTrue(VideoFeed.Timing().let { it.answer > 5 && it.stale == 1.0 })
    @Test fun smallerForSmallScreens() = alone {
        assertEquals(160, VideoFrame.decode(picture(640, 480), number = 1, largest = 160)?.image?.width)
        assertNull(VideoFrame.decode(ByteArray(0), number = 1))
    }
}
