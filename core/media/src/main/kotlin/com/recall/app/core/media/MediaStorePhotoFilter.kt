package com.recall.app.core.media

import com.recall.app.core.database.dao.MediaStoreUriRow
import com.recall.app.core.model.AutoImportScope
import java.util.Locale

data class MediaStoreCandidate(
    val mediaId: Long,
    val displayName: String?,
    val relativePath: String?,
    val bucketDisplayName: String?,
    val mimeType: String?,
    val dateTakenMs: Long?,
    val dateAddedSeconds: Long?,
    val sizeBytes: Long,
    val isPending: Boolean,
    val isTrashed: Boolean,
)

/**
 * Pure filtering & timestamp normalization logic for MediaStore automatic import.
 * Supports both [AutoImportScope.ALL_PHOTOS] and OEM-resilient [AutoImportScope.SCREENSHOTS_ONLY].
 */
object MediaStorePhotoFilter {

    private val screenshotPathHints = listOf("screenshot", "screencapture", "screen_capture", "screen capture")
    private val hiddenTrashHints = listOf(".thumbnails", ".trashed", "/.trash")
    private val screenshotNamePrefixes = listOf("screenshot_", "screenshot-", "screen_shot", "screen-")

    fun shouldImport(candidate: MediaStoreCandidate, scope: AutoImportScope): Boolean {
        val path = candidate.relativePath?.lowercase(Locale.ROOT).orEmpty()
        val bucket = candidate.bucketDisplayName?.lowercase(Locale.ROOT).orEmpty()
        val name = candidate.displayName?.lowercase(Locale.ROOT).orEmpty()
        if (!isVisibleImage(candidate, path, bucket, name)) return false

        return when (scope) {
            AutoImportScope.ALL_PHOTOS -> true
            AutoImportScope.SCREENSHOTS_ONLY -> matchesScreenshot(path, bucket, name)
        }
    }

    fun resolveCapturedAtMs(candidate: MediaStoreCandidate): Long? {
        val taken = candidate.dateTakenMs?.takeIf { it > 0L }
        if (taken != null) return taken
        val addedSec = candidate.dateAddedSeconds?.takeIf { it > 0L } ?: return null
        return addedSec * 1_000L
    }

    /**
     * Computes IDs needing [MEDIA_UNAVAILABLE] or restored [AVAILABLE] status transitions
     * strictly when the MediaStore cursor completed a full pass without early truncation.
     */
    fun reconcileStatusDiffs(
        existingRows: List<MediaStoreUriRow>,
        liveUris: Set<String>,
        fullScanCompleted: Boolean,
    ): Pair<List<String>, List<String>> {
        if (!fullScanCompleted || existingRows.isEmpty()) return emptyList<String>() to emptyList()
        val toMarkUnavailable = ArrayList<String>()
        val toRestoreAvailable = ArrayList<String>()
        for (row in existingRows) {
            val isLive = row.sourceUri in liveUris
            if (!isLive && row.mediaStatus == "AVAILABLE") {
                toMarkUnavailable.add(row.id)
            } else if (isLive && row.mediaStatus != "AVAILABLE") {
                toRestoreAvailable.add(row.id)
            }
        }
        return toMarkUnavailable to toRestoreAvailable
    }

    private fun isVisibleImage(candidate: MediaStoreCandidate, path: String, bucket: String, name: String): Boolean {
        val mime = candidate.mimeType?.lowercase(Locale.ROOT).orEmpty()
        val validMime = mime.isBlank() || mime.startsWith("image/")
        val hiddenOrTemp = hiddenTrashHints.any { hint -> path.contains(hint) || bucket.contains(hint) } ||
            name.startsWith(".pending-") ||
            name.startsWith(".trashed-")
        return !candidate.isPending && !candidate.isTrashed && candidate.sizeBytes > 0L && validMime && !hiddenOrTemp
    }

    private fun matchesScreenshot(path: String, bucket: String, name: String): Boolean {
        if (screenshotPathHints.any { hint -> path.contains(hint) || bucket.contains(hint) }) return true
        return screenshotNamePrefixes.any { prefix -> name.startsWith(prefix) }
    }
}
