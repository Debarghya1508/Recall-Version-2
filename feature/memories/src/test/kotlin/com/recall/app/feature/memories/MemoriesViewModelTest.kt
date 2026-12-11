package com.recall.app.feature.memories

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.CleanupResult
import com.recall.app.core.model.IndexingJobStatus
import com.recall.app.core.model.MemoryCluster
import com.recall.app.core.model.MemoryGraphRepository
import com.recall.app.core.model.ScreenshotDetail
import com.recall.app.core.model.ScreenshotRepository
import com.recall.app.core.model.ScreenshotSummary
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

class MemoriesViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `accepting and rejecting clusters delegates to repository and updates sections`() = runTest {
        val suggested = MemoryCluster("m1", "Shimla Trip", "SUGGESTED", 100L, 200L, listOf("s1", "s2"))
        val flow = MutableStateFlow(listOf(suggested))
        val rejectedIds = mutableListOf<String>()

        val graphRepo = object : MemoryGraphRepository {
            override fun observeClusters(): Flow<List<MemoryCluster>> = flow
            override suspend fun recomputeClusters() = AppResult.Success(1)
            override suspend fun acceptCluster(clusterId: String, title: String?): AppResult<Unit> {
                flow.value = flow.value.map {
                    if (it.id == clusterId) it.copy(status = "ACCEPTED", title = title ?: it.title) else it
                }
                return AppResult.Success(Unit)
            }
            override suspend fun rejectCluster(clusterId: String): AppResult<Unit> {
                rejectedIds.add(clusterId)
                flow.value = flow.value.filterNot { it.id == clusterId }
                return AppResult.Success(Unit)
            }
            override suspend fun renameCluster(clusterId: String, title: String) = AppResult.Success(Unit)
            override suspend fun addScreenshotToCluster(clusterId: String, screenshotId: String) =
                AppResult.Success(Unit)
            override suspend fun removeScreenshotFromCluster(clusterId: String, screenshotId: String) =
                AppResult.Success(Unit)
        }

        val screenshotRepo = object : ScreenshotRepository {
            override fun observeAll(includeSensitive: Boolean) = flowOf(emptyList<ScreenshotSummary>())
            override fun observeById(id: String) = flowOf<ScreenshotDetail?>(null)
            override fun observeIndexingJobs() = flowOf(emptyList<IndexingJobStatus>())
            override suspend fun retryFailedJobs() = AppResult.Success(0)
            override suspend fun cancelActiveJobs() = AppResult.Success(Unit)
            override suspend fun deleteScreenshots(ids: List<String>, deleteSystemMedia: Boolean) =
                AppResult.Success(CleanupResult(0, 0L))
            override suspend fun wipeAllIndexData() = AppResult.Success(Unit)
        }

        val viewModel = MemoriesViewModel(graphRepo, screenshotRepo)
        viewModel.uiState.test {
            assertThat(awaitItem().suggested).isEmpty()
            testDispatcher.scheduler.advanceUntilIdle()

            val initial = awaitItem()
            assertThat(initial.suggested).hasSize(1)
            assertThat(initial.accepted).isEmpty()

            viewModel.acceptCluster("m1")
            testDispatcher.scheduler.advanceUntilIdle()
            val afterAccept = awaitItem()
            assertThat(afterAccept.suggested).isEmpty()
            assertThat(afterAccept.accepted).hasSize(1)

            viewModel.rejectCluster("m1")
            testDispatcher.scheduler.advanceUntilIdle()
            val afterReject = awaitItem()
            assertThat(rejectedIds).containsExactly("m1")
            assertThat(afterReject.accepted).isEmpty()
        }
    }
}
