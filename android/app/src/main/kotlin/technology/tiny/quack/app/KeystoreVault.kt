package technology.tiny.quack.app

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
 * Keeps the dashboard's key encrypted with a key that never leaves the phone's secure hardware. A copy of the app's files
 * is worth nothing on another phone, and backups are off anyway.
 */
class KeystoreVault(context: Context) : Vault {
    private val safe = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
    override val defaults: Defaults = PhoneDefaults(context.getSharedPreferences("quack", Context.MODE_PRIVATE))

    /** Whether a dashboard is kept, even if it cannot be read now. */
    val holds: Boolean get() = safe.contains(NAME)

    @Synchronized
    override fun load(): Dashboard? {
        val (iv, sealed) = safe.getString(NAME, null)?.split(" ")?.takeIf { it.size == 2 }?.map { Base64.decode(it, Base64.NO_WRAP) } ?: return null
        // The key can be gone, for example after the phone's credentials were cleared. Then the phone has to be paired again.
        return try {
            val open = cipher(Cipher.DECRYPT_MODE, key() ?: return null, iv)
            Dashboard.read(JSON.parse(open.doFinal(sealed)) ?: return null)
        } catch (_: Exception) { null }
    }

    @Synchronized
    override fun save(dashboard: Dashboard?): Boolean {
        if (dashboard == null) {
            runCatching { store().deleteEntry(NAME) }
            return safe.edit().remove(NAME).commit()
        }
        return try {
            val close = cipher(Cipher.ENCRYPT_MODE, key() ?: made())
            val sealed = close.doFinal(dashboard.json.line.encodeToByteArray())
            safe.edit().putString(NAME, listOf(close.iv, sealed).joinToString(" ") { Base64.encodeToString(it, Base64.NO_WRAP) }).commit()
        } catch (_: Exception) { false }
    }

    private fun store() = KeyStore.getInstance(STORE).apply { load(null) }
    private fun key(): SecretKey? = store().getKey(NAME, null) as? SecretKey
    private fun made(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply {
        init(
            KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
        )
    }.generateKey()
    private fun cipher(mode: Int, key: SecretKey, iv: ByteArray? = null) =
        Cipher.getInstance("AES/GCM/NoPadding").apply { if (iv == null) init(mode, key) else init(mode, key, GCMParameterSpec(128, iv)) }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val NAME = "dashboard"
    }
}

/** Small values in the app's own preferences. */
private class PhoneDefaults(private val store: SharedPreferences) : Defaults {
    override fun get(key: String): String? = store.getString(key, null)
    override fun set(key: String, value: String?) = store.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
}
