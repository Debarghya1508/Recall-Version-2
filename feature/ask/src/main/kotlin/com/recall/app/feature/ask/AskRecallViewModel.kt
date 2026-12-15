package com.recall.app.feature.ask

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.AskRecallEngine
import com.recall.app.core.model.ConversationTurnContext
import com.recall.app.core.model.QaResponse
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.model.SpendAnalyticsSummary
import com.recall.app.core.security.AppLockManager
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
    val spendAnalytics: SpendAnalyticsSummary? = null,
    val spendWindowDays: Int = 90,
)

@HiltViewModel
class AskRecallViewModel private constructor(
    private val askRecallEngine: AskRecallEngine,
    private val preferencesRepository: UserPreferencesRepository,
    private val searchRepository: SearchRepository?,
    private val appLockManager: AppLockManager?,
    @Suppress("UNUSED_PARAMETER") testMarker: Boolean,
) : ViewModel() {

    @Inject
    constructor(
        askRecallEngine: AskRecallEngine,
        preferencesRepository: UserPreferencesRepository,
        searchRepository: SearchRepository,
        appLockManager: AppLockManager,
    ) : this(askRecallEngine, preferencesRepository, searchRepository, appLockManager, false)

    constructor(
        askRecallEngine: AskRecallEngine,
        preferencesRepository: UserPreferencesRepository,
        appLockManager: AppLockManager? = null,
    ) : this(askRecallEngine, preferencesRepository, null, appLockManager, true)

    private val _uiState = MutableStateFlow(AskRecallUiState())
    val uiState: StateFlow<AskRecallUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var nextTurnId = 1L

    init {
        loadSpendAnalytics(90)
        observeLockState()
    }

    private fun observeLockState() {
        val lock = appLockManager ?: return
        viewModelScope.launch {
            lock.isLocked.collect { locked ->
                if (locked) {
                    clearThread()
                }
            }
        }
    }

    fun loadSpendAnalytics(windowDays: Int = _uiState.value.spendWindowDays) {
        val repo = searchRepository ?: return
        if (appLockManager?.isLocked?.value == true) return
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
        if (appLockManager?.isLocked?.value == true) {
            clearThread()
            return
        }
        val raw = (overrideQuestion ?: _uiState.value.questionInput).trim()
        if (raw.isEmpty()) return

        activeJob?.cancel()
        val historyContext = buildTurnContext(_uiState.value.conversationHistory)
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
            val result = askRecallEngine.answerConversational(
                question = raw,
                history = historyContext,
                includeSensitive = prefs.includeSensitiveInSearch,
            )
            if (appLockManager?.isLocked?.value == true) {
                clearThread()
                return@launch
            }
            when (result) {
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
                            conversationHistory = (state.conversationHistory + turn).takeLast(MAX_HISTORY_TURNS),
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

    fun cancelGeneration() {
        activeJob?.cancel()
        _uiState.update { it.copy(isSearching = false) }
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

    private fun buildTurnContext(history: List<QaTurnUi>): List<ConversationTurnContext> =
        history.takeLast(CONTEXT_LOOKBACK_TURNS).map { turn ->
            ConversationTurnContext(
                question = turn.question,
                resolvedQuery = turn.response.resolvedQuestion ?: turn.question,
                answerSummary = turn.response.answerText,
                citedMemoryIds = turn.response.citations.map { it.screenshot.id },
                topicEntities = extractTopicKeywords(turn.question),
            )
        }

    private fun extractTopicKeywords(question: String): List<String> = question
        .split(Regex("""[^\p{L}\p{M}\p{N}]+"""))
        .filter { it.length >= 3 && it.lowercase() !in CONTEXT_STOPWORDS }
        .take(4)

    companion object {
        private const val MAX_HISTORY_TURNS = 12
        private const val CONTEXT_LOOKBACK_TURNS = 4
        private val CONTEXT_STOPWORDS = setOf(
            "what", "when", "where", "which", "who", "how", "much", "many", "did", "was",
            "is", "are", "the", "my", "for", "with", "from", "pay", "spend", "spent", "tell",
        )
    }
}
