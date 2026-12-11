package com.recall.app.core.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.DuplicateDao
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.AutoImportScope
import com.recall.app.core.model.AutoSyncSummary
import com.recall.app.core.model.MediaAccessLevel
import com.recall.app.core.model.MediaAutoSyncManager
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.ScreenshotSourceType
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class MediaAutoSyncManagerImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val duplicateDao: DuplicateDao,
    private val ingestionCoordinator: MediaIngestionCoordinator,
    private val preferencesRepository: UserPreferencesRepository,
    private val logger: RecallLogger,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : MediaAutoSyncManager {

    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }
    private val observerScope by lazy { CoroutineScope(SupervisorJob() + ioDispatcher) }
    private val syncMutex = Mutex()
    private var observerRegistered = false
    private var debounceSyncJob: Job? = null

    private val mediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            onChange(selfChange, null)
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            debounceSyncJob?.cancel()
            debounceSyncJob = observerScope.launch {
                // Allow OEM screenshot writers time to clear IS_PENDING before opening ContentResolver stream.
                delay(OBSERVER_DEBOUNCE_MS)
                syncNow()
            }
        }
    }

    override fun currentAccessLevel(): MediaAccessLevel = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
            val full = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES,
            ) == PackageManager.PERMISSION_GRANTED
            val partial = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            ) == PackageManager.PERMISSION_GRANTED
            when {
                full -> MediaAccessLevel.FULL
                partial -> MediaAccessLevel.PARTIAL
                else -> MediaAccessLevel.NONE
            }
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_MEDIA_IMAGES,
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                MediaAccessLevel.FULL
            } else {
                MediaAccessLevel.NONE
            }
        }
        else -> {
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                MediaAccessLevel.FULL
            } else {
                MediaAccessLevel.NONE
            }
        }
    }

    override suspend fun syncNow(): AppResult<AutoSyncSummary> = observerScope.async {
        syncMutex.withLock {
            val prefs = preferencesRepository.preferences.first()
            val accessLevel = currentAccessLevel()
            if (!prefs.autoImportScreenshots || accessLevel == MediaAccessLevel.NONE) {
                return@withLock AppResult.Success(AutoSyncSummary(0, 0, 0, hasMorePending = false))
            }

            runCatching {
                val knownUris = duplicateDao.findKnownSourceUris().toHashSet()
                val scanResult = queryUnindexedMedia(prefs.autoImportScope, knownUris)
                if (scanResult.completedFullCursor && accessLevel == MediaAccessLevel.FULL) {
                    reconcileDeletedMedia(scanResult.liveUris)
                }
                if (scanResult.sourcesToImport.isEmpty()) {
                    return@runCatching AppResult.Success(
                        AutoSyncSummary(
                            scannedCount = scanResult.scannedCount,
                            newlyQueuedCount = 0,
                            skippedAlreadyIndexedCount = scanResult.alreadyKnownCount,
                            hasMorePending = false,
                        ),
                    )
                }

                when (val importResult = ingestionCoordinator.enqueueImport(scanResult.sourcesToImport)) {
                    is AppResult.Success -> {
                        if (scanResult.hasMorePending) {
                            scheduleBackfillContinuation()
                        }
                        AppResult.Success(
                            AutoSyncSummary(
                                scannedCount = scanResult.scannedCount,
                                newlyQueuedCount = importResult.value.enqueuedCount,
                                skippedAlreadyIndexedCount =
                                scanResult.alreadyKnownCount + importResult.value.deduplicatedSkippedCount,
                                hasMorePending = scanResult.hasMorePending,
                            ),
                        )
                    }
                    is AppResult.Failure -> importResult
                }
            }.getOrElse { error ->
                logger.e(TAG, "MediaStore sync failed", error)
                AppResult.Failure(AppError.StorageIo("Unable to scan device media library"))
            }
        }
    }.await()

    override fun ensureAutoSyncScheduled() {
        enqueueTriggerWatcher(ExistingWorkPolicy.KEEP)
    }

    override fun rearmAfterBackgroundSync() {
        enqueueTriggerWatcher(ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    private fun enqueueTriggerWatcher(policy: ExistingWorkPolicy) {
        if (currentAccessLevel() == MediaAccessLevel.NONE) return
        registerContentObserverIfNeeded()
        val constraints = Constraints.Builder()
            .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
            .setTriggerContentUpdateDelay(2, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(10, TimeUnit.SECONDS)
            .build()
        val request = OneTimeWorkRequestBuilder<AutoSyncScreenshotsWorker>()
            .setConstraints(constraints)
            .addTag(WORK_TAG_AUTOSYNC)
            .build()
        workManager.enqueueUniqueWork(
            AutoSyncScreenshotsWorker.UNIQUE_TRIGGER_WORK,
            policy,
            request,
        )
    }

    override fun cancelAutoSync() {
        debounceSyncJob?.cancel()
        unregisterContentObserverIfNeeded()
        workManager.cancelUniqueWork(AutoSyncScreenshotsWorker.UNIQUE_TRIGGER_WORK)
        workManager.cancelUniqueWork(AutoSyncScreenshotsWorker.UNIQUE_BACKFILL_WORK)
    }

    @Synchronized
    private fun registerContentObserverIfNeeded() {
        if (observerRegistered) return
        runCatching {
            context.contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                mediaObserver,
            )
            observerRegistered = true
        }.onFailure { err ->
            logger.w(TAG, "Unable to register MediaStore observer: ${err.message}")
        }
    }

    @Synchronized
    private fun unregisterContentObserverIfNeeded() {
        if (!observerRegistered) return
        runCatching {
            context.contentResolver.unregisterContentObserver(mediaObserver)
        }
        observerRegistered = false
    }

    private fun scheduleBackfillContinuation() {
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .build()
        val request = OneTimeWorkRequestBuilder<AutoSyncScreenshotsWorker>()
            .setInitialDelay(5, TimeUnit.SECONDS)
            .setConstraints(constraints)
            .addTag(WORK_TAG_AUTOSYNC)
            .build()
        workManager.enqueueUniqueWork(
            AutoSyncScreenshotsWorker.UNIQUE_BACKFILL_WORK,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    private suspend fun reconcileDeletedMedia(liveUris: Set<String>) {
        val existing = duplicateDao.findMediaStoreReconciliationRows()
        val (toUnavailable, toAvailable) = MediaStorePhotoFilter.reconcileStatusDiffs(
            existingRows = existing,
            liveUris = liveUris,
            fullScanCompleted = true,
        )
        toUnavailable.chunked(SQLITE_STATUS_BATCH).forEach { chunk ->
            duplicateDao.markMediaStatusBatch(chunk, MediaStatus.MEDIA_UNAVAILABLE.name)
        }
        toAvailable.chunked(SQLITE_STATUS_BATCH).forEach { chunk ->
            duplicateDao.markMediaStatusBatch(chunk, MediaStatus.AVAILABLE.name)
        }
        if (toUnavailable.isNotEmpty() || toAvailable.isNotEmpty()) {
            logger.d(
                TAG,
                "Reconciled MediaStore entries unavailable=${toUnavailable.size} restored=${toAvailable.size}",
            )
        }
    }

    private fun queryUnindexedMedia(scope: AutoImportScope, knownUris: Set<String>): MediaScanResult {
        val state = ScanAccumulator()
        var completedFullCursor = false
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            buildMediaProjection(),
            null,
            null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val cols = CursorColumns(cursor)
            while (cursor.moveToNext() && !state.hasMorePending) {
                state.acceptCandidate(cols.readCandidate(cursor), scope, knownUris)
            }
            completedFullCursor = !state.hasMorePending
        }
        return state.toResult(completedFullCursor)
    }

    private class ScanAccumulator {
        private val sources = ArrayList<ImportedSource>()
        private val liveUris = HashSet<String>()
        private var scannedCount = 0
        private var alreadyKnownCount = 0
        var hasMorePending = false
            private set

        fun acceptCandidate(candidate: MediaStoreCandidate, scope: AutoImportScope, knownUris: Set<String>) {
            val contentUri = ContentUris.withAppendedId(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                candidate.mediaId,
            ).toString()
            if (!candidate.isPending && !candidate.isTrashed && candidate.sizeBytes > 0L) {
                liveUris.add(contentUri)
            }
            if (!MediaStorePhotoFilter.shouldImport(candidate, scope)) return
            scannedCount++

            when {
                contentUri in knownUris -> alreadyKnownCount++
                sources.size >= MAX_BATCH_PER_SYNC -> hasMorePending = true
                else -> sources.add(
                    ImportedSource(
                        uriString = contentUri,
                        sourceType = ScreenshotSourceType.MEDIASTORE,
                        capturedAtMsHint = MediaStorePhotoFilter.resolveCapturedAtMs(candidate),
                    ),
                )
            }
        }

        fun toResult(completedFullCursor: Boolean): MediaScanResult = MediaScanResult(
            sourcesToImport = sources,
            liveUris = liveUris,
            scannedCount = scannedCount,
            alreadyKnownCount = alreadyKnownCount,
            hasMorePending = hasMorePending,
            completedFullCursor = completedFullCursor,
        )
    }

    private fun buildMediaProjection(): Array<String> = buildList {
        add(MediaStore.Images.Media._ID)
        add(MediaStore.Images.Media.DISPLAY_NAME)
        add(MediaStore.Images.Media.MIME_TYPE)
        add(MediaStore.Images.Media.DATE_TAKEN)
        add(MediaStore.Images.Media.DATE_ADDED)
        add(MediaStore.Images.Media.SIZE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(MediaStore.Images.Media.RELATIVE_PATH)
            add(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            add(MediaStore.Images.Media.IS_PENDING)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            add(MediaStore.Images.Media.IS_TRASHED)
        }
    }.toTypedArray()

    private class CursorColumns(cursor: android.database.Cursor) {
        private val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
        private val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
        private val mimeCol = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
        private val takenCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
        private val addedCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
        private val sizeCol = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
        private val relCol = optionalCol(cursor, Build.VERSION_CODES.Q, MediaStore.Images.Media.RELATIVE_PATH)
        private val bucketCol = optionalCol(cursor, Build.VERSION_CODES.Q, MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
        private val pendingCol = optionalCol(cursor, Build.VERSION_CODES.Q, MediaStore.Images.Media.IS_PENDING)
        private val trashedCol = optionalCol(cursor, Build.VERSION_CODES.R, MediaStore.Images.Media.IS_TRASHED)

        fun readCandidate(cursor: android.database.Cursor): MediaStoreCandidate = MediaStoreCandidate(
            mediaId = cursor.getLong(idCol),
            displayName = stringOrNull(cursor, nameCol),
            relativePath = stringOrNull(cursor, relCol),
            bucketDisplayName = stringOrNull(cursor, bucketCol),
            mimeType = stringOrNull(cursor, mimeCol),
            dateTakenMs = longOrNull(cursor, takenCol),
            dateAddedSeconds = longOrNull(cursor, addedCol),
            sizeBytes = longOrNull(cursor, sizeCol) ?: 0L,
            isPending = pendingCol >= 0 && cursor.getInt(pendingCol) != 0,
            isTrashed = trashedCol >= 0 && cursor.getInt(trashedCol) != 0,
        )

        private fun optionalCol(cursor: android.database.Cursor, minSdk: Int, name: String): Int =
            if (Build.VERSION.SDK_INT >= minSdk) cursor.getColumnIndex(name) else -1

        private fun stringOrNull(cursor: android.database.Cursor, col: Int): String? =
            if (col >= 0) cursor.getString(col) else null

        private fun longOrNull(cursor: android.database.Cursor, col: Int): Long? =
            if (col >= 0 && !cursor.isNull(col)) cursor.getLong(col) else null
    }

    private data class MediaScanResult(
        val sourcesToImport: List<ImportedSource>,
        val liveUris: Set<String>,
        val scannedCount: Int,
        val alreadyKnownCount: Int,
        val hasMorePending: Boolean,
        val completedFullCursor: Boolean,
    )

    companion object {
        const val MAX_BATCH_PER_SYNC = 250
        private const val SQLITE_STATUS_BATCH = 400
        private const val OBSERVER_DEBOUNCE_MS = 1_500L
        private const val WORK_TAG_AUTOSYNC = "recall_auto_mediastore"
        private const val TAG = "MediaAutoSync"
    }
}
