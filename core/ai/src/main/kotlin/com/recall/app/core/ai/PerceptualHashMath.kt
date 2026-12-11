package com.recall.app.core.ai

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Pure-JVM perceptual hashing algorithms (`dHash` 64-bit gradient hash and `pHash` 64-bit DCT hash)
 * plus Hamming distance utilities for Recall Clean (`Module 11`).
 */
object PerceptualHashMath {

    const val DHASH_WIDTH = 9
    const val DHASH_HEIGHT = 8
    const val PHASH_SIZE = 32
    private const val DCT_LOW_FREQ_SIZE = 8

    private val cosineTable: Array<DoubleArray> = Array(PHASH_SIZE) { u ->
        DoubleArray(PHASH_SIZE) { x ->
            cos(((2.0 * x + 1.0) * u * PI) / (2.0 * PHASH_SIZE))
        }
    }

    private val alphaCoeff: DoubleArray = DoubleArray(PHASH_SIZE) { k ->
        if (k == 0) sqrt(1.0 / PHASH_SIZE) else sqrt(2.0 / PHASH_SIZE)
    }

    /**
     * Computes a 64-bit difference hash from row-major [gray9x8] luminance values (size >= 72).
     */
    fun computeDHashFromGrayscale(gray9x8: DoubleArray): Long {
        require(gray9x8.size >= DHASH_WIDTH * DHASH_HEIGHT) {
            "Expected at least ${DHASH_WIDTH * DHASH_HEIGHT} grayscale samples for dHash"
        }
        var hash = 0L
        var bit = 0
        for (y in 0 until DHASH_HEIGHT) {
            val rowOffset = y * DHASH_WIDTH
            for (x in 0 until (DHASH_WIDTH - 1)) {
                if (gray9x8[rowOffset + x] < gray9x8[rowOffset + x + 1]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    /**
     * Computes a 64-bit 2D-DCT perceptual hash from row-major [gray32x32] luminance values (size >= 1024).
     */
    fun computePHashFromGrayscale(gray32x32: DoubleArray): Long {
        require(gray32x32.size >= PHASH_SIZE * PHASH_SIZE) {
            "Expected at least ${PHASH_SIZE * PHASH_SIZE} grayscale samples for pHash"
        }
        val sampleCount = PHASH_SIZE * PHASH_SIZE
        var mean = 0.0
        for (i in 0 until sampleCount) mean += gray32x32[i]
        mean /= sampleCount
        val centered = DoubleArray(sampleCount) { i -> gray32x32[i] - mean }

        val lowFreq = DoubleArray(DCT_LOW_FREQ_SIZE * DCT_LOW_FREQ_SIZE)
        var idx = 0
        for (u in 0 until DCT_LOW_FREQ_SIZE) {
            for (v in 0 until DCT_LOW_FREQ_SIZE) {
                lowFreq[idx++] = computeDctCoefficient(centered, u, v)
            }
        }

        val acCoeffs = lowFreq.drop(1).sorted()
        val median = acCoeffs[acCoeffs.size / 2]

        var hash = 0L
        for (i in 1 until lowFreq.size) {
            if (lowFreq[i] > median) {
                hash = hash or (1L shl i)
            }
        }
        return hash
    }

    private fun computeDctCoefficient(gray32x32: DoubleArray, u: Int, v: Int): Double {
        var sum = 0.0
        for (y in 0 until PHASH_SIZE) {
            val cy = cosineTable[u][y]
            val rowOff = y * PHASH_SIZE
            for (x in 0 until PHASH_SIZE) {
                sum += gray32x32[rowOff + x] * cy * cosineTable[v][x]
            }
        }
        return alphaCoeff[u] * alphaCoeff[v] * sum
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun rgbToLuminance(argb: Int): Double {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return 0.299 * r + 0.587 * g + 0.114 * b
    }
}
