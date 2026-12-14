package com.recall.app.core.ai

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Extracts human-readable dominant color names and a compact 3x3 spatial RGB signature
 * (27 bytes) for visual search ("blue shirt") and image-to-image similarity matching.
 */
object DominantColorAnalyzer {

    private const val GRID_DIM = 3
    private const val SIGNATURE_BYTES = GRID_DIM * GRID_DIM * 3
    private const val SAMPLE_EDGE = 48

    data class ColorFeatures(val dominantColors: List<String>, val colorSignature: ByteArray) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ColorFeatures) return false
            return dominantColors == other.dominantColors && colorSignature.contentEquals(other.colorSignature)
        }

        override fun hashCode(): Int = dominantColors.hashCode() * 31 + colorSignature.contentHashCode()
    }

    fun analyzeBitmap(bitmap: Bitmap): ColorFeatures {
        val scaled = if (bitmap.width > SAMPLE_EDGE || bitmap.height > SAMPLE_EDGE) {
            Bitmap.createScaledBitmap(bitmap, SAMPLE_EDGE, SAMPLE_EDGE, true)
        } else {
            bitmap
        }
        return try {
            val pixels = IntArray(scaled.width * scaled.height)
            scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
            analyzePixels(pixels, scaled.width, scaled.height)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    fun analyzePixels(pixels: IntArray, width: Int, height: Int): ColorFeatures {
        if (pixels.isEmpty() || width <= 0 || height <= 0) {
            return ColorFeatures(emptyList(), ByteArray(SIGNATURE_BYTES))
        }

        val colorCounts = LinkedHashMap<String, Int>()
        val borderColorCounts = LinkedHashMap<String, Int>()
        val cellRed = LongArray(GRID_DIM * GRID_DIM)
        val cellGreen = LongArray(GRID_DIM * GRID_DIM)
        val cellBlue = LongArray(GRID_DIM * GRID_DIM)
        val cellCount = IntArray(GRID_DIM * GRID_DIM)
        var borderPixels = 0

        for (y in 0 until height) {
            val gy = (y * GRID_DIM / height).coerceIn(0, GRID_DIM - 1)
            val inCenterY = y in (height / 5)..(height * 4 / 5)
            for (x in 0 until width) {
                val gx = (x * GRID_DIM / width).coerceIn(0, GRID_DIM - 1)
                val argb = pixels[y * width + x]
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF

                val cellIdx = gy * GRID_DIM + gx
                cellRed[cellIdx] += r.toLong()
                cellGreen[cellIdx] += g.toLong()
                cellBlue[cellIdx] += b.toLong()
                cellCount[cellIdx]++

                val weight = if (inCenterY && x in (width / 5)..(width * 4 / 5)) 2 else 1
                val colorName = classifyRgbColor(r, g, b)
                colorCounts[colorName] = (colorCounts[colorName] ?: 0) + weight
                if (isBorderPixel(x, y, width, height)) {
                    borderPixels++
                    borderColorCounts[colorName] = (borderColorCounts[colorName] ?: 0) + 1
                }
            }
        }

        val signature = ByteArray(SIGNATURE_BYTES)
        for (cell in 0 until (GRID_DIM * GRID_DIM)) {
            val count = cellCount[cell].coerceAtLeast(1)
            val base = cell * 3
            signature[base] = (cellRed[cell] / count).toInt().coerceIn(0, 255).toByte()
            signature[base + 1] = (cellGreen[cell] / count).toInt().coerceIn(0, 255).toByte()
            signature[base + 2] = (cellBlue[cell] / count).toInt().coerceIn(0, 255).toByte()
        }

        val totalWeight = colorCounts.values.sum().coerceAtLeast(1)
        val topColors = selectTopColors(colorCounts, totalWeight, borderColorCounts, borderPixels.coerceAtLeast(1))
        return ColorFeatures(dominantColors = topColors, colorSignature = signature)
    }

    private fun selectTopColors(
        counts: Map<String, Int>,
        totalWeight: Int,
        borderCounts: Map<String, Int>,
        borderTotal: Int,
    ): List<String> {
        val sorted = counts.entries.sortedByDescending { it.value }
        val nonNeutral = sorted.filter {
            it.key !in NEUTRAL_COLORS && it.value >= (totalWeight * 0.05f)
        }.map { it.key }
        val dominantBg = borderCounts.entries
            .firstOrNull { it.key in setOf("Black", "White") && it.value >= (borderTotal * 0.45f) }
            ?.key
        if (nonNeutral.isNotEmpty()) {
            val neutrals = sorted.filter {
                it.key in NEUTRAL_COLORS && it.value >= (totalWeight * 0.16f)
            }.map { it.key }
            return (nonNeutral + listOfNotNull(dominantBg) + neutrals).distinct().take(4)
        }
        return (listOfNotNull(dominantBg) + sorted.filter { it.value >= (totalWeight * 0.12f) }.map { it.key })
            .distinct()
            .take(4)
    }

    internal fun classifyRgbColor(r: Int, g: Int, b: Int): String {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val maxC = max(rf, max(gf, bf))
        val minC = min(rf, min(gf, bf))
        val delta = maxC - minC
        val saturation = if (maxC == 0f) 0f else delta / maxC

        val hue = computeHueDegrees(rf, gf, bf, maxC, delta)
        val neutral = classifyNeutralColor(maxC, saturation)
        return neutral ?: classifyChromaticHue(hue, maxC, saturation)
    }

    private fun computeHueDegrees(r: Float, g: Float, b: Float, maxC: Float, delta: Float): Float {
        if (delta == 0f) return 0f
        val raw = when (maxC) {
            r -> ((g - b) / delta) % 6f
            g -> ((b - r) / delta) + 2f
            else -> ((r - g) / delta) + 4f
        } * 60f
        return if (raw < 0f) raw + 360f else raw
    }

    private fun classifyNeutralColor(value: Float, saturation: Float): String? = when {
        value < 0.16f -> "Black"
        value > 0.84f && saturation < 0.16f -> "White"
        saturation < 0.18f -> "Gray"
        else -> null
    }

    private fun classifyChromaticHue(hue: Float, value: Float, saturation: Float): String = if (hue < 162f) {
        classifyWarmHue(hue, value, saturation)
    } else {
        classifyCoolHue(hue, value, saturation)
    }

    private fun classifyWarmHue(hue: Float, value: Float, saturation: Float): String = when {
        hue < 15f -> if (value < 0.45f && saturation < 0.55f) "Brown" else "Red"
        hue < 42f -> if (value < 0.55f) "Brown" else "Orange"
        hue < 68f -> "Yellow"
        else -> "Green"
    }

    private fun classifyCoolHue(hue: Float, value: Float, saturation: Float): String = when {
        hue >= 340f -> if (value < 0.45f && saturation < 0.55f) "Brown" else "Red"
        hue < 198f -> "Cyan"
        hue < 252f -> if (value < 0.48f) "Navy" else "Blue"
        hue >= 298f && value > 0.65f && saturation < 0.65f -> "Pink"
        else -> "Purple"
    }

    fun signatureSimilarity(a: ByteArray?, b: ByteArray?): Double {
        val valid = a != null && b != null && a.size == SIGNATURE_BYTES && b.size == SIGNATURE_BYTES
        if (!valid) return 0.0
        var sumAbsDiff = 0L
        for (i in 0 until SIGNATURE_BYTES) {
            val va = a[i].toInt() and 0xFF
            val vb = b[i].toInt() and 0xFF
            sumAbsDiff += abs(va - vb)
        }
        val maxDiff = SIGNATURE_BYTES * 255.0
        return (1.0 - (sumAbsDiff / maxDiff)).coerceIn(0.0, 1.0)
    }

    private val NEUTRAL_COLORS = setOf("White", "Gray", "Black")
}

private fun isBorderPixel(x: Int, y: Int, width: Int, height: Int): Boolean {
    val bx = (width / 8).coerceAtLeast(1)
    val by = (height / 8).coerceAtLeast(1)
    return x < bx || x >= width - bx || y < by || y >= height - by
}
