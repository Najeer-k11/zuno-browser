package com.zuno.browser.browser

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One saved login in the encrypted vault. Plaintext exists only in memory while unlocked. */
data class PasswordEntry(
    val id: String = UUID.randomUUID().toString(),
    var host: String,
    var url: String = "",
    var username: String = "",
    var password: String = "",
    val created: Long = System.currentTimeMillis(),
    var lastUsed: Long = 0L,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("h", host).put("u", url).put("n", username)
        .put("p", password).put("ts", created).put("lu", lastUsed)

    companion object {
        fun fromJson(o: JSONObject) = PasswordEntry(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
            host = o.optString("h"),
            url = o.optString("u"),
            username = o.optString("n"),
            password = o.optString("p"),
            created = o.optLong("ts"),
            lastUsed = o.optLong("lu"),
        )
    }
}

/** A captured login waiting for the user's save decision. */
data class PendingLogin(
    val host: String,
    val url: String,
    val username: String,
    val password: String,
)

/**
 * Vault encryption: AES-256-GCM with a non-exportable AndroidKeyStore key.
 * The stored form is Base64(12-byte IV || ciphertext); plaintext JSON never touches disk.
 */
object VaultCrypto {
    private const val ALIAS = "zuno_vault_key"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val combined = cipher.iv + cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > IV_BYTES) { "vault data too short" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(),
            GCMParameterSpec(TAG_BITS, combined.copyOfRange(0, IV_BYTES)),
        )
        return String(cipher.doFinal(combined.copyOfRange(IV_BYTES, combined.size)), Charsets.UTF_8)
    }
}
