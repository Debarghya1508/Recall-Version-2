package com.recall.app.core.database

import com.google.common.truth.Truth.assertThat
import kotlin.math.abs
import org.junit.Test

class VectorBlobCodecTest {
    @Test
    fun `quantizeInt8 preserves cosine similarity within tight bound`() {
        val rawA = FloatArray(384) { idx -> ((idx % 17) - 8) / 10f }
        val rawB = FloatArray(384) { idx -> ((idx % 13) - 6) / 10f }

        val normA = VectorBlobCodec.l2Normalize(rawA)
        val normB = VectorBlobCodec.l2Normalize(rawB)

        var exactDot = 0f
        for (i in normA.indices) exactDot += normA[i] * normB[i]

        val quantizedB = VectorBlobCodec.quantizeInt8(normB)
        val approxDot = VectorBlobCodec.dotProductNormalizedInt8(
            normA,
            quantizedB.bytes,
            quantizedB.scale,
        )

        assertThat(abs(exactDot - approxDot)).isLessThan(0.02f)
    }

    @Test
    fun `dequantizeInt8 reconstructs normalized vector approximately`() {
        val norm = VectorBlobCodec.l2Normalize(floatArrayOf(3f, 4f, 0f, -5f))
        val q = VectorBlobCodec.quantizeInt8(norm)
        val reconstructed = VectorBlobCodec.dequantizeInt8(q.bytes, q.scale)

        for (i in norm.indices) {
            assertThat(abs(norm[i] - reconstructed[i])).isLessThan(0.01f)
        }
    }
}
