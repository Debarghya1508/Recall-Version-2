package com.recall.app.core.model

enum class AutoImportScope {
    ALL_PHOTOS,
    SCREENSHOTS_ONLY,
}

data class AutoSyncSummary(
    val scannedCount: Int,
    val newlyQueuedCount: Int,
    val skippedAlreadyIndexedCount: Int,
    val hasMorePending: Boolean = false,
)

enum class MediaAccessLevel {
    FULL,
    PARTIAL,
    NONE,
}

/**
 * Coordinates automatic MediaStore photo & screenshot discovery, incremental sync,
 * and background WorkManager content triggers when media access is granted.
 */
interface MediaAutoSyncManager {
    fun currentAccessLevel(): MediaAccessLevel

    suspend fun syncNow(): AppResult<AutoSyncSummary>

    fun ensureAutoSyncScheduled()

    fun rearmAfterBackgroundSync() = ensureAutoSyncScheduled()

    fun cancelAutoSync()
}
