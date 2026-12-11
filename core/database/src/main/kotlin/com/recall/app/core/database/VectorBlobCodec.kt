package com.recall.app.core.database

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Encodes and decodes L2-normalized embedding vectors to compact Int8 or Float32 blobs.
 * Using Int8 reduces 10,000 x 384d vectors from ~15.4 MB to ~3.84 MB with minimal cosine drift.
 */
object VectorBlobCodec {
    data class QuantizedInt8(val bytes: ByteArray, val scale: Float) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is QuantizedInt8) return false
            return scale == other.scale && bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int = 31 * bytes.contentHashCode() + scale.hashCode()
    }

    fun l2Normalize(input: FloatArray): FloatArray {
        var normSq = 0.0
        for (v in input) normSq += v * v
        if (normSq <= 0.0) return input.copyOf()
        val invNorm = (1.0 / sqrt(normSq)).toFloat()
        return FloatArray(input.size) { idx -> input[idx] * invNorm }
    }

    fun quantizeInt8(normalized: FloatArray): QuantizedInt8 {
        var maxAbs = 0f
        for (v in normalized) {
            val a = abs(v)
            if (a > maxAbs) maxAbs = a
        }
        val scale = if (maxAbs > 0f) maxAbs / 127f else 1f
        val invScale = 1f / scale
        val out = ByteArray(normalized.size)
        for (i in normalized.indices) {
            val q = (normalized[i] * invScale).toInt().coerceIn(-127, 127)
            out[i] = q.toByte()
        }
        return QuantizedInt8(bytes = out, scale = scale)
    }

    fun dequantizeInt8(bytes: ByteArray, scale: Float): FloatArray =
        FloatArray(bytes.size) { i -> bytes[i].toInt() * scale }

    fun dotProductNormalizedInt8(query: FloatArray, quantized: ByteArray, scale: Float): Float {
        require(query.size == quantized.size) {
            "Dimension mismatch: query=${query.size}, stored=${quantized.size}"
        }
        val len = query.size
        val unrolledEnd = len and UNROLL_MASK
        var acc0 = 0f
        var acc1 = 0f
        var acc2 = 0f
        var acc3 = 0f
        var i = 0
        while (i < unrolledEnd) {
            acc0 += query[i] * quantized[i].toInt()
            acc1 += query[i + 1] * quantized[i + 1].toInt()
            acc2 += query[i + 2] * quantized[i + 2].toInt()
            acc3 += query[i + 3] * quantized[i + 3].toInt()
            i += 4
        }
        var tail = 0f
        while (i < len) {
            tail += query[i] * quantized[i].toInt()
            i++
        }
        return ((acc0 + acc1) + (acc2 + acc3) + tail) * scale
    }

    private const val UNROLL_MASK = -4
}
