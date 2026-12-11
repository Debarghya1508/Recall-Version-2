package com.recall.app.core.security

import com.recall.app.core.common.TimeProvider
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Controls Biometric App Lock state and configurable grace-period timeout across process transitions.
 */
@Singleton
class AppLockManager @Inject constructor(private val timeProvider: TimeProvider) {

    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private var lastBackgroundedAtMs: Long? = null
    private var coldStartHandled = false

    fun syncColdStartLock(biometricEnabled: Boolean) {
        if (!coldStartHandled) {
            coldStartHandled = true
            if (biometricEnabled) {
                _isLocked.value = true
            }
        } else if (!biometricEnabled) {
            _isLocked.value = false
            lastBackgroundedAtMs = null
        }
    }

    fun onAppBackgrounded(biometricEnabled: Boolean, timeoutSeconds: Int) {
        if (!biometricEnabled) {
            lastBackgroundedAtMs = null
            _isLocked.value = false
            return
        }
        lastBackgroundedAtMs = timeProvider.nowEpochMs()
        if (timeoutSeconds <= 0) {
            _isLocked.value = true
        }
    }

    fun onAppForegrounded(biometricEnabled: Boolean, timeoutSeconds: Int) {
        if (!biometricEnabled) {
            lastBackgroundedAtMs = null
            _isLocked.value = false
            return
        }
        val bgAt = lastBackgroundedAtMs ?: return
        val elapsedMs = (timeProvider.nowEpochMs() - bgAt).coerceAtLeast(0L)
        if (elapsedMs >= timeoutSeconds.coerceAtLeast(0) * 1_000L) {
            _isLocked.value = true
        }
        lastBackgroundedAtMs = null
    }

    fun unlockSucceeded() {
        _isLocked.value = false
        lastBackgroundedAtMs = null
    }

    fun lockNow() {
        _isLocked.value = true
    }

    fun onSettingChanged(enabled: Boolean) {
        coldStartHandled = true
        if (!enabled) {
            _isLocked.value = false
            lastBackgroundedAtMs = null
        }
    }
}
