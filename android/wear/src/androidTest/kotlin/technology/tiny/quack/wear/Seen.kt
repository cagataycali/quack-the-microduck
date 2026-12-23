package technology.tiny.quack.wear

import androidx.test.uiautomator.UiDevice
import java.io.ByteArrayOutputStream

/** The words on the screen, for the message of a test that failed. */
fun UiDevice.seen(): String {
    val tree = ByteArrayOutputStream().also(::dumpWindowHierarchy).toString()
    return Regex("(?:text|content-desc)=\"([^\"]+)\"").findAll(tree).joinToString(" | ", "It shows: ") { it.groupValues[1] }
}
