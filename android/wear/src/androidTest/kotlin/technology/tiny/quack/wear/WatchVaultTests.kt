package technology.tiny.quack.wear

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import technology.tiny.quack.kit.Dashboard

/** The key as it lies in the watch's storage. */
class WatchVaultTests {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val vault = WatchVault(context)
    private val home = Dashboard("https://duck.example.com".toHttpUrl(), "very-secret-token", "1", "Watch", "Home")
    private val file get() = File(context.dataDir, "shared_prefs/vault.xml")

    @Before @After fun forget() { vault.save(null) }

    @Test fun theKeyIsKeptAndNotReadableInTheFiles() {
        assertTrue(vault.save(home))
        assertEquals(home, WatchVault(context).load())
        val text = file.readText()
        assertFalse(text, "secret" in text || "duck.example.com" in text)
    }
    @Test fun aNewKeyTakesThePlaceOfTheOld() {
        vault.save(home)
        val other = home.copy(token = "another", id = "2")
        assertTrue(vault.save(other))
        assertEquals(other, vault.load())
    }
    @Test fun forgettingLeavesNothing() {
        vault.save(home)
        assertTrue(vault.save(null))
        assertNull(vault.load())
        assertFalse("dashboard" in file.readText())
    }
    /** After the watch's credentials were cleared, for example. The watch then asks the phone again. */
    @Test fun aKeyThatCannotBeReadIsNone() {
        vault.save(home)
        context.getSharedPreferences("vault", Context.MODE_PRIVATE).edit().putString("dashboard", "AAAA AAAA").commit()
        assertNull(vault.load())
        context.getSharedPreferences("vault", Context.MODE_PRIVATE).edit().putString("dashboard", "nonsense").commit()
        assertNull(vault.load())
        assertTrue(vault.save(home))
        assertEquals(home, vault.load())
    }
}
