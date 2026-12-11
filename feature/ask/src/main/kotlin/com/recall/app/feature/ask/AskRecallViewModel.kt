package com.recall.app.feature.ask

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.AskRecallEngine
import com.recall.app.core.model.QaResponse
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.model.SpendAnalyticsSummary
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
data class QaTurnUi(val id: Long, val question: String, val response: QaResponse)

@Immutable
data class AskRecallUiState(
    val questionInput: String = "",
    val submittedQuestion: String? = null,
    val isSearching: Boolean = false,
    val response: QaResponse? = null,
    val conversationHistory: List<QaTurnUi> = emptyList(),
    val errorMessage: String? = null,
    val spendWindowDays: Int = 90,
    val spendAnalytics: SpendAnalyticsSummary? = null,
)

@HiltViewModel
class AskRecallViewModel @Inject constructor(
    private val askRecallEngine: AskRecallEngine,
    private val preferencesRepository: UserPreferencesRepository,
    private val searchRepository: SearchRepository?,
) : ViewModel() {

    constructor(
        askRecallEngine: AskRecallEngine,
        preferencesRepository: UserPreferencesRepository,
    ) : this(askRecallEngine, preferencesRepository, null)

    private val _uiState = MutableStateFlow(AskRecallUiState())
    val uiState: StateFlow<AskRecallUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var nextTurnId: Long = 1L

    init {
        if (searchRepository != null) {
            loadSpendAnalytics(90)
        }
    }

    fun loadSpendAnalytics(windowDays: Int = _uiState.value.spendWindowDays) {
        val repo = searchRepository ?: return
        _uiState.update { it.copy(spendWindowDays = windowDays) }
        viewModelScope.launch {
            val prefs = runCatching { preferencesRepository.preferences.first() }.getOrNull()
            val includeSensitive = prefs?.includeSensitiveInSearch ?: false
            when (val res = repo.computeSpendAnalytics(includeSensitive = includeSensitive, daysBack = windowDays)) {
                is AppResult.Success -> _uiState.update { it.copy(spendAnalytics = res.value) }
                is AppResult.Failure -> Unit
            }
        }
    }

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
                    val turn = QaTurnUi(
                        id = nextTurnId++,
                        question = raw,
                        response = result.value,
                    )
                    _uiState.update { state ->
                        state.copy(
                            isSearching = false,
                            questionInput = "",
                            response = result.value,
                            conversationHistory = (state.conversationHistory + turn).takeLast(12),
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
        _uiState.update {
            it.copy(
                questionInput = "",
                submittedQuestion = null,
                isSearching = false,
                response = null,
                errorMessage = null,
            )
        }
    }

    fun clearThread() {
        activeJob?.cancel()
        _uiState.update {
            it.copy(
                questionInput = "",
                submittedQuestion = null,
                isSearching = false,
                response = null,
                conversationHistory = emptyList(),
                errorMessage = null,
            )
        }
    }
}
