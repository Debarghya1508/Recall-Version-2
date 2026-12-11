package com.recall.app.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AutoImportScope
import com.recall.app.core.model.MediaAutoSyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository,
    private val mediaAutoSyncManager: MediaAutoSyncManager,
) : ViewModel() {

    fun enableAutoImportAndComplete(onDone: () -> Unit) {
        viewModelScope.launch {
            preferencesRepository.setAutoImportScreenshots(true)
            preferencesRepository.setAutoImportScope(AutoImportScope.ALL_PHOTOS)
            mediaAutoSyncManager.ensureAutoSyncScheduled()
            mediaAutoSyncManager.syncNow()
            preferencesRepository.setOnboardingCompleted(true)
            onDone()
        }
    }

    fun completeManualOnlyOnboarding(onDone: () -> Unit) {
        viewModelScope.launch {
            preferencesRepository.setAutoImportScreenshots(false)
            preferencesRepository.setOnboardingCompleted(true)
            mediaAutoSyncManager.cancelAutoSync()
            onDone()
        }
    }
}
