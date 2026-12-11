package com.recall.app.core.security

import com.google.common.truth.Truth.assertThat
import java.nio.charset.StandardCharsets
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertThrows
import org.junit.Test

class AesGcmPayloadCodecTest {

    private fun testAes256Key(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `encrypts and decrypts roundtrip cleanly with distinct random IVs and tamper rejection`() {
        val key = testAes256Key()
        val secretBytes = "UPI TXN 432981054712 ₹1,485".toByteArray(StandardCharsets.UTF_8)

        val payload1 = AesGcmPayloadCodec.encryptWithKey(key, secretBytes)
        val payload2 = AesGcmPayloadCodec.encryptWithKey(key, secretBytes)

        assertThat(payload1.iv).hasLength(12)
        assertThat(payload1.iv.contentEquals(payload2.iv)).isFalse()

        val encoded = AesGcmPayloadCodec.encodeToBase64(payload1)
        val decodedPayload = AesGcmPayloadCodec.decodeFromBase64(encoded)
        val decrypted = AesGcmPayloadCodec.decryptWithKey(key, decodedPayload)
        assertThat(String(decrypted, StandardCharsets.UTF_8)).isEqualTo("UPI TXN 432981054712 ₹1,485")

        val tampered = decodedPayload.copy(
            ciphertext = decodedPayload.ciphertext.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() },
        )
        assertThrows(AEADBadTagException::class.java) {
            AesGcmPayloadCodec.decryptWithKey(key, tampered)
        }
    }
}
