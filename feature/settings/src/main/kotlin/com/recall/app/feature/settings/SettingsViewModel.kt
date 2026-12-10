package com.recall.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.datastore.ThemeMode
import com.recall.app.core.datastore.UserPreferences
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.ScreenshotRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository,
    private val screenshotRepository: ScreenshotRepository,
    private val searchDao: SearchDao,
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = preferencesRepository.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UserPreferences(),
    )

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setBiometricLockEnabled(enabled) }
    }

    fun setIncludeSensitiveInSearch(include: Boolean) {
        viewModelScope.launch { preferencesRepository.setIncludeSensitiveInSearch(include) }
    }

    fun clearSearchHistory() {
        viewModelScope.launch { searchDao.clearSearchHistory() }
    }

    fun wipeAllIndexData() {
        viewModelScope.launch {
            screenshotRepository.wipeAllIndexData()
            searchDao.clearSearchHistory()
        }
    }
}
