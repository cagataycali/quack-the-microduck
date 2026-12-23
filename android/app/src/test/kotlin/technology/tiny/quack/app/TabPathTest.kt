package technology.tiny.quack.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TabPathTest {
    private val path = TabPath(Screen.flock)
    private val names get() = path.pages.map { it.name }

    @Test fun aSecondQuickTapDoesNotOpenTheSamePageTwice() {
        path.push(Screen.settings); path.push(Screen.settings)
        path.push("privacy") {}; path.push("privacy") {}
        assertEquals(listOf("settings", "privacy"), names)
        path.back()
        assertEquals(listOf("settings"), names)
        path.back(); path.back()
        assertTrue(path.pages.isEmpty())
    }
    @Test fun aLinkShowsOnlyItsScreenAndLeavesItAloneWhenItIsOnTop() {
        path.push(Screen.settings); path.push("privacy") {}
        path.show(Screen.care)
        assertEquals(listOf("care"), names)
        val open = path.pages.single()
        path.show(Screen.care)
        assertTrue(open === path.pages.single())
    }
    /** Only pages with a name of their own can be opened again after the system ended the app. */
    @Test fun comesBackWithTheScreensItHad() {
        path.push(Screen.settings); path.push("privacy") {}
        val again = TabPath(Screen.flock).apply { restore(path.screens) }
        assertEquals(listOf(Screen.settings), again.screens)
    }
    /** What a page remembered must not turn up in the next one of the same kind. */
    @Test fun everyPageIsItsOwn() {
        path.push(Screen.runs); val first = path.pages.single().id
        path.back(); path.push(Screen.runs)
        assertTrue(first != path.pages.single().id)
    }
    @Test fun everyScreenHasATab() = assertTrue(Screen.entries.all { it.tab in Screen.tabs })
}
