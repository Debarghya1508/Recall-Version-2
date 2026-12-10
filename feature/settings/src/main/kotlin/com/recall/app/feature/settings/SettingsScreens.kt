package com.recall.app.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recall.app.core.datastore.ThemeMode
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenPrivacySecurity: () -> Unit,
    onOpenHelpAbout: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier.fillMaxSize(),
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
                        Text(text = "Offline OCR Language Support", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Supported: Latin & Devanagari (bundled ML Kit v2).\n" +
                                "Not supported in v1.0: Bengali and other non-Latin/Devanagari scripts.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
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

@Composable
fun PrivacySecurityScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    var showWipeDialog by rememberSaveable { mutableStateOf(false) }

    if (showWipeDialog) {
        AlertDialog(
            onDismissRequest = { showWipeDialog = false },
            title = { Text("Delete all Recall index data?") },
            text = {
                Text(
                    "This clears all OCR text, embeddings, extracted entities, and search history from Recall. " +
                        "Original screenshots in your system Gallery are not touched.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.wipeAllIndexData()
                        showWipeDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("Delete All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeDialog = false }) { Text("Cancel") }
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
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
                    subtitle = "Require fingerprint/PIN to open Recall (Phase 11 gate)",
                    checked = prefs.biometricLockEnabled,
                    onCheckedChange = viewModel::setBiometricLockEnabled,
                )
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
                    onClick = { showWipeDialog = true },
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
                        "• Google ML Kit Text Recognition v2 — Google ML Kit Terms of Service\n" +
                        "• LiteRT — Apache License 2.0",
                )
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
