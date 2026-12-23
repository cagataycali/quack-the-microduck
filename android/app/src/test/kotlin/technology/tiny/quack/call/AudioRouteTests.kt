package technology.tiny.quack.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import technology.tiny.quack.call.AudioRoute.Kind

class AudioRouteTests {
    private val speaker = AudioRoute(1, Kind.speaker, "Speaker")
    private val phone = AudioRoute(2, Kind.phone, "Phone")
    private val cable = AudioRoute(3, Kind.wired, "Headphones")
    private val buds = AudioRoute(4, Kind.wireless, "Buds")

    @Test fun withoutHeadphonesTheLoudspeakerOrTheEarpiece() {
        assertEquals(speaker, AudioRoute.pick(listOf(phone, speaker), null, loud = true))
        assertEquals(phone, AudioRoute.pick(listOf(phone, speaker), null, loud = false))
    }
    @Test fun headphonesComeFirst() {
        assertEquals(cable, AudioRoute.pick(listOf(phone, speaker, cable), null, loud = true))
        assertEquals(buds, AudioRoute.pick(listOf(phone, speaker, cable, buds), null, loud = true))
    }
    @Test fun whatThePersonChoseCountsAsLongAsItIsThere() {
        assertEquals(speaker, AudioRoute.pick(listOf(phone, speaker, buds), chosen = 1, loud = true))
        assertEquals(phone, AudioRoute.pick(listOf(phone, speaker), chosen = 4, loud = false))
    }
    @Test fun aTabletWithoutAnEarpieceStillPlays() {
        assertEquals(speaker, AudioRoute.pick(listOf(speaker), null, loud = false))
        assertNull(AudioRoute.pick(emptyList(), null, loud = true))
    }
    @Test fun theClockOfACall() {
        assertEquals("0:07", clock(7))
        assertEquals("59:59", clock(3599))
        assertEquals("1:04:07", clock(3847))
    }
}
