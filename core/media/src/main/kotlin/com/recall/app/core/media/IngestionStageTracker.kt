package com.recall.app.core.media

import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.VaultAndBatchDao
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.IngestionStage
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/**
 * Coordinates durable 9-stage pipeline transitions, pause/resume gates, thermal throttling checks,
 * and stale `PROCESSING` claim recovery across ingestion workers.
 */
@Singleton
class IngestionStageTracker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vaultAndBatchDao: VaultAndBatchDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val timeProvider: TimeProvider,
) {
    suspend fun isIndexingPaused(): Boolean = preferencesRepository.preferences.first().indexingPaused

    suspend fun setIndexingPaused(paused: Boolean) {
        preferencesRepository.setIndexingPaused(paused)
    }

    fun shouldThrottleForThermal(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val powerManager = context.getSystemService(PowerManager::class.java) ?: return false
        return powerManager.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
    }

    suspend fun recordStage(screenshotId: String, stage: IngestionStage, operationId: String? = null) {
        vaultAndBatchDao.updatePipelineStage(
            id = screenshotId,
            stage = stage.name,
            operationId = operationId,
            stageUpdatedAtMs = timeProvider.nowEpochMs(),
        )
    }

    suspend fun recordRetry(screenshotId: String) {
        vaultAndBatchDao.incrementRetryCount(
            id = screenshotId,
            stageUpdatedAtMs = timeProvider.nowEpochMs(),
        )
    }

    suspend fun recoverStaleClaims(staleThresholdMs: Long = DEFAULT_STALE_CLAIM_MS): Int {
        val nowMs = timeProvider.nowEpochMs()
        return vaultAndBatchDao.recoverStalePipelineClaims(
            staleBeforeMs = nowMs - staleThresholdMs,
            nowMs = nowMs,
        )
    }

    fun currentEpochMs(): Long = timeProvider.nowEpochMs()

    companion object {
        const val DEFAULT_STALE_CLAIM_MS = 10L * 60L * 1000L
    }
}
