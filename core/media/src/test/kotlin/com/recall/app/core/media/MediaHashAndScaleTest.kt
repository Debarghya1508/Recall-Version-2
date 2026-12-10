package com.recall.app.core.media

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import org.junit.Test

class MediaHashAndScaleTest {

    @Test
    fun `computeSha256Hex returns standard FIPS 180-4 digests`() {
        val emptyHash = MediaHashAndScale.computeSha256Hex(ByteArrayInputStream(ByteArray(0)))
        assertThat(emptyHash).isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")

        val abcHash = MediaHashAndScale.computeSha256Hex(ByteArrayInputStream("abc".toByteArray()))
        assertThat(abcHash).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    }

    @Test
    fun `computeInSampleSize downsamples tall scrolling screenshots safely`() {
        val sample = MediaHashAndScale.computeInSampleSize(
            width = 1440,
            height = 12000,
            maxDimensionPx = 2560,
        )
        assertThat(sample).isEqualTo(4)
        assertThat(12000 / sample).isAtMost(3000)

        val smallSample = MediaHashAndScale.computeInSampleSize(1080, 2400, 2560)
        assertThat(smallSample).isEqualTo(1)
    }
}
