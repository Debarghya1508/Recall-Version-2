package com.recall.app.core.security

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.TimeProvider
import org.junit.Test

class AppLockManagerTest {

    private class FakeClock(var nowMs: Long = 1_000_000L) : TimeProvider {
        override fun nowEpochMs(): Long = nowMs
    }

    @Test
    fun `cold start locks immediately when biometric lock is enabled and unlocks on auth`() {
        val manager = AppLockManager(FakeClock())
        manager.syncColdStartLock(biometricEnabled = true)
        assertThat(manager.isLocked.value).isTrue()

        manager.unlockSucceeded()
        assertThat(manager.isLocked.value).isFalse()
    }

    @Test
    fun `respects timeoutSeconds grace period across background and foreground transitions`() {
        val clock = FakeClock(nowMs = 10_000L)
        val manager = AppLockManager(clock)
        manager.syncColdStartLock(biometricEnabled = false)
        assertThat(manager.isLocked.value).isFalse()

        // 60-second grace period: returning after 30s remains unlocked
        manager.onAppBackgrounded(biometricEnabled = true, timeoutSeconds = 60)
        clock.nowMs += 30_000L
        manager.onAppForegrounded(biometricEnabled = true, timeoutSeconds = 60)
        assertThat(manager.isLocked.value).isFalse()

        // Returning after 65s engages lock
        manager.onAppBackgrounded(biometricEnabled = true, timeoutSeconds = 60)
        clock.nowMs += 65_000L
        manager.onAppForegrounded(biometricEnabled = true, timeoutSeconds = 60)
        assertThat(manager.isLocked.value).isTrue()
    }

    @Test
    fun `immediate timeout locks instantly on background and disabling unlocks`() {
        val manager = AppLockManager(FakeClock())
        manager.onAppBackgrounded(biometricEnabled = true, timeoutSeconds = 0)
        assertThat(manager.isLocked.value).isTrue()

        manager.onSettingChanged(enabled = false)
        assertThat(manager.isLocked.value).isFalse()
    }
}
