package com.recall.app.feature.lens

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.CollectionRepository
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.ReminderRepository
import com.recall.app.core.model.ReminderSchedule
import com.recall.app.core.model.ScreenshotDetail
import com.recall.app.core.model.ScreenshotRepository
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.model.SearchResultItem
import com.recall.app.core.model.VaultRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
    val vaultedImageBytes: ByteArray? = null,
    val pendingGalleryDeleteUri: String? = null,
    val vaultBusy: Boolean = false,
    val similarSheetVisible: Boolean = false,
    val similarLoading: Boolean = false,
    val similarItems: List<SearchResultItem> = emptyList(),
    val statusMessage: String? = null,
) {
    val selectedBlockText: String?
        get() = detail?.ocrDocument?.blocks?.firstOrNull { it.id == selectedBlockId }?.text

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        val o = other as? LensUiState ?: return false
        val fieldsMatch = listOf(
            screenshotId,
            detail,
            lensOverlayEnabled,
            selectedBlockId,
            pendingActionEntity,
            pendingExternalAction,
            pendingGalleryDeleteUri,
            vaultBusy,
            similarSheetVisible,
            similarLoading,
            similarItems,
            statusMessage,
        ) == listOf(
            o.screenshotId,
            o.detail,
            o.lensOverlayEnabled,
            o.selectedBlockId,
            o.pendingActionEntity,
            o.pendingExternalAction,
            o.pendingGalleryDeleteUri,
            o.vaultBusy,
            o.similarSheetVisible,
            o.similarLoading,
            o.similarItems,
            o.statusMessage,
        )
        val bytesMatch = vaultedImageBytes?.let { cur -> o.vaultedImageBytes?.contentEquals(cur) ?: false }
            ?: (o.vaultedImageBytes == null)
        return fieldsMatch && bytesMatch
    }

    override fun hashCode(): Int {
        var result = screenshotId.hashCode()
        result = 31 * result + (detail?.hashCode() ?: 0)
        result = 31 * result + lensOverlayEnabled.hashCode()
        result = 31 * result + similarItems.hashCode()
        result = 31 * result + (vaultedImageBytes?.contentHashCode() ?: 0)
        return result
    }
}

@HiltViewModel
class LensViewModel @Inject constructor(
    private val screenshotRepository: ScreenshotRepository,
    private val collectionRepository: CollectionRepository,
    private val reminderRepository: ReminderRepository,
    private val timeProvider: TimeProvider,
    private val searchRepository: SearchRepository?,
    private val vaultRepository: VaultRepository?,
    private val preferencesRepository: UserPreferencesRepository?,
) : ViewModel() {

    constructor(
        screenshotRepository: ScreenshotRepository,
        collectionRepository: CollectionRepository,
        reminderRepository: ReminderRepository,
        timeProvider: TimeProvider,
    ) : this(
        screenshotRepository = screenshotRepository,
        collectionRepository = collectionRepository,
        reminderRepository = reminderRepository,
        timeProvider = timeProvider,
        searchRepository = null,
        vaultRepository = null,
        preferencesRepository = null,
    )

    private val _uiState = MutableStateFlow(LensUiState())
    val uiState: StateFlow<LensUiState> = _uiState.asStateFlow()

    private var observedId: String? = null
    private var observerJob: Job? = null
    private var lastDecryptedPath: String? = null

    fun initialize(screenshotId: String, focusBlockId: String? = null) {
        if (observedId == screenshotId) {
            if (focusBlockId != null) {
                _uiState.update { it.copy(selectedBlockId = focusBlockId, lensOverlayEnabled = true) }
            }
            return
        }
        observedId = screenshotId
        lastDecryptedPath = null
        _uiState.update {
            it.copy(
                screenshotId = screenshotId,
                selectedBlockId = focusBlockId,
                lensOverlayEnabled = true,
                vaultedImageBytes = null,
                similarItems = emptyList(),
                similarSheetVisible = false,
            )
        }

        observerJob?.cancel()
        observerJob = viewModelScope.launch {
            screenshotRepository.observeById(screenshotId).collect { detail ->
                _uiState.update { it.copy(detail = detail) }
                val vaultPath = detail?.vaultEncryptedPath
                if (detail?.summary?.isVaulted == true &&
                    !vaultPath.isNullOrBlank() &&
                    vaultPath != lastDecryptedPath
                ) {
                    decryptVaultImage(vaultPath)
                }
            }
        }
    }

    private suspend fun decryptVaultImage(vaultPath: String) {
        val repo = vaultRepository ?: return
        when (val res = repo.decryptVaultedBytes(vaultPath)) {
            is AppResult.Success -> {
                lastDecryptedPath = vaultPath
                _uiState.update { it.copy(vaultedImageBytes = res.value) }
            }
            is AppResult.Failure -> {
                _uiState.update { it.copy(statusMessage = res.error.message) }
            }
        }
    }

    fun moveToPrivateVault() {
        val repo = vaultRepository ?: return
        val id = _uiState.value.screenshotId
        if (id.isBlank() || _uiState.value.vaultBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(vaultBusy = true) }
            when (val res = repo.moveToPrivateVault(id)) {
                is AppResult.Success -> {
                    val transfer = res.value
                    _uiState.update {
                        it.copy(
                            vaultBusy = false,
                            pendingGalleryDeleteUri = transfer.pendingGalleryUriToDelete,
                            statusMessage = if (transfer.pendingGalleryUriToDelete == null) {
                                "Encrypted into Private Vault (AES-256-GCM)"
                            } else {
                                "Encrypted in Private Vault. Optionally remove public gallery copy."
                            },
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update { it.copy(vaultBusy = false, statusMessage = res.error.message) }
                }
            }
        }
    }

    fun onGalleryCopyDeleted() {
        val id = _uiState.value.screenshotId
        _uiState.update { it.copy(pendingGalleryDeleteUri = null) }
        val repo = vaultRepository ?: return
        if (id.isBlank()) return
        viewModelScope.launch {
            repo.clearGalleryLinkAfterDelete(id)
            _uiState.update {
                it.copy(statusMessage = "Gallery original removed; photo stored only in AES-GCM Vault")
            }
        }
    }

    fun dismissGalleryDeletePrompt() {
        _uiState.update { it.copy(pendingGalleryDeleteUri = null) }
    }

    fun findVisuallySimilar() {
        val repo = searchRepository ?: return
        val id = _uiState.value.screenshotId
        if (id.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(similarSheetVisible = true, similarLoading = true) }
            val includeSensitive = preferencesRepository?.preferences?.first()?.includeSensitiveInSearch ?: false
            when (val res = repo.findVisuallySimilar(id, includeSensitive = includeSensitive, limit = 12)) {
                is AppResult.Success -> {
                    _uiState.update { it.copy(similarLoading = false, similarItems = res.value) }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(similarLoading = false, statusMessage = res.error.message)
                    }
                }
            }
        }
    }

    fun dismissSimilarSheet() {
        _uiState.update { it.copy(similarSheetVisible = false) }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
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
        specializedActionFor(entity)?.let { actions.add(it) }
        return actions
    }

    private fun specializedActionFor(entity: ExtractedEntity): SmartActionItem? = when (entity.type) {
        EntityType.PHONE -> SmartActionItem(
            kind = SmartActionKind.DIAL_PHONE,
            label = "Open Dialer",
            payload = "tel:${entity.normalizedValue}",
            requiresConfirmation = true,
        )
        EntityType.EMAIL -> SmartActionItem(
            kind = SmartActionKind.SEND_EMAIL,
            label = "Compose Email",
            payload = "mailto:${entity.normalizedValue}",
            requiresConfirmation = true,
        )
        EntityType.URL -> SmartActionItem(
            kind = SmartActionKind.OPEN_URL,
            label = "Open in Browser",
            payload = entity.normalizedValue,
            requiresConfirmation = true,
        )
        EntityType.UPI_ID -> SmartActionItem(
            kind = SmartActionKind.OPEN_UPI,
            label = "Open UPI App",
            payload = "upi://pay?pa=${entity.normalizedValue}",
            requiresConfirmation = true,
        )
        EntityType.QR_CODE -> qrActionFor(entity.normalizedValue)
        EntityType.DEADLINE,
        EntityType.DATE_TIME,
        -> SmartActionItem(
            kind = SmartActionKind.CREATE_REMINDER,
            label = "Schedule Reminder",
            payload = entity.rawValue,
            requiresConfirmation = true,
        )
        else -> null
    }

    private fun qrActionFor(normalized: String): SmartActionItem? {
        val lower = normalized.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("http://") || lower.startsWith("https://") -> SmartActionItem(
                kind = SmartActionKind.OPEN_URL,
                label = "Open QR Link",
                payload = normalized,
                requiresConfirmation = true,
            )
            lower.startsWith("upi://") -> SmartActionItem(
                kind = SmartActionKind.OPEN_UPI,
                label = "Pay via UPI QR",
                payload = normalized,
                requiresConfirmation = true,
            )
            else -> null
        }
    }

    override fun onCleared() {
        _uiState.value.vaultedImageBytes?.fill(0)
        super.onCleared()
    }
}

private val entityDisplayLabels = mapOf(
    EntityType.PHONE to "Phone",
    EntityType.EMAIL to "Email",
    EntityType.URL to "URL",
    EntityType.DATE_TIME to "Date / Time",
    EntityType.AMOUNT to "Amount",
    EntityType.UPI_ID to "UPI ID",
    EntityType.TXN_ID to "Transaction ID",
    EntityType.PNR to "PNR",
    EntityType.TRACKING_ID to "Tracking ID",
    EntityType.ORG to "Organization",
    EntityType.DEADLINE to "Deadline",
    EntityType.QR_CODE to "QR Code",
    EntityType.BARCODE to "Barcode",
    EntityType.WIFI_CONFIG to "Wi-Fi QR",
)

internal fun EntityType.displayLabel(): String = entityDisplayLabels[this] ?: name
