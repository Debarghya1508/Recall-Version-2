package com.recall.app.feature.ask

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.datastore.ThemeMode
import com.recall.app.core.datastore.UserPreferences
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.AskRecallEngine
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.ConversationTurnContext
import com.recall.app.core.model.QaEvidence
import com.recall.app.core.model.QaIntent
import com.recall.app.core.model.QaResponse
import com.recall.app.core.security.AppLockManager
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

class AskRecallViewModelTest {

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
    fun `submitting question delegates includeSensitive preference and exposes grounded answer`() = runTest {
        var capturedSensitive: Boolean? = null
        val fakeEngine = object : AskRecallEngine {
            override suspend fun answer(question: String, includeSensitive: Boolean): AppResult<QaResponse> {
                capturedSensitive = includeSensitive
                return AppResult.Success(
                    QaResponse(
                        answerText = "₹1,485",
                        confidence = ConfidenceLevel.HIGH,
                        citations = emptyList(),
                        fallbackOnly = false,
                        intent = QaIntent.AMOUNT_SINGLE,
                        explanation = "Matched train ticket",
                        evidenceList = listOf(QaEvidence("shot_1", "blk_2", "Total ₹1,485", "₹1,485")),
                    ),
                )
            }
        }
        val fakePrefs = object : UserPreferencesRepository {
            override val preferences: Flow<UserPreferences> =
                MutableStateFlow(UserPreferences(includeSensitiveInSearch = false))
            override suspend fun setOnboardingCompleted(completed: Boolean) = Unit
            override suspend fun setThemeMode(mode: ThemeMode) = Unit
            override suspend fun setBiometricLockEnabled(enabled: Boolean) = Unit
            override suspend fun setLockTimeoutSeconds(seconds: Int) = Unit
            override suspend fun setIncludeSensitiveInSearch(include: Boolean) = Unit
            override suspend fun setAutoImportScreenshots(enabled: Boolean) = Unit
            override suspend fun setAutoImportScope(scope: com.recall.app.core.model.AutoImportScope) = Unit
            override suspend fun clearAll() = Unit
        }

        val viewModel = AskRecallViewModel(fakeEngine, fakePrefs)
        viewModel.uiState.test {
            assertThat(awaitItem().response).isNull()

            viewModel.submitQuestion("How much did I pay for my train ticket?")
            testDispatcher.scheduler.advanceUntilIdle()

            val updated = awaitItem().let { if (it.isSearching) awaitItem() else it }
            assertThat(capturedSensitive).isFalse()
            assertThat(updated.response?.answerText).isEqualTo("₹1,485")
            assertThat(updated.response?.evidenceList?.firstOrNull()?.blockId).isEqualTo("blk_2")
            assertThat(updated.conversationHistory).hasSize(1)
            assertThat(updated.conversationHistory.first().question)
                .isEqualTo("How much did I pay for my train ticket?")
        }
    }

    @Test
    fun `locking app immediately clears Ask Recall conversation history and passes turn context`() = runTest {
        var capturedHistorySize = -1
        val fakeEngine = object : AskRecallEngine {
            override suspend fun answer(question: String, includeSensitive: Boolean): AppResult<QaResponse> =
                error("Use answerConversational")

            override suspend fun answerConversational(
                question: String,
                history: List<ConversationTurnContext>,
                includeSensitive: Boolean,
            ): AppResult<QaResponse> {
                capturedHistorySize = history.size
                return AppResult.Success(
                    QaResponse(
                        answerText = "₹1,485",
                        confidence = ConfidenceLevel.HIGH,
                        citations = emptyList(),
                        fallbackOnly = false,
                        intent = QaIntent.AMOUNT_SINGLE,
                        evidenceList = listOf(QaEvidence("shot_1", "blk_1", "Total ₹1,485", "₹1,485")),
                    ),
                )
            }
        }
        val fakePrefs = object : UserPreferencesRepository {
            override val preferences: Flow<UserPreferences> =
                MutableStateFlow(UserPreferences(includeSensitiveInSearch = false))
            override suspend fun setOnboardingCompleted(completed: Boolean) = Unit
            override suspend fun setThemeMode(mode: ThemeMode) = Unit
            override suspend fun setBiometricLockEnabled(enabled: Boolean) = Unit
            override suspend fun setLockTimeoutSeconds(seconds: Int) = Unit
            override suspend fun setIncludeSensitiveInSearch(include: Boolean) = Unit
            override suspend fun setAutoImportScreenshots(enabled: Boolean) = Unit
            override suspend fun setAutoImportScope(scope: com.recall.app.core.model.AutoImportScope) = Unit
            override suspend fun clearAll() = Unit
        }
        val lockManager = AppLockManager(
            timeProvider = object : TimeProvider {
                override fun nowEpochMs(): Long = 10_000L
            },
        )
        val viewModel = AskRecallViewModel(fakeEngine, fakePrefs, lockManager)

        viewModel.submitQuestion("How much was my train ticket?")
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(capturedHistorySize).isEqualTo(0)

        viewModel.submitQuestion("What about tax on it?")
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(capturedHistorySize).isEqualTo(1)
        assertThat(viewModel.uiState.value.conversationHistory).hasSize(2)

        lockManager.lockNow()
        testDispatcher.scheduler.advanceUntilIdle()

        assertThat(viewModel.uiState.value.conversationHistory).isEmpty()
        assertThat(viewModel.uiState.value.response).isNull()
        assertThat(viewModel.uiState.value.submittedQuestion).isNull()
    }
}
