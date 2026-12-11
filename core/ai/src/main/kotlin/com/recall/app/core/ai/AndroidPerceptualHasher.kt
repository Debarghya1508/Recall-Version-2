package com.recall.app.core.ai

import android.graphics.Bitmap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Android [Bitmap] implementation of [PerceptualHasher] computing 64-bit `dHash` and `pHash`
 * fingerprints cleanly without retaining extra scaled bitmaps.
 */
@Singleton
class AndroidPerceptualHasher @Inject constructor() : PerceptualHasher {

    override fun computeDHash(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            PerceptualHashMath.DHASH_WIDTH,
            PerceptualHashMath.DHASH_HEIGHT,
            true,
        )
        return try {
            val gray = extractLuminance(scaled, PerceptualHashMath.DHASH_WIDTH, PerceptualHashMath.DHASH_HEIGHT)
            PerceptualHashMath.computeDHashFromGrayscale(gray)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    override fun computePHash(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            PerceptualHashMath.PHASH_SIZE,
            PerceptualHashMath.PHASH_SIZE,
            true,
        )
        return try {
            val gray = extractLuminance(scaled, PerceptualHashMath.PHASH_SIZE, PerceptualHashMath.PHASH_SIZE)
            PerceptualHashMath.computePHashFromGrayscale(gray)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    private fun extractLuminance(bitmap: Bitmap, width: Int, height: Int): DoubleArray {
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return DoubleArray(pixels.size) { idx -> PerceptualHashMath.rgbToLuminance(pixels[idx]) }
    }
}
