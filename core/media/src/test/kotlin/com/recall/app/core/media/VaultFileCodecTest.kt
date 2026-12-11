package com.recall.app.core.media

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class VaultFileCodecTest {

    @Test
    fun `binary vault codec roundtrips iv and ciphertext and rejects corrupted header`() {
        val iv = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
        val cipher = byteArrayOf(100, 101, 102, 103, 104)

        val encoded = VaultFileCodec.encode(iv, cipher)
        val decoded = VaultFileCodec.decode(encoded)

        assertThat(decoded.iv).isEqualTo(iv)
        assertThat(decoded.ciphertext).isEqualTo(cipher)

        assertThrows(IllegalArgumentException::class.java) {
            VaultFileCodec.decode(byteArrayOf(50, 1, 2, 3))
        }
    }
}
