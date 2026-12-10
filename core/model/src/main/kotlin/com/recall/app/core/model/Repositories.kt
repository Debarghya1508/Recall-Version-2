package com.recall.app.core.model

import kotlinx.coroutines.flow.Flow

interface ScreenshotRepository {
    fun observeAll(includeSensitive: Boolean): Flow<List<ScreenshotSummary>>

    fun observeById(id: String): Flow<ScreenshotDetail?>

    fun observeIndexingJobs(): Flow<List<IndexingJobStatus>>

    suspend fun retryFailedJobs(): AppResult<Int>

    suspend fun cancelActiveJobs(): AppResult<Unit>

    suspend fun deleteScreenshots(
        ids: List<String>,
        deleteSystemMedia: Boolean,
    ): AppResult<CleanupResult>

    suspend fun wipeAllIndexData(): AppResult<Unit>
}

interface SearchRepository {
    suspend fun search(query: SearchQuery): AppResult<SearchResponse>

    suspend fun warmupVectorIndex(): AppResult<Unit>
}

interface AskRecallEngine {
    suspend fun answer(question: String, includeSensitive: Boolean): AppResult<QaResponse>
}

interface CollectionRepository {
    fun observeCollections(): Flow<List<CollectionWithCount>>

    suspend fun updateScreenshotCategories(
        screenshotId: String,
        categoryIds: List<String>,
    ): AppResult<Unit>

    suspend fun createCustomCollection(name: String): AppResult<String>

    suspend fun toggleFavorite(screenshotId: String): AppResult<Unit>
}

interface ReminderRepository {
    fun observeReminders(): Flow<List<ReminderItem>>

    suspend fun confirmReminder(suggestionId: String, schedule: ReminderSchedule): AppResult<Unit>

    suspend fun dismissSuggestion(suggestionId: String): AppResult<Unit>

    suspend fun deleteReminder(reminderId: String): AppResult<Unit>
}

interface MemoryGraphRepository {
    fun observeClusters(): Flow<List<MemoryCluster>>

    suspend fun recomputeClusters(): AppResult<Int>

    suspend fun acceptCluster(clusterId: String, title: String?): AppResult<Unit>

    suspend fun rejectCluster(clusterId: String): AppResult<Unit>
}
