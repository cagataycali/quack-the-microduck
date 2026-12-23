package technology.tiny.quack.wear

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.Defaults
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Vault

/**
 * Keeps the dashboard's key encrypted with a key that never leaves the watch's secure hardware. When it cannot be read any
 * more, the watch has none and asks the phone for it again.
 */
class WatchVault(context: Context) : Vault {
    private val safe = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
    override val defaults: Defaults = Kept(context.getSharedPreferences("quack", Context.MODE_PRIVATE))

    @Synchronized
    override fun load(): Dashboard? = try {
        val (iv, sealed) = safe.getString(NAME, null)?.split(" ")?.map { Base64.decode(it, Base64.NO_WRAP) } ?: return null
        val open = cipher().apply { init(Cipher.DECRYPT_MODE, key() ?: return null, GCMParameterSpec(128, iv)) }
        JSON.parse(open.doFinal(sealed))?.let(Dashboard::read)
    } catch (_: Exception) { null }

    @Synchronized
    override fun save(dashboard: Dashboard?): Boolean {
        // Without its key nobody can read what may be left of the text.
        if (dashboard == null) { runCatching { store().deleteEntry(NAME) }; return safe.edit().remove(NAME).commit() }
        return try {
            val close = cipher().apply { init(Cipher.ENCRYPT_MODE, key() ?: made()) }
            val sealed = close.doFinal(dashboard.json.line.encodeToByteArray())
            safe.edit().putString(NAME, listOf(close.iv, sealed).joinToString(" ") { Base64.encodeToString(it, Base64.NO_WRAP) }).commit()
        } catch (_: Exception) {
            // The old key must not stay in the place of one that could not be kept.
            safe.edit().remove(NAME).commit()
            false
        }
    }
    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")
    private fun store() = KeyStore.getInstance(STORE).apply { load(null) }
    private fun key(): SecretKey? = store().getKey(NAME, null) as? SecretKey
    private fun made(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply {
        init(
            KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
        )
    }.generateKey()

    private class Kept(private val store: SharedPreferences) : Defaults {
        override fun get(key: String): String? = store.getString(key, null)
        override fun set(key: String, value: String?) = store.edit().putString(key, value).apply()
    }
    private companion object { const val STORE = "AndroidKeyStore"; const val NAME = "dashboard" }
}
