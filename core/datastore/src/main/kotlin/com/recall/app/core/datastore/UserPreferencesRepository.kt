package com.recall.app.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.recallDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "recall_prefs",
)

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT,
}

data class UserPreferences(
    val onboardingCompleted: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val biometricLockEnabled: Boolean = false,
    val lockTimeoutSeconds: Int = 0,
    val includeSensitiveInSearch: Boolean = false,
)

interface UserPreferencesRepository {
    val preferences: Flow<UserPreferences>

    suspend fun setOnboardingCompleted(completed: Boolean)

    suspend fun setThemeMode(mode: ThemeMode)

    suspend fun setBiometricLockEnabled(enabled: Boolean)

    suspend fun setLockTimeoutSeconds(seconds: Int)

    suspend fun setIncludeSensitiveInSearch(include: Boolean)

    suspend fun clearAll()
}

@Singleton
class DataStoreUserPreferencesRepository @Inject constructor(@param:ApplicationContext private val context: Context) :
    UserPreferencesRepository {
    private object Keys {
        val onboardingCompleted = booleanPreferencesKey("onboarding_completed")
        val themeMode = stringPreferencesKey("theme_mode")
        val biometricLockEnabled = booleanPreferencesKey("biometric_lock_enabled")
        val lockTimeoutSeconds = intPreferencesKey("lock_timeout_seconds")
        val includeSensitiveInSearch = booleanPreferencesKey("include_sensitive_in_search")
    }

    override val preferences: Flow<UserPreferences> = context.recallDataStore.data.map { prefs ->
        UserPreferences(
            onboardingCompleted = prefs[Keys.onboardingCompleted] ?: false,
            themeMode =
            prefs[Keys.themeMode]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.DARK,
            biometricLockEnabled = prefs[Keys.biometricLockEnabled] ?: false,
            lockTimeoutSeconds = prefs[Keys.lockTimeoutSeconds] ?: 0,
            includeSensitiveInSearch = prefs[Keys.includeSensitiveInSearch] ?: false,
        )
    }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        context.recallDataStore.edit { it[Keys.onboardingCompleted] = completed }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        context.recallDataStore.edit { it[Keys.themeMode] = mode.name }
    }

    override suspend fun setBiometricLockEnabled(enabled: Boolean) {
        context.recallDataStore.edit { it[Keys.biometricLockEnabled] = enabled }
    }

    override suspend fun setLockTimeoutSeconds(seconds: Int) {
        context.recallDataStore.edit { it[Keys.lockTimeoutSeconds] = seconds }
    }

    override suspend fun setIncludeSensitiveInSearch(include: Boolean) {
        context.recallDataStore.edit { it[Keys.includeSensitiveInSearch] = include }
    }

    override suspend fun clearAll() {
        context.recallDataStore.edit { it.clear() }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DatastoreModule {
    @Binds
    @Singleton
    abstract fun bindUserPreferencesRepository(impl: DataStoreUserPreferencesRepository): UserPreferencesRepository
}
