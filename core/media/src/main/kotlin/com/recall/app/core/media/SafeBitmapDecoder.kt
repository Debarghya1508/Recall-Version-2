package com.recall.app.core.media

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SafeBitmapDecoder @Inject constructor(@ApplicationContext private val context: Context) {
    data class ImageMetadata(val width: Int, val height: Int, val capturedAtMs: Long?)

    fun readMetadata(privatePath: String?, sourceUri: String?): ImageMetadata? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val ok = openStream(privatePath, sourceUri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
            true
        } ?: false
        if (!ok || bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val exifTimestamp = runCatching {
            openStream(privatePath, sourceUri)?.use { stream ->
                val exif = ExifInterface(stream)
                exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let(::parseExifDate)
            }
        }.getOrNull()

        val mediaDate = exifTimestamp ?: queryMediaStoreDate(sourceUri)
        return ImageMetadata(
            width = bounds.outWidth,
            height = bounds.outHeight,
            capturedAtMs = mediaDate,
        )
    }

    fun decodeBoundedBitmap(privatePath: String?, sourceUri: String?, maxEdgePx: Int = MAX_OCR_EDGE_PX): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(privatePath, sourceUri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = MediaHashAndScale.computeInSampleSize(
            width = bounds.outWidth,
            height = bounds.outHeight,
            maxDimensionPx = maxEdgePx,
        )
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = try {
            openStream(privatePath, sourceUri)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (_: OutOfMemoryError) {
            null
        } ?: return null

        val orientation = runCatching {
            openStream(privatePath, sourceUri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        return applyExifOrientation(decoded, orientation)
    }

    fun writeThumbnailWebp(bitmap: Bitmap, screenshotId: String): String {
        val thumbsDir = File(context.filesDir, THUMBS_DIR).apply { mkdirs() }
        val outFile = File(thumbsDir, "$screenshotId.webp")
        val maxEdge = maxOf(bitmap.width, bitmap.height)
        val scaled = if (maxEdge > THUMB_MAX_EDGE_PX) {
            val scale = THUMB_MAX_EDGE_PX.toFloat() / maxEdge.toFloat()
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            bitmap
        }
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        FileOutputStream(outFile).use { fos ->
            scaled.compress(format, THUMB_QUALITY, fos)
        }
        if (scaled !== bitmap) scaled.recycle()
        return outFile.absolutePath
    }

    fun openStream(privatePath: String?, sourceUri: String?): InputStream? {
        if (!privatePath.isNullOrBlank()) {
            val file = File(privatePath)
            if (file.exists()) return FileInputStream(file)
        }
        if (!sourceUri.isNullOrBlank()) {
            val uri = Uri.parse(sourceUri)
            if (uri.scheme == ContentResolver.SCHEME_FILE && uri.path != null) {
                val f = File(uri.path!!)
                if (f.exists()) return FileInputStream(f)
            }
            return context.contentResolver.openInputStream(uri)
        }
        return null
    }

    private fun queryMediaStoreDate(sourceUri: String?): Long? {
        if (sourceUri.isNullOrBlank()) return null
        val uri = Uri.parse(sourceUri)
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Images.Media.DATE_TAKEN),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val col = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                    if (col >= 0 && !cursor.isNull(col)) cursor.getLong(col) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun parseExifDate(raw: String): Long? = runCatching {
        SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(raw)?.time
    }.getOrNull()

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    companion object {
        const val MAX_OCR_EDGE_PX = 1920
        const val THUMB_MAX_EDGE_PX = 512
        const val THUMB_QUALITY = 75
        const val THUMBS_DIR = "thumbs"
        const val MEDIA_DIR = "media"
    }
}
