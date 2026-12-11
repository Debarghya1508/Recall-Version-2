package com.recall.app.feature.ask

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.AskRecallEngine
import com.recall.app.core.model.QaResponse
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class AskRecallUiState(
    val questionInput: String = "",
    val submittedQuestion: String? = null,
    val isSearching: Boolean = false,
    val response: QaResponse? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class AskRecallViewModel @Inject constructor(
    private val askRecallEngine: AskRecallEngine,
    private val preferencesRepository: UserPreferencesRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AskRecallUiState())
    val uiState: StateFlow<AskRecallUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    fun onQuestionChange(value: String) {
        _uiState.update { it.copy(questionInput = value, errorMessage = null) }
    }

    fun submitQuestion(overrideQuestion: String? = null) {
        val raw = (overrideQuestion ?: _uiState.value.questionInput).trim()
        if (raw.isEmpty()) return

        activeJob?.cancel()
        _uiState.update {
            it.copy(
                questionInput = raw,
                submittedQuestion = raw,
                isSearching = true,
                errorMessage = null,
            )
        }

        activeJob = viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            when (val result = askRecallEngine.answer(raw, includeSensitive = prefs.includeSensitiveInSearch)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            response = result.value,
                            errorMessage = null,
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            response = null,
                            errorMessage = result.error.message,
                        )
                    }
                }
            }
        }
    }

    fun clearAnswer() {
        activeJob?.cancel()
        _uiState.update { AskRecallUiState() }
    }
}
