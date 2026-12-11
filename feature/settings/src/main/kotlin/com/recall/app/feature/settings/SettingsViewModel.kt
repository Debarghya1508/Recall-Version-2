package com.recall.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.datastore.ThemeMode
import com.recall.app.core.datastore.UserPreferences
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.AutoImportScope
import com.recall.app.core.model.IndexDiagnostics
import com.recall.app.core.model.MediaAccessLevel
import com.recall.app.core.model.MediaAutoSyncManager
import com.recall.app.core.model.ScreenshotRepository
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.security.AppLockManager
import com.recall.app.core.security.KeystoreManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository,
    private val screenshotRepository: ScreenshotRepository,
    private val searchRepository: SearchRepository,
    private val searchDao: SearchDao,
    private val keystoreManager: KeystoreManager,
    private val appLockManager: AppLockManager,
    private val mediaAutoSyncManager: MediaAutoSyncManager,
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = preferencesRepository.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UserPreferences(),
    )

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _diagnostics = MutableStateFlow(IndexDiagnostics())
    val diagnostics: StateFlow<IndexDiagnostics> = _diagnostics.asStateFlow()

    init {
        refreshDiagnostics()
    }

    fun refreshDiagnostics() {
        viewModelScope.launch {
            val res = screenshotRepository.getIndexDiagnostics()
            if (res is AppResult.Success) {
                _diagnostics.value = res.value
            }
        }
    }

    fun syncMediaNow() {
        viewModelScope.launch {
            if (mediaAutoSyncManager.currentAccessLevel() == MediaAccessLevel.NONE) {
                _statusMessage.value = "Grant media access first to sync automatically."
                return@launch
            }
            when (val res = mediaAutoSyncManager.syncNow()) {
                is AppResult.Success -> {
                    _statusMessage.value =
                        "Scanned ${res.value.scannedCount} • Queued ${res.value.newlyQueuedCount} new"
                    refreshDiagnostics()
                }
                is AppResult.Failure -> _statusMessage.value = res.error.message
            }
        }
    }

    fun trimThumbnailCache() {
        viewModelScope.launch {
            when (val res = screenshotRepository.trimThumbnailCache()) {
                is AppResult.Success -> {
                    val kb = res.value / 1024L
                    _statusMessage.value = if (kb > 0L) "Cleared $kb KB of thumbnail cache." else "Cache already clean."
                    refreshDiagnostics()
                }
                is AppResult.Failure -> _statusMessage.value = res.error.message
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setBiometricLockEnabled(enabled)
            appLockManager.onSettingChanged(enabled)
        }
    }

    fun setLockTimeoutSeconds(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.setLockTimeoutSeconds(seconds)
        }
    }

    fun setIncludeSensitiveInSearch(include: Boolean) {
        viewModelScope.launch { preferencesRepository.setIncludeSensitiveInSearch(include) }
    }

    fun setAutoImportEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAutoImportScreenshots(enabled)
            if (enabled) {
                if (mediaAutoSyncManager.currentAccessLevel() != MediaAccessLevel.NONE) {
                    mediaAutoSyncManager.ensureAutoSyncScheduled()
                    mediaAutoSyncManager.syncNow()
                }
            } else {
                mediaAutoSyncManager.cancelAutoSync()
            }
        }
    }

    fun setAutoImportScope(scope: AutoImportScope) {
        viewModelScope.launch {
            preferencesRepository.setAutoImportScope(scope)
            if (mediaAutoSyncManager.currentAccessLevel() != MediaAccessLevel.NONE) {
                mediaAutoSyncManager.syncNow()
            }
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            searchDao.clearSearchHistory()
            _statusMessage.value = "Local search history cleared."
        }
    }

    fun wipeAllIndexData() {
        viewModelScope.launch {
            screenshotRepository.wipeAllIndexData()
            searchDao.clearSearchHistory()
            searchRepository.warmupVectorIndex()
            keystoreManager.deleteKey(KeystoreManager.VAULT_KEY_ALIAS)
            preferencesRepository.clearAll()
            appLockManager.onSettingChanged(false)
            _statusMessage.value = "All Recall index data, vectors, keys, and history erased."
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }
}
