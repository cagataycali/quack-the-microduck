package technology.tiny.quack.drive

import org.junit.Assert.assertEquals
import org.junit.Test
import technology.tiny.quack.drive.DriveSpeaker.Cue

class SpeakerTests {
    private fun cue(number: Int, duck: String = "a", path: String = "/api/sounds/chirp.wav", silent: Boolean = false) = Cue(duck, number, path, 70.0, silent)
    private fun plays(vararg cues: Cue) = DriveSpeaker.fresh(cues.toList()).map { it.number }

    @Test fun aSoundFromBeforeThisPhoneLookedIsNotPlayed() {
        assertEquals(emptyList<Int>(), plays(cue(4, "x")))
        assertEquals("The next one is", listOf(5), plays(cue(5, "x")))
        assertEquals("Once", emptyList<Int>(), plays(cue(5, "x")))
    }
    @Test fun aPausedDuckAndAMutedPhoneAreSilent() {
        plays(cue(1, "y"))
        assertEquals(emptyList<Int>(), plays(cue(2, "y", silent = true)))
        assertEquals("What was silent is not caught up on", emptyList<Int>(), plays(cue(2, "y")))
        DriveSpeaker.muted = true
        try { assertEquals(emptyList<Int>(), plays(cue(3, "y"))) } finally { DriveSpeaker.muted = false }
    }
    @Test fun onlySoundsOfTheDashboardAreFetched() {
        plays(cue(1, "z"))
        assertEquals(emptyList<Int>(), plays(cue(2, "z", path = "/api/config")))
        assertEquals(listOf(3), plays(cue(3, "z", path = "/api/emotions/laugh.wav")))
    }
}
