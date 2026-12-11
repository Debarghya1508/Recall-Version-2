package com.recall.app.feature.lens

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.model.CollectionRepository
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.ReminderRepository
import com.recall.app.core.model.ReminderSchedule
import com.recall.app.core.model.ScreenshotDetail
import com.recall.app.core.model.ScreenshotRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.TimeZone
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SmartActionKind {
    COPY,
    SHARE,
    DIAL_PHONE,
    SEND_EMAIL,
    OPEN_URL,
    OPEN_UPI,
    CREATE_REMINDER,
}

@Immutable
data class SmartActionItem(
    val kind: SmartActionKind,
    val label: String,
    val payload: String,
    val requiresConfirmation: Boolean,
)

@Immutable
data class LensUiState(
    val screenshotId: String = "",
    val detail: ScreenshotDetail? = null,
    val lensOverlayEnabled: Boolean = true,
    val selectedBlockId: String? = null,
    val pendingActionEntity: ExtractedEntity? = null,
    val pendingExternalAction: SmartActionItem? = null,
) {
    val selectedBlockText: String?
        get() = detail?.ocrDocument?.blocks?.firstOrNull { it.id == selectedBlockId }?.text
}

@HiltViewModel
class LensViewModel @Inject constructor(
    private val screenshotRepository: ScreenshotRepository,
    private val collectionRepository: CollectionRepository,
    private val reminderRepository: ReminderRepository,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LensUiState())
    val uiState: StateFlow<LensUiState> = _uiState.asStateFlow()

    private var observedId: String? = null
    private var observerJob: Job? = null

    fun initialize(screenshotId: String, focusBlockId: String? = null) {
        if (observedId == screenshotId) {
            if (focusBlockId != null) {
                _uiState.update { it.copy(selectedBlockId = focusBlockId, lensOverlayEnabled = true) }
            }
            return
        }
        observedId = screenshotId
        _uiState.update {
            it.copy(
                screenshotId = screenshotId,
                selectedBlockId = focusBlockId,
                lensOverlayEnabled = true,
            )
        }

        observerJob?.cancel()
        observerJob = viewModelScope.launch {
            screenshotRepository.observeById(screenshotId).collect { detail ->
                _uiState.update { it.copy(detail = detail) }
            }
        }
    }

    fun toggleLensOverlay() {
        _uiState.update { it.copy(lensOverlayEnabled = !it.lensOverlayEnabled) }
    }

    fun selectBlock(blockId: String?) {
        _uiState.update { state ->
            val next = if (state.selectedBlockId == blockId) null else blockId
            state.copy(selectedBlockId = next)
        }
    }

    fun openEntityActions(entity: ExtractedEntity) {
        _uiState.update {
            it.copy(
                pendingActionEntity = entity,
                selectedBlockId = entity.blockId ?: it.selectedBlockId,
            )
        }
    }

    fun dismissEntityActions() {
        _uiState.update { it.copy(pendingActionEntity = null, pendingExternalAction = null) }
    }

    fun requestExternalActionConfirmation(action: SmartActionItem) {
        _uiState.update { it.copy(pendingExternalAction = action) }
    }

    fun clearPendingExternalAction() {
        _uiState.update { it.copy(pendingExternalAction = null) }
    }

    fun toggleFavorite() {
        val id = _uiState.value.screenshotId
        if (id.isBlank()) return
        viewModelScope.launch {
            collectionRepository.toggleFavorite(id)
        }
    }

    fun confirmEntityReminder(entity: ExtractedEntity) {
        val screenshotId = _uiState.value.screenshotId.ifBlank { null }
        val nowMs = timeProvider.nowEpochMs()
        val triggerMs = (entity.epochMs ?: (nowMs + 86_400_000L)).coerceAtLeast(nowMs + 300_000L)
        viewModelScope.launch {
            reminderRepository.createReminder(
                screenshotId = screenshotId,
                schedule = ReminderSchedule(
                    title = "${entity.type.displayLabel()}: ${entity.rawValue}",
                    notes = "Scheduled from Recall Lens",
                    triggerAtMs = triggerMs,
                    timezoneId = TimeZone.getDefault().id,
                    exactRequested = false,
                ),
            )
        }
    }

    fun actionsFor(entity: ExtractedEntity): List<SmartActionItem> {
        val actions = mutableListOf(
            SmartActionItem(
                kind = SmartActionKind.COPY,
                label = "Copy ${entity.type.displayLabel()}",
                payload = entity.rawValue,
                requiresConfirmation = false,
            ),
            SmartActionItem(
                kind = SmartActionKind.SHARE,
                label = "Share text",
                payload = entity.rawValue,
                requiresConfirmation = true,
            ),
        )
        when (entity.type) {
            EntityType.PHONE -> actions.add(
                SmartActionItem(
                    kind = SmartActionKind.DIAL_PHONE,
                    label = "Open Dialer",
                    payload = "tel:${entity.normalizedValue}",
                    requiresConfirmation = true,
                ),
            )
            EntityType.EMAIL -> actions.add(
                SmartActionItem(
                    kind = SmartActionKind.SEND_EMAIL,
                    label = "Compose Email",
                    payload = "mailto:${entity.normalizedValue}",
                    requiresConfirmation = true,
                ),
            )
            EntityType.URL -> actions.add(
                SmartActionItem(
                    kind = SmartActionKind.OPEN_URL,
                    label = "Open in Browser",
                    payload = entity.normalizedValue,
                    requiresConfirmation = true,
                ),
            )
            EntityType.UPI_ID -> actions.add(
                SmartActionItem(
                    kind = SmartActionKind.OPEN_UPI,
                    label = "Open UPI App",
                    payload = "upi://pay?pa=${entity.normalizedValue}",
                    requiresConfirmation = true,
                ),
            )
            EntityType.DEADLINE,
            EntityType.DATE_TIME,
            -> actions.add(
                SmartActionItem(
                    kind = SmartActionKind.CREATE_REMINDER,
                    label = "Schedule Reminder",
                    payload = entity.rawValue,
                    requiresConfirmation = true,
                ),
            )
            else -> Unit
        }
        return actions
    }
}

internal fun EntityType.displayLabel(): String = when (this) {
    EntityType.PHONE -> "Phone"
    EntityType.EMAIL -> "Email"
    EntityType.URL -> "URL"
    EntityType.DATE_TIME -> "Date / Time"
    EntityType.AMOUNT -> "Amount"
    EntityType.UPI_ID -> "UPI ID"
    EntityType.TXN_ID -> "Transaction ID"
    EntityType.PNR -> "PNR"
    EntityType.TRACKING_ID -> "Tracking ID"
    EntityType.ORG -> "Organization"
    EntityType.DEADLINE -> "Deadline"
}
