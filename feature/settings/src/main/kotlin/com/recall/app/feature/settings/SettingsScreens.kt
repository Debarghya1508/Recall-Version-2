package com.recall.app.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recall.app.core.datastore.ThemeMode
import com.recall.app.core.model.AutoImportScope
import com.recall.app.core.model.IndexDiagnostics
import com.recall.app.core.model.MediaAccessLevel
import com.recall.app.core.security.BiometricAuthHelper
import com.recall.app.core.security.BiometricCapability
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.permissions.MediaPermissionHelper
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenPrivacySecurity: () -> Unit,
    onOpenHelpAbout: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val statusMsg by viewModel.statusMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val granted = MediaPermissionHelper.resolveAccessLevel(context) != MediaAccessLevel.NONE
        viewModel.setAutoImportEnabled(granted)
    }

    LaunchedEffect(Unit) {
        viewModel.refreshDiagnostics()
    }

    LaunchedEffect(statusMsg) {
        val msg = statusMsg ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = { RecallTopBar(title = "Settings", onNavigateBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
        ) {
            item {
                Text(text = "Appearance", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.padding(top = RecallSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = prefs.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                        )
                    }
                }
            }

            item {
                AutoImportSettingsCard(
                    enabled = prefs.autoImportScreenshots,
                    scope = prefs.autoImportScope,
                    onToggle = { nextEnabled ->
                        if (nextEnabled && MediaPermissionHelper.resolveAccessLevel(context) == MediaAccessLevel.NONE) {
                            mediaPermissionLauncher.launch(MediaPermissionHelper.requiredMediaPermissions())
                        } else {
                            viewModel.setAutoImportEnabled(nextEnabled)
                        }
                    },
                    onSelectScope = viewModel::setAutoImportScope,
                )
            }

            item {
                SettingsRowCard(
                    icon = Icons.Default.Security,
                    title = "Privacy & Security",
                    subtitle = "Biometric lock, sensitive search exclusion, and index wipe",
                    onClick = onOpenPrivacySecurity,
                )
            }

            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(RecallSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(text = "Offline AI & OCR Support", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Supported offline: Latin & Devanagari OCR, ML Kit Image Labeling, " +
                                "QR/Barcode/Wi-Fi decoding, and MiniLM semantic search.\n" +
                                "Not supported yet: Bengali and non-Latin/Devanagari script OCR.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                LibraryDiagnosticsCard(
                    diagnostics = diagnostics,
                    onSyncNow = viewModel::syncMediaNow,
                    onTrimCache = viewModel::trimThumbnailCache,
                )
            }

            item {
                SettingsRowCard(
                    icon = Icons.AutoMirrored.Filled.HelpOutline,
                    title = "Help, About & Open-Source Licenses",
                    subtitle = "Offline capability guide, ChiSquareX attribution, and licenses",
                    onClick = onOpenHelpAbout,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrivacySecurityScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val statusMsg by viewModel.statusMessage.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var confirmWipeStep by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(statusMsg) {
        val msg = statusMsg ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    if (confirmWipeStep == 1) {
        AlertDialog(
            onDismissRequest = { confirmWipeStep = 0 },
            title = { Text("Delete all Recall index data?") },
            text = {
                Text(
                    "This clears all OCR text, embeddings, extracted entities, reminders, " +
                        "clusters, Keystore keys, and search history from Recall. Original screenshots in " +
                        "your system Gallery are not touched.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmWipeStep = 2 }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipeStep = 0 }) { Text("Cancel") }
            },
        )
    } else if (confirmWipeStep == 2) {
        AlertDialog(
            onDismissRequest = { confirmWipeStep = 0 },
            title = { Text("Confirm Permanent Erasure") },
            text = { Text("This action cannot be undone. Erase all Recall local index data now?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.wipeAllIndexData()
                        confirmWipeStep = 0
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("Erase Everything")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipeStep = 0 }) { Text("Cancel") }
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = { RecallTopBar(title = "Privacy & Security", onNavigateBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
        ) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(RecallSpacing.lg),
                        horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Vault Scope Disclosure: Recall's app lock and sensitive exclusions " +
                                "protect Recall's local index and app-private copies. Original screenshots in " +
                                "your system Gallery remain managed by your device Gallery.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            item {
                ToggleSettingRow(
                    icon = Icons.Default.Lock,
                    title = "Biometric App Lock",
                    subtitle = "Require fingerprint, face, or device PIN to open Recall",
                    checked = prefs.biometricLockEnabled,
                    onCheckedChange = { enable ->
                        if (!enable) {
                            viewModel.setBiometricLockEnabled(false)
                        } else if (BiometricAuthHelper.checkCapability(context) == BiometricCapability.AVAILABLE) {
                            viewModel.setBiometricLockEnabled(true)
                        } else {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    "Set up a device screen lock or biometric in Android Settings first.",
                                )
                            }
                        }
                    },
                )
            }

            if (prefs.biometricLockEnabled) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(RecallSpacing.lg),
                            verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                        ) {
                            Text(text = "Auto-Lock Timeout", style = MaterialTheme.typography.titleMedium)
                            val timeoutOptions = listOf(0 to "Immediate", 60 to "1 min", 300 to "5 min")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                                timeoutOptions.forEach { (seconds, label) ->
                                    FilterChip(
                                        selected = prefs.lockTimeoutSeconds == seconds,
                                        onClick = { viewModel.setLockTimeoutSeconds(seconds) },
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                ToggleSettingRow(
                    icon = Icons.Default.Security,
                    title = "Include Sensitive Items in Search",
                    subtitle = "Off by default to protect OTPs, IDs, and credentials",
                    checked = prefs.includeSensitiveInSearch,
                    onCheckedChange = viewModel::setIncludeSensitiveInSearch,
                )
            }

            item {
                OutlinedButton(
                    onClick = viewModel::clearSearchHistory,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Clear Local Search History")
                }
            }

            item {
                OutlinedButton(
                    onClick = { confirmWipeStep = 1 },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null)
                    Text("Delete All Recall Index Data", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
fun HelpAboutLicensesScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var showFullNotices by rememberSaveable { mutableStateOf(false) }
    val licenseLines by produceState(initialValue = emptyList<String>(), context) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("open_source_licenses.txt")
                    .bufferedReader()
                    .use { it.readLines() }
            }.getOrDefault(emptyList())
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = { RecallTopBar(title = "Help, About & Licenses", onNavigateBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
        ) {
            item {
                InfoSectionCard(
                    title = "Recall — Capture anything. Find everything.",
                    body = "Developed for ChiSquareX. Core philosophy: Offline. Intelligent. Private. " +
                        "Recall v1.0 declares zero INTERNET permission.",
                )
            }
            item {
                InfoSectionCard(
                    title = "Search Capability Scope (v1.0)",
                    body = "v1.0 searches recognized Latin and Devanagari text, extracted entities " +
                        "(PNR, UPI ID, amounts, dates, URLs), and Smart Collections. Unlabelled visual-only " +
                        "color/object search and Bengali OCR are not included in v1.0.",
                )
            }
            item {
                InfoSectionCard(
                    title = "Open-Source & Model Licenses",
                    body = "• AndroidX, Jetpack Compose, Room, WorkManager, DataStore, Biometric, Hilt — " +
                        "Apache License 2.0\n" +
                        "• Kotlin, Coroutines, Serialization — Apache License 2.0\n" +
                        "• Coil 3 — Apache License 2.0\n" +
                        "• Google ML Kit Text Recognition v2 (Latin & Devanagari) — Google ML Kit Terms of Service\n" +
                        "• LiteRT Runtime (`litert:1.4.2`) — Apache License 2.0\n" +
                        "• Sentence-Transformers all-MiniLM-L6-v2 (INT8 quantized) — Apache License 2.0",
                )
            }
            if (licenseLines.isNotEmpty()) {
                item {
                    OutlinedButton(
                        onClick = { showFullNotices = !showFullNotices },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (showFullNotices) {
                                "Hide Full Dependency Notice List"
                            } else {
                                "View Complete Third-Party Dependency Notices"
                            },
                        )
                    }
                }
                if (showFullNotices) {
                    item {
                        InfoSectionCard(
                            title = "Complete Resolved Dependencies & Notices",
                            body = licenseLines.joinToString("\n"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsRowCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(RecallSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoImportSettingsCard(
    enabled: Boolean,
    scope: AutoImportScope,
    onToggle: (Boolean) -> Unit,
    onSelectScope: (AutoImportScope) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = RecallSpacing.md)) {
                    Text(
                        text = "Automatic Photo & Screenshot Import",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Automatically discover and index new device images offline via MediaStore.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = enabled, onCheckedChange = onToggle)
            }
            if (enabled) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                    FilterChip(
                        selected = scope == AutoImportScope.ALL_PHOTOS,
                        onClick = { onSelectScope(AutoImportScope.ALL_PHOTOS) },
                        label = { Text("All Photos") },
                    )
                    FilterChip(
                        selected = scope == AutoImportScope.SCREENSHOTS_ONLY,
                        onClick = { onSelectScope(AutoImportScope.SCREENSHOTS_ONLY) },
                        label = { Text("Screenshots Only") },
                    )
                }
            }
        }
    }
}

@Composable
private fun ToggleSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(RecallSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun LibraryDiagnosticsCard(diagnostics: IndexDiagnostics, onSyncNow: () -> Unit, onTrimCache: () -> Unit) {
    val locale = LocalLocale.current.platformLocale
    val cacheMb = diagnostics.appPrivateCacheBytes / (1024.0 * 1024.0)
    val cacheText = if (cacheMb >= 1.0) {
        String.format(locale, "%.1f MB", cacheMb)
    } else {
        "${diagnostics.appPrivateCacheBytes / 1024L} KB"
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
        ) {
            Text(text = "Library & Index Diagnostics", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Indexed: ${diagnostics.indexedCount} • Vectors: ${diagnostics.embeddingCount} • " +
                    "Vaulted: ${diagnostics.vaultedCount} • Missing: ${diagnostics.unavailableCount}\n" +
                    "App cache & thumbnails: $cacheText",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                OutlinedButton(onClick = onSyncNow) {
                    Text("Sync Media Now")
                }
                OutlinedButton(onClick = onTrimCache) {
                    Text("Trim Cache")
                }
            }
        }
    }
}

@Composable
private fun InfoSectionCard(title: String, body: String) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
