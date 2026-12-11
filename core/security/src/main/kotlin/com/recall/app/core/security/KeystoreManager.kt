package com.recall.app.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure-JVM wire encoding and AES/GCM cipher operations for [KeystoreManager.EncryptedPayload].
 */
object AesGcmPayloadCodec {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH_BITS = 128

    fun encryptWithKey(key: SecretKey, plaintext: ByteArray): KeystoreManager.EncryptedPayload {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ciphertext = cipher.doFinal(plaintext)
        return KeystoreManager.EncryptedPayload(iv = cipher.iv, ciphertext = ciphertext)
    }

    fun decryptWithKey(key: SecretKey, payload: KeystoreManager.EncryptedPayload): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, payload.iv)
        cipher.init(Cipher.DECRYPT_MODE, key, spec)
        return cipher.doFinal(payload.ciphertext)
    }

    fun encodeToBase64(payload: KeystoreManager.EncryptedPayload): String {
        require(payload.iv.size in 1..255) { "Invalid GCM IV length: ${payload.iv.size}" }
        val combined = ByteArray(1 + payload.iv.size + payload.ciphertext.size)
        combined[0] = payload.iv.size.toByte()
        payload.iv.copyInto(combined, destinationOffset = 1)
        payload.ciphertext.copyInto(combined, destinationOffset = 1 + payload.iv.size)
        return Base64.getEncoder().encodeToString(combined)
    }

    fun decodeFromBase64(encoded: String): KeystoreManager.EncryptedPayload {
        val combined = Base64.getDecoder().decode(encoded)
        require(combined.size >= 2) { "Corrupt encrypted payload" }
        val ivLen = combined[0].toInt() and 0xFF
        require(ivLen in 1 until combined.size) { "Invalid IV header length" }
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
        return KeystoreManager.EncryptedPayload(iv = iv, ciphertext = ciphertext)
    }
}

/**
 * Direct Android Keystore AES/GCM/NoPadding helper replacing deprecated security-crypto.
 */
@Singleton
class KeystoreManager @Inject constructor() {

    fun encrypt(alias: String, plaintext: ByteArray): EncryptedPayload =
        AesGcmPayloadCodec.encryptWithKey(getOrCreateKey(alias), plaintext)

    fun decrypt(alias: String, payload: EncryptedPayload): ByteArray =
        AesGcmPayloadCodec.decryptWithKey(getOrCreateKey(alias), payload)

    fun encryptString(alias: String, plaintext: String): String {
        val payload = encrypt(alias, plaintext.toByteArray(StandardCharsets.UTF_8))
        return AesGcmPayloadCodec.encodeToBase64(payload)
    }

    fun decryptString(alias: String, encoded: String): String {
        val payload = AesGcmPayloadCodec.decodeFromBase64(encoded)
        return String(decrypt(alias, payload), StandardCharsets.UTF_8)
    }

    fun deleteKey(alias: String) {
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(alias)) {
                keyStore.deleteEntry(alias)
            }
        }
    }

    private fun getOrCreateKey(alias: String): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_SIZE_BITS)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    data class EncryptedPayload(val iv: ByteArray, val ciphertext: ByteArray) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is EncryptedPayload) return false
            return iv.contentEquals(other.iv) && ciphertext.contentEquals(other.ciphertext)
        }

        override fun hashCode(): Int = 31 * iv.contentHashCode() + ciphertext.contentHashCode()
    }

    companion object {
        const val VAULT_KEY_ALIAS = "recall_vault_aes_key"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_KEY_SIZE_BITS = 256
    }
}
