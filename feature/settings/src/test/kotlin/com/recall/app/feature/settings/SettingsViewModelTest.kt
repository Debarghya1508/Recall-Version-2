package com.recall.app.feature.settings

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.ScreenshotCategoryRefRow
import com.recall.app.core.database.dao.ScreenshotHashRow
import com.recall.app.core.database.dao.SearchBlockRow
import com.recall.app.core.database.dao.SearchCandidateRow
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.database.entity.SearchHistoryEntity
import com.recall.app.core.datastore.ThemeMode
import com.recall.app.core.datastore.UserPreferences
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.AutoSyncSummary
import com.recall.app.core.model.CleanupResult
import com.recall.app.core.model.IndexingJobStatus
import com.recall.app.core.model.MediaAccessLevel
import com.recall.app.core.model.MediaAutoSyncManager
import com.recall.app.core.model.ScreenshotDetail
import com.recall.app.core.model.ScreenshotRepository
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.model.SearchQuery
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.model.SearchResponse
import com.recall.app.core.security.AppLockManager
import com.recall.app.core.security.KeystoreManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

class SettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class NoOpSearchDao : SearchDao {
        var historyClearedCount = 0
        override suspend fun searchFtsIds(ftsQuery: String, includeSensitive: Boolean, limit: Int) = emptyList<String>()
        override suspend fun loadIndexedEmbeddingsPage(limit: Int, offset: Int) = emptyList<EmbeddingEntity>()
        override suspend fun loadAllIndexedEmbeddings() = emptyList<EmbeddingEntity>()
        override suspend fun findExactEntities(normalizedValue: String, includeSensitive: Boolean) =
            emptyList<ExtractedEntityRow>()
        override fun observeSearchHistory(): Flow<List<SearchHistoryEntity>> = flowOf(emptyList())
        override suspend fun upsertSearchHistory(entry: SearchHistoryEntity) = Unit
        override suspend fun clearSearchHistory() {
            historyClearedCount++
        }
        override suspend fun countTotalIndexed() = 0
        override suspend fun countIndexedEmbeddings() = 0
        override suspend fun countVisibleIndexed(includeSensitive: Boolean) = 0
        override suspend fun findIdsByDateWindow(startMs: Long, endMs: Long, includeSensitive: Boolean, limit: Int) =
            emptyList<String>()
        override suspend fun findIdsByCollectionIds(
            collectionIds: List<String>,
            includeSensitive: Boolean,
            limit: Int,
        ) = emptyList<String>()
        override suspend fun findRecentIndexedIds(includeSensitive: Boolean, limit: Int) = emptyList<String>()
        override suspend fun loadSearchCandidates(ids: List<String>, includeSensitive: Boolean) =
            emptyList<SearchCandidateRow>()
        override suspend fun loadTopBlocksForScreenshots(ids: List<String>) = emptyList<SearchBlockRow>()
        override suspend fun loadAllBlocksForScreenshots(ids: List<String>) = emptyList<SearchBlockRow>()
        override suspend fun findSha256ForScreenshots(ids: List<String>) = emptyList<ScreenshotHashRow>()
        override suspend fun loadEntitiesForScreenshots(ids: List<String>) = emptyList<ExtractedEntityRow>()
        override suspend fun loadCategoryRefsForScreenshots(ids: List<String>) = emptyList<ScreenshotCategoryRefRow>()
        override suspend fun findIndexedIdsWithoutEntities() = emptyList<String>()
        override suspend fun deleteEntitiesForScreenshot(screenshotId: String) = Unit
        override suspend fun insertEntities(entities: List<ExtractedEntityRow>) = Unit
        override suspend fun updateContentDate(screenshotId: String, contentDateMs: Long?) = Unit
        override suspend fun updateFtsEntityTokens(screenshotId: String, entityTokens: String) = Unit
        override suspend fun replaceEntitiesForScreenshot(
            screenshotId: String,
            entities: List<ExtractedEntityRow>,
            contentDateMs: Long?,
            entityTokens: String,
        ) = Unit
    }

    @Test
    fun `wipeAllIndexData clears screenshots, history, vector cache, preferences, and lock state`() = runTest {
        val prefsFlow = MutableStateFlow(UserPreferences(biometricLockEnabled = true, lockTimeoutSeconds = 60))
        var prefsCleared = false
        var wipedDb = false
        var vectorsRefreshed = false

        val fakePrefs = object : UserPreferencesRepository {
            override val preferences: Flow<UserPreferences> = prefsFlow
            override suspend fun setOnboardingCompleted(completed: Boolean) = Unit
            override suspend fun setThemeMode(mode: ThemeMode) = Unit
            override suspend fun setBiometricLockEnabled(enabled: Boolean) {
                prefsFlow.value = prefsFlow.value.copy(biometricLockEnabled = enabled)
            }
            override suspend fun setLockTimeoutSeconds(seconds: Int) {
                prefsFlow.value = prefsFlow.value.copy(lockTimeoutSeconds = seconds)
            }
            override suspend fun setIncludeSensitiveInSearch(include: Boolean) = Unit
            override suspend fun setAutoImportScreenshots(enabled: Boolean) = Unit
            override suspend fun setAutoImportScope(scope: com.recall.app.core.model.AutoImportScope) = Unit
            override suspend fun clearAll() {
                prefsCleared = true
                prefsFlow.value = UserPreferences()
            }
        }
        val fakeScreenshotRepo = object : ScreenshotRepository {
            override fun observeAll(includeSensitive: Boolean) = flowOf(emptyList<ScreenshotSummary>())
            override fun observeById(id: String) = flowOf<ScreenshotDetail?>(null)
            override fun observeIndexingJobs() = flowOf(emptyList<IndexingJobStatus>())
            override suspend fun retryFailedJobs() = AppResult.Success(0)
            override suspend fun cancelActiveJobs() = AppResult.Success(Unit)
            override suspend fun deleteScreenshots(ids: List<String>, deleteSystemMedia: Boolean) =
                AppResult.Success(CleanupResult(0, 0L))
            override suspend fun wipeAllIndexData(): AppResult<Unit> {
                wipedDb = true
                return AppResult.Success(Unit)
            }
        }
        val fakeSearchRepo = object : SearchRepository {
            override suspend fun search(query: SearchQuery) = AppResult.Success(SearchResponse(emptyList()))
            override suspend fun warmupVectorIndex(): AppResult<Unit> {
                vectorsRefreshed = true
                return AppResult.Success(Unit)
            }
        }
        val searchDao = NoOpSearchDao()
        val appLock = AppLockManager(object : TimeProvider {
            override fun nowEpochMs() = 1_000L
        }).apply { syncColdStartLock(true) }

        val fakeAutoSync = object : MediaAutoSyncManager {
            override fun currentAccessLevel() = MediaAccessLevel.NONE
            override suspend fun syncNow() = AppResult.Success(AutoSyncSummary(0, 0, 0))
            override fun ensureAutoSyncScheduled() = Unit
            override fun cancelAutoSync() = Unit
        }

        val viewModel = SettingsViewModel(
            preferencesRepository = fakePrefs,
            screenshotRepository = fakeScreenshotRepo,
            searchRepository = fakeSearchRepo,
            searchDao = searchDao,
            keystoreManager = KeystoreManager(),
            appLockManager = appLock,
            mediaAutoSyncManager = fakeAutoSync,
        )

        viewModel.setLockTimeoutSeconds(300)
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(prefsFlow.value.lockTimeoutSeconds).isEqualTo(300)

        viewModel.trimThumbnailCache()
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(viewModel.statusMessage.value).isNotNull()

        viewModel.wipeAllIndexData()
        testDispatcher.scheduler.advanceUntilIdle()

        assertThat(wipedDb).isTrue()
        assertThat(searchDao.historyClearedCount).isEqualTo(1)
        assertThat(vectorsRefreshed).isTrue()
        assertThat(prefsCleared).isTrue()
        assertThat(appLock.isLocked.value).isFalse()
    }
}
