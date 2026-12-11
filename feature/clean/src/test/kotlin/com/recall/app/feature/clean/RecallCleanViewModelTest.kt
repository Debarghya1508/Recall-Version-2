package com.recall.app.feature.clean

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.datastore.ThemeMode
import com.recall.app.core.datastore.UserPreferences
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.CleanupCandidateItem
import com.recall.app.core.model.CleanupGroupType
import com.recall.app.core.model.CleanupOverview
import com.recall.app.core.model.CleanupResult
import com.recall.app.core.model.DuplicateCluster
import com.recall.app.core.model.DuplicateRepository
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.ScreenshotSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

class RecallCleanViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun summary(id: String) = ScreenshotSummary(
        id = id,
        thumbnailPath = null,
        sourceUri = "content://media/external/images/media/$id",
        mediaStatus = MediaStatus.AVAILABLE,
        indexingStatus = IndexingStatus.INDEXED,
        capturedAtMs = 1_000L,
        contentDateMs = null,
        isFavorite = false,
        isSensitive = false,
        isDemo = false,
        categories = emptyList(),
    )

    @Test
    fun `selectNonBest picks non-keep candidates and requires explicit confirm before delete`() = runTest {
        val cluster = DuplicateCluster(
            id = "dup_1",
            groupType = CleanupGroupType.NEAR_DUPLICATE,
            reasonSummary = "Visual match",
            items = listOf(
                CleanupCandidateItem(summary("keep_1"), 200_000L, 1080, 2400, "1080×2400", true, 0.98f),
                CleanupCandidateItem(summary("extra_1"), 90_000L, 720, 1600, "720×1600", false, 0.98f),
            ),
            potentialSavingsBytes = 90_000L,
        )
        val flow = MutableStateFlow(CleanupOverview(emptyList(), listOf(cluster), emptyList(), 90_000L))
        val deletedIds = mutableListOf<String>()

        val repo = object : DuplicateRepository {
            override fun observeCleanupOverview(includeSensitive: Boolean) = flow
            override suspend fun scanDuplicatesAndClutter(includeSensitive: Boolean) = AppResult.Success(1)
            override suspend fun dismissGroup(groupId: String) = AppResult.Success(Unit)
            override suspend fun markDeleteCandidates(
                ids: List<String>,
                deleteSystemMedia: Boolean,
            ): AppResult<CleanupResult> {
                deletedIds.addAll(ids)
                return AppResult.Success(CleanupResult(ids.size, 90_000L))
            }
        }
        val prefs = object : UserPreferencesRepository {
            override val preferences: Flow<UserPreferences> = MutableStateFlow(UserPreferences())
            override suspend fun setOnboardingCompleted(completed: Boolean) = Unit
            override suspend fun setThemeMode(mode: ThemeMode) = Unit
            override suspend fun setBiometricLockEnabled(enabled: Boolean) = Unit
            override suspend fun setLockTimeoutSeconds(seconds: Int) = Unit
            override suspend fun setIncludeSensitiveInSearch(include: Boolean) = Unit
            override suspend fun setAutoImportScreenshots(enabled: Boolean) = Unit
            override suspend fun setAutoImportScope(scope: com.recall.app.core.model.AutoImportScope) = Unit
            override suspend fun clearAll() = Unit
        }

        val viewModel = RecallCleanViewModel(repo, prefs)
        viewModel.uiState.test {
            awaitItem()
            testDispatcher.scheduler.advanceUntilIdle()
            val loaded = awaitItem()
            assertThat(loaded.overview.nearDuplicateGroups).hasSize(1)

            viewModel.selectNonBestInGroup(cluster)
            testDispatcher.scheduler.advanceUntilIdle()
            val selectedState = awaitItem()
            assertThat(selectedState.selectedIds).containsExactly("extra_1")
            assertThat(selectedState.selectedSavingsBytes).isEqualTo(90_000L)
            assertThat(deletedIds).isEmpty()

            viewModel.openDeleteConfirmation()
            viewModel.confirmDeleteSelected(deleteSystemMedia = false)
            testDispatcher.scheduler.advanceUntilIdle()
            expectMostRecentItem()
            assertThat(deletedIds).containsExactly("extra_1")
        }
    }

    @Test
    fun `selectAllExtrasInTab selects all non-best duplicates across exact groups`() = runTest {
        val exactA = DuplicateCluster(
            id = "ex_1",
            groupType = CleanupGroupType.EXACT_DUPLICATE,
            reasonSummary = "Identical SHA-256",
            items = listOf(
                CleanupCandidateItem(summary("keep_a"), 150_000L, 1080, 2400, "1080×2400", true, 1.0f),
                CleanupCandidateItem(summary("dup_a1"), 150_000L, 1080, 2400, "1080×2400", false, 1.0f),
                CleanupCandidateItem(summary("dup_a2"), 150_000L, 1080, 2400, "1080×2400", false, 1.0f),
            ),
            potentialSavingsBytes = 300_000L,
        )
        val flow = MutableStateFlow(CleanupOverview(listOf(exactA), emptyList(), emptyList(), 300_000L))
        val repo = object : DuplicateRepository {
            override fun observeCleanupOverview(includeSensitive: Boolean) = flow
            override suspend fun scanDuplicatesAndClutter(includeSensitive: Boolean) = AppResult.Success(1)
            override suspend fun dismissGroup(groupId: String) = AppResult.Success(Unit)
            override suspend fun markDeleteCandidates(ids: List<String>, deleteSystemMedia: Boolean) =
                AppResult.Success(CleanupResult(0, 0L))
        }
        val prefs = object : UserPreferencesRepository {
            override val preferences: Flow<UserPreferences> = MutableStateFlow(UserPreferences())
            override suspend fun setOnboardingCompleted(completed: Boolean) = Unit
            override suspend fun setThemeMode(mode: ThemeMode) = Unit
            override suspend fun setBiometricLockEnabled(enabled: Boolean) = Unit
            override suspend fun setLockTimeoutSeconds(seconds: Int) = Unit
            override suspend fun setIncludeSensitiveInSearch(include: Boolean) = Unit
            override suspend fun setAutoImportScreenshots(enabled: Boolean) = Unit
            override suspend fun setAutoImportScope(scope: com.recall.app.core.model.AutoImportScope) = Unit
            override suspend fun clearAll() = Unit
        }
        val viewModel = RecallCleanViewModel(repo, prefs)
        viewModel.uiState.test {
            awaitItem()
            testDispatcher.scheduler.advanceUntilIdle()
            awaitItem()
            viewModel.selectAllExtrasInTab(0)
            testDispatcher.scheduler.advanceUntilIdle()
            val updated = awaitItem()
            assertThat(updated.selectedIds).containsExactly("dup_a1", "dup_a2")
            assertThat(updated.selectedSavingsBytes).isEqualTo(300_000L)
        }
    }
}
