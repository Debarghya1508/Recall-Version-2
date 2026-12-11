package com.recall.app.feature.reminders

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ReminderItem
import com.recall.app.core.model.ReminderRepository
import com.recall.app.core.model.ReminderSchedule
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

class RemindersViewModelTest {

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
    fun `separates suggestions from scheduled reminders and confirms only on user save`() = runTest {
        val suggestion = ReminderItem(
            id = "sug_1",
            screenshotId = "shot_1",
            schedule = ReminderSchedule("Deadline: Submit", null, 2000L, "UTC", false),
            isSuggestion = true,
        )
        val flow = MutableStateFlow(listOf(suggestion))
        val confirmedIds = mutableListOf<String>()
        val repo = object : ReminderRepository {
            override fun observeReminders(): Flow<List<ReminderItem>> = flow
            override suspend fun confirmReminder(suggestionId: String, schedule: ReminderSchedule): AppResult<Unit> {
                confirmedIds.add(suggestionId)
                flow.value = listOf(ReminderItem("rem_1", "shot_1", schedule, isSuggestion = false))
                return AppResult.Success(Unit)
            }
            override suspend fun createReminder(screenshotId: String?, schedule: ReminderSchedule) =
                AppResult.Success("rem_2")
            override suspend fun rescheduleReminder(reminderId: String, schedule: ReminderSchedule) =
                AppResult.Success(Unit)
            override suspend fun dismissSuggestion(suggestionId: String) = AppResult.Success(Unit)
            override suspend fun deleteReminder(reminderId: String) = AppResult.Success(Unit)
        }

        val viewModel = RemindersViewModel(
            reminderRepository = repo,
            timeProvider = object : TimeProvider {
                override fun nowEpochMs(): Long = 1000L
            },
        )

        viewModel.uiState.test {
            assertThat(awaitItem().suggestions).isEmpty()
            testDispatcher.scheduler.advanceUntilIdle()

            val initial = awaitItem()
            assertThat(initial.suggestions).hasSize(1)
            assertThat(initial.scheduled).isEmpty()

            viewModel.openConfirmSuggestionDialog(suggestion)
            testDispatcher.scheduler.advanceUntilIdle()
            val editing = awaitItem()
            assertThat(editing.editorDraft?.isSuggestionConfirmation).isTrue()

            viewModel.saveReminder("Deadline: Submit", "PDF ready", 500_000L)
            testDispatcher.scheduler.advanceUntilIdle()

            val afterConfirm = expectMostRecentItem()
            assertThat(confirmedIds).containsExactly("sug_1")
            assertThat(afterConfirm.suggestions).isEmpty()
            assertThat(afterConfirm.scheduled).hasSize(1)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
