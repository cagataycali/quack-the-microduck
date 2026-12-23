package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Choosing and ordering the favourites of the Duck and Drive screens. */
class FavouritesTests {
    private val duck = About("a", "A", expressions = listOf("angry", "curious", "sleepy", "happy"), moves = listOf(Move("hop", "Hop"), Move("bow", "Bow", trusted = false)))
    private val sounds = listOf("chirp", "greet")
    private fun DriveShelf.names() = shown(duck, sounds).map { it.name }

    @Test
    fun theFirstChangeStartsFromWhatIsShown() {
        val store = MemoryDefaults()
        val shelf = DriveShelf(store)
        assertEquals(listOf("angry", "curious", "sleepy", "chirp", "greet", "hop"), shelf.names())
        val chirp = DrivePin(DrivePin.Kind.sound, "chirp")
        assertTrue(shelf.isPinned(chirp, shelf.shown(duck, sounds)))
        shelf.toggle(chirp, shelf.shown(duck, sounds))
        shelf.toggle(DrivePin(DrivePin.Kind.face, "happy"), shelf.shown(duck, sounds))
        assertFalse(shelf.isPinned(chirp, shelf.shown(duck, sounds)))
        assertEquals(listOf("angry", "curious", "sleepy", "greet", "hop", "happy"), shelf.names())
        // It is still so tomorrow.
        assertEquals(shelf.names(), DriveShelf(store).names())
    }
    @Test
    fun anotherOrder() {
        val store = MemoryDefaults()
        val shelf = DriveShelf(store)
        shelf.arrange(shelf.shown(duck, sounds).reversed())
        assertEquals(listOf("hop", "greet", "chirp", "sleepy", "curious", "angry"), shelf.names())
        // What only another duck knows keeps its place.
        shelf.toggle(DrivePin(DrivePin.Kind.move, "of another duck"), emptyList())
        shelf.toggle(DrivePin(DrivePin.Kind.face, "happy"), emptyList())
        shelf.arrange(shelf.shown(duck, sounds).sortedBy { it.name })
        assertEquals(listOf("angry", "chirp", "curious", "greet", "happy", "hop", "sleepy"), shelf.names())
        assertEquals("of another duck", shelf.pins!![6].name)
        assertEquals(shelf.pins, DriveShelf(store).pins)
    }
}
