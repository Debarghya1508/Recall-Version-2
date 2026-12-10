package com.recall.app.core.media

import java.io.InputStream
import java.security.MessageDigest
import kotlin.math.max

/**
 * Pure JVM-testable media math and hashing utilities.
 */
object MediaHashAndScale {

    fun computeSha256Hex(inputStream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var read = inputStream.read(buffer)
        while (read != -1) {
            digest.update(buffer, 0, read)
            read = inputStream.read(buffer)
        }
        return digest.digest().joinToString(separator = "") { byte -> "%02x".format(byte) }
    }

    /**
     * Computes power-of-two inSampleSize so the longest decoded edge stays <= [maxDimensionPx].
     */
    fun computeInSampleSize(width: Int, height: Int, maxDimensionPx: Int): Int {
        if (width <= 0 || height <= 0 || maxDimensionPx <= 0) return 1
        var inSampleSize = 1
        var longest = max(width, height)
        while (longest / 2 >= maxDimensionPx) {
            inSampleSize *= 2
            longest /= 2
        }
        return inSampleSize
    }
}
