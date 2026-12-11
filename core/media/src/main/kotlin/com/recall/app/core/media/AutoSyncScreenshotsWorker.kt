package com.recall.app.core.media

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.MediaAccessLevel
import com.recall.app.core.model.MediaAutoSyncManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first

/**
 * WorkManager background worker triggered by MediaStore content changes (or incremental backfill)
 * to automatically index newly captured photos and screenshots offline.
 */
@HiltWorker
class AutoSyncScreenshotsWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val autoSyncManager: MediaAutoSyncManager,
    private val preferencesRepository: UserPreferencesRepository,
    private val logger: RecallLogger,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = preferencesRepository.preferences.first()
        if (!prefs.autoImportScreenshots || autoSyncManager.currentAccessLevel() == MediaAccessLevel.NONE) {
            return Result.success()
        }

        when (val syncResult = autoSyncManager.syncNow()) {
            is AppResult.Success -> {
                logger.d(
                    TAG,
                    "AutoSync worker finished scanned=${syncResult.value.scannedCount} " +
                        "queued=${syncResult.value.newlyQueuedCount}",
                )
            }
            is AppResult.Failure -> {
                logger.w(TAG, "AutoSync worker encountered transient error: ${syncResult.error.message}")
            }
        }

        // Re-arm the next trigger after this worker returns without interrupting the active run.
        autoSyncManager.rearmAfterBackgroundSync()
        return Result.success()
    }

    companion object {
        const val UNIQUE_TRIGGER_WORK = "recall_auto_mediastore_trigger"
        const val UNIQUE_BACKFILL_WORK = "recall_auto_mediastore_backfill"
        private const val TAG = "AutoSyncWorker"
    }
}
