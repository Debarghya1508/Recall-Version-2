package com.recall.app.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.recall.app.core.model.AutoImportScope
import com.recall.app.core.model.DuplicateSensitivity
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
    val autoImportScreenshots: Boolean = true,
    val autoImportScope: AutoImportScope = AutoImportScope.ALL_PHOTOS,
    val duplicateSensitivity: DuplicateSensitivity = DuplicateSensitivity.BALANCED,
    val indexingPaused: Boolean = false,
)

interface UserPreferencesRepository {
    val preferences: Flow<UserPreferences>

    suspend fun setOnboardingCompleted(completed: Boolean)

    suspend fun setThemeMode(mode: ThemeMode)

    suspend fun setBiometricLockEnabled(enabled: Boolean)

    suspend fun setLockTimeoutSeconds(seconds: Int)

    suspend fun setIncludeSensitiveInSearch(include: Boolean)

    suspend fun setAutoImportScreenshots(enabled: Boolean)

    suspend fun setAutoImportScope(scope: AutoImportScope)

    suspend fun setDuplicateSensitivity(sensitivity: DuplicateSensitivity) = Unit

    suspend fun setIndexingPaused(paused: Boolean) = Unit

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
        val autoImportScreenshots = booleanPreferencesKey("auto_import_screenshots")
        val autoImportScope = stringPreferencesKey("auto_import_scope")
        val duplicateSensitivity = stringPreferencesKey("duplicate_sensitivity")
        val indexingPaused = booleanPreferencesKey("indexing_paused")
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
            autoImportScreenshots = prefs[Keys.autoImportScreenshots] ?: true,
            autoImportScope = prefs[Keys.autoImportScope]
                ?.let { runCatching { AutoImportScope.valueOf(it) }.getOrNull() }
                ?: AutoImportScope.ALL_PHOTOS,
            duplicateSensitivity = prefs[Keys.duplicateSensitivity]
                ?.let { runCatching { DuplicateSensitivity.valueOf(it) }.getOrNull() }
                ?: DuplicateSensitivity.BALANCED,
            indexingPaused = prefs[Keys.indexingPaused] ?: false,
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

    override suspend fun setAutoImportScreenshots(enabled: Boolean) {
        context.recallDataStore.edit { it[Keys.autoImportScreenshots] = enabled }
    }

    override suspend fun setAutoImportScope(scope: AutoImportScope) {
        context.recallDataStore.edit { it[Keys.autoImportScope] = scope.name }
    }

    override suspend fun setDuplicateSensitivity(sensitivity: DuplicateSensitivity) {
        context.recallDataStore.edit { it[Keys.duplicateSensitivity] = sensitivity.name }
    }

    override suspend fun setIndexingPaused(paused: Boolean) {
        context.recallDataStore.edit { it[Keys.indexingPaused] = paused }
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
