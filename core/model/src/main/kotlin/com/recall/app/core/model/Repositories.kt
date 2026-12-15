package com.recall.app.core.model

import kotlinx.coroutines.flow.Flow

interface ScreenshotRepository {
    fun observeAll(includeSensitive: Boolean): Flow<List<ScreenshotSummary>>

    fun observeById(id: String): Flow<ScreenshotDetail?>

    fun observeIndexingJobs(): Flow<List<IndexingJobStatus>>

    suspend fun retryFailedJobs(): AppResult<Int>

    suspend fun cancelActiveJobs(): AppResult<Unit>

    suspend fun deleteScreenshots(ids: List<String>, deleteSystemMedia: Boolean): AppResult<CleanupResult>

    suspend fun wipeAllIndexData(): AppResult<Unit>

    suspend fun getIndexDiagnostics(): AppResult<IndexDiagnostics> = AppResult.Success(IndexDiagnostics())

    suspend fun trimThumbnailCache(): AppResult<Long> = AppResult.Success(0L)
}

interface SearchRepository {
    suspend fun search(query: SearchQuery): AppResult<SearchResponse>

    suspend fun warmupVectorIndex(): AppResult<Unit>

    suspend fun findVisuallySimilar(
        screenshotId: String,
        includeSensitive: Boolean,
        limit: Int = 12,
    ): AppResult<List<SearchResultItem>> = AppResult.Success(emptyList())

    suspend fun computeSpendAnalytics(
        includeSensitive: Boolean,
        daysBack: Int = 90,
    ): AppResult<SpendAnalyticsSummary> = AppResult.Success(
        SpendAnalyticsSummary(
            windowDays = daysBack,
            receiptCount = 0,
            totalsByCurrency = emptyList(),
            categoryBreakdown = emptyList(),
            monthlyTrend = emptyList(),
            topReceiptIds = emptyList(),
        ),
    )
}

interface AskRecallEngine {
    suspend fun answer(question: String, includeSensitive: Boolean): AppResult<QaResponse>

    suspend fun answerConversational(
        question: String,
        history: List<ConversationTurnContext>,
        includeSensitive: Boolean,
    ): AppResult<QaResponse> = answer(question, includeSensitive)
}

interface CollectionRepository {
    fun observeCollections(): Flow<List<CollectionWithCount>>

    fun observeFavoritesCount(): Flow<Int>

    fun observeCollectionName(collectionId: String): Flow<String>

    fun observeScreenshotsInCollection(collectionId: String): Flow<List<ScreenshotSummary>>

    fun observeFavoriteScreenshots(): Flow<List<ScreenshotSummary>>

    suspend fun getCategoryIdsForScreenshot(screenshotId: String): AppResult<List<String>>

    suspend fun updateScreenshotCategories(screenshotId: String, categoryIds: List<String>): AppResult<Unit>

    suspend fun createCustomCollection(name: String): AppResult<String>

    suspend fun deleteCustomCollection(collectionId: String): AppResult<Unit>

    suspend fun toggleFavorite(screenshotId: String): AppResult<Unit>

    companion object {
        const val FAVORITES_COLLECTION_ID = "sys_virtual_favorites"
    }
}

interface ReminderRepository {
    fun observeReminders(): Flow<List<ReminderItem>>

    suspend fun confirmReminder(suggestionId: String, schedule: ReminderSchedule): AppResult<Unit>

    suspend fun createReminder(screenshotId: String?, schedule: ReminderSchedule): AppResult<String>

    suspend fun rescheduleReminder(reminderId: String, schedule: ReminderSchedule): AppResult<Unit>

    suspend fun dismissSuggestion(suggestionId: String): AppResult<Unit>

    suspend fun deleteReminder(reminderId: String): AppResult<Unit>
}

interface MemoryGraphRepository {
    fun observeClusters(): Flow<List<MemoryCluster>>

    suspend fun recomputeClusters(): AppResult<Int>

    suspend fun acceptCluster(clusterId: String, title: String?): AppResult<Unit>

    suspend fun rejectCluster(clusterId: String): AppResult<Unit>

    suspend fun renameCluster(clusterId: String, title: String): AppResult<Unit>

    suspend fun addScreenshotToCluster(clusterId: String, screenshotId: String): AppResult<Unit>

    suspend fun removeScreenshotFromCluster(clusterId: String, screenshotId: String): AppResult<Unit>
}

interface DuplicateRepository {
    fun observeCleanupOverview(includeSensitive: Boolean): Flow<CleanupOverview>

    suspend fun scanDuplicatesAndClutter(includeSensitive: Boolean): AppResult<Int>

    suspend fun scanDuplicatesAndClutter(
        includeSensitive: Boolean,
        sensitivity: DuplicateSensitivity,
    ): AppResult<Int> = scanDuplicatesAndClutter(includeSensitive)

    suspend fun dismissGroup(groupId: String): AppResult<Unit>

    suspend fun restoreDismissedGroups(): AppResult<Int> = AppResult.Success(0)

    suspend fun markDeleteCandidates(ids: List<String>, deleteSystemMedia: Boolean): AppResult<CleanupResult>
}
