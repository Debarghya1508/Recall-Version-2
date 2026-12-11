package com.recall.app.feature.reminders

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ReminderItem
import com.recall.app.core.model.ReminderRepository
import com.recall.app.core.model.ReminderSchedule
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class ReminderEditorDraft(
    val editingId: String? = null,
    val isSuggestionConfirmation: Boolean = false,
    val screenshotId: String? = null,
    val title: String = "",
    val notes: String = "",
    val triggerAtMs: Long = 0L,
)

@Immutable
data class RemindersUiState(
    val suggestions: List<ReminderItem> = emptyList(),
    val scheduled: List<ReminderItem> = emptyList(),
    val editorDraft: ReminderEditorDraft? = null,
    val statusMessage: String? = null,
)

@HiltViewModel
class RemindersViewModel @Inject constructor(
    private val reminderRepository: ReminderRepository,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val editorFlow = MutableStateFlow<ReminderEditorDraft?>(null)
    private val statusFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<RemindersUiState> = combine(
        reminderRepository.observeReminders(),
        editorFlow,
        statusFlow,
    ) { items, editor, status ->
        RemindersUiState(
            suggestions = items.filter { it.isSuggestion },
            scheduled = items.filterNot { it.isSuggestion },
            editorDraft = editor,
            statusMessage = status,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RemindersUiState(),
    )

    fun openNewReminderDialog() {
        val defaultTrigger = timeProvider.nowEpochMs() + ONE_HOUR_MS
        editorFlow.value = ReminderEditorDraft(triggerAtMs = defaultTrigger)
    }

    fun openConfirmSuggestionDialog(item: ReminderItem) {
        editorFlow.value = ReminderEditorDraft(
            editingId = item.id,
            isSuggestionConfirmation = true,
            screenshotId = item.screenshotId,
            title = item.schedule.title,
            notes = item.schedule.notes.orEmpty(),
            triggerAtMs = item.schedule.triggerAtMs.coerceAtLeast(timeProvider.nowEpochMs() + FIVE_MIN_MS),
        )
    }

    fun openRescheduleDialog(item: ReminderItem) {
        editorFlow.value = ReminderEditorDraft(
            editingId = item.id,
            isSuggestionConfirmation = false,
            screenshotId = item.screenshotId,
            title = item.schedule.title,
            notes = item.schedule.notes.orEmpty(),
            triggerAtMs = item.schedule.triggerAtMs,
        )
    }

    fun dismissEditor() {
        editorFlow.value = null
    }

    fun saveReminder(title: String, notes: String, triggerAtMs: Long) {
        val draft = editorFlow.value ?: return
        val schedule = ReminderSchedule(
            title = title,
            notes = notes.ifBlank { null },
            triggerAtMs = triggerAtMs,
            timezoneId = TimeZone.getDefault().id,
            exactRequested = false,
        )
        viewModelScope.launch {
            val result = when {
                draft.editingId != null && draft.isSuggestionConfirmation ->
                    reminderRepository.confirmReminder(draft.editingId, schedule)
                draft.editingId != null ->
                    reminderRepository.rescheduleReminder(draft.editingId, schedule)
                else ->
                    reminderRepository.createReminder(draft.screenshotId, schedule)
            }
            when (result) {
                is AppResult.Success -> {
                    editorFlow.value = null
                    statusFlow.value = "Reminder scheduled"
                }
                is AppResult.Failure -> statusFlow.value = result.error.message
            }
        }
    }

    fun dismissSuggestion(suggestionId: String) {
        viewModelScope.launch {
            reminderRepository.dismissSuggestion(suggestionId)
        }
    }

    fun deleteReminder(reminderId: String) {
        viewModelScope.launch {
            reminderRepository.deleteReminder(reminderId)
        }
    }

    fun clearStatusMessage() {
        statusFlow.value = null
    }

    fun nowEpochMs(): Long = timeProvider.nowEpochMs()

    companion object {
        private const val ONE_HOUR_MS = 60L * 60 * 1000
        private const val FIVE_MIN_MS = 5L * 60 * 1000
    }
}

@Composable
fun RemindersScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenScreenshot: (String) -> Unit = {},
    viewModel: RemindersViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var hasNotifPermission by remember {
        mutableStateOf(checkNotificationPermission(context))
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted
    }
    val requestNotificationPermission = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    state.statusMessage?.let { msg ->
        LaunchedEffect(msg) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = { RecallTopBar(title = "Recall Remind", onNavigateBack = onBack) },
        floatingActionButton = {
            FloatingActionButton(onClick = viewModel::openNewReminderDialog) {
                Icon(imageVector = Icons.Default.Add, contentDescription = "Add reminder")
            }
        },
    ) { padding ->
        RemindersBodyContent(
            padding = padding,
            state = state,
            hasNotifPermission = hasNotifPermission,
            onRequestPermission = requestNotificationPermission,
            onNewReminder = viewModel::openNewReminderDialog,
            onConfirmSuggestion = viewModel::openConfirmSuggestionDialog,
            onDismissSuggestion = viewModel::dismissSuggestion,
            onEditReminder = viewModel::openRescheduleDialog,
            onDeleteReminder = viewModel::deleteReminder,
            onOpenScreenshot = onOpenScreenshot,
        )
    }

    state.editorDraft?.let { draft ->
        ReminderEditorDialog(
            draft = draft,
            nowMs = viewModel.nowEpochMs(),
            onDismiss = viewModel::dismissEditor,
            onConfirm = { title, notes, triggerMs ->
                if (!hasNotifPermission) requestNotificationPermission()
                viewModel.saveReminder(title, notes, triggerMs)
            },
        )
    }
}

@Composable
private fun RemindersBodyContent(
    padding: PaddingValues,
    state: RemindersUiState,
    hasNotifPermission: Boolean,
    onRequestPermission: () -> Unit,
    onNewReminder: () -> Unit,
    onConfirmSuggestion: (ReminderItem) -> Unit,
    onDismissSuggestion: (String) -> Unit,
    onEditReminder: (ReminderItem) -> Unit,
    onDeleteReminder: (String) -> Unit,
    onOpenScreenshot: (String) -> Unit,
) {
    if (state.suggestions.isEmpty() && state.scheduled.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            verticalArrangement = Arrangement.Center,
        ) {
            if (!hasNotifPermission) {
                NotificationPermissionCard(onRequest = onRequestPermission)
            }
            RecallEmptyState(
                icon = Icons.Default.NotificationsNone,
                title = "No reminders scheduled",
                description = "Detected deadlines and travel events appear here as suggestions. " +
                    "Recall never schedules a reminder without your explicit confirmation.",
                primaryActionLabel = "Create Reminder",
                onPrimaryAction = onNewReminder,
            )
        }
    } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
        ) {
            if (!hasNotifPermission) {
                item { NotificationPermissionCard(onRequest = onRequestPermission) }
            }
            if (state.suggestions.isNotEmpty()) {
                item { Text("Suggested From Screenshots", style = MaterialTheme.typography.titleMedium) }
                items(state.suggestions, key = { it.id }) { suggestion ->
                    SuggestionReminderCard(
                        item = suggestion,
                        onConfirm = { onConfirmSuggestion(suggestion) },
                        onDismiss = { onDismissSuggestion(suggestion.id) },
                        onOpenScreenshot = suggestion.screenshotId?.let { id -> { onOpenScreenshot(id) } },
                    )
                }
            }
            if (state.scheduled.isNotEmpty()) {
                item { Text("Scheduled Reminders", style = MaterialTheme.typography.titleMedium) }
                items(state.scheduled, key = { it.id }) { item ->
                    ScheduledReminderCard(
                        item = item,
                        onEdit = { onEditReminder(item) },
                        onDelete = { onDeleteReminder(item.id) },
                        onOpenScreenshot = item.screenshotId?.let { id -> { onOpenScreenshot(id) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationPermissionCard(onRequest: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = RecallSpacing.md, vertical = RecallSpacing.xs),
    ) {
        Row(
            modifier = Modifier.padding(RecallSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
        ) {
            Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f)) {
                Text("Enable notifications", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Grant permission so confirmed reminders alert you on time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onRequest) { Text("Allow") }
        }
    }
}

@Composable
private fun SuggestionReminderCard(
    item: ReminderItem,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onOpenScreenshot: (() -> Unit)?,
) {
    val locale = LocalLocale.current.platformLocale
    val formattedDate = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
        .format(Date(item.schedule.triggerAtMs))

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
        ) {
            Text(text = item.schedule.title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Suggested alert: $formattedDate",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                Button(onClick = onConfirm) { Text("Confirm") }
                OutlinedButton(onClick = onDismiss) { Text("Dismiss") }
                if (onOpenScreenshot != null) {
                    TextButton(onClick = onOpenScreenshot) { Text("Source") }
                }
            }
        }
    }
}

@Composable
private fun ScheduledReminderCard(
    item: ReminderItem,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onOpenScreenshot: (() -> Unit)?,
) {
    val locale = LocalLocale.current.platformLocale
    val formattedDate = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
        .format(Date(item.schedule.triggerAtMs))

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                ) {
                    Icon(Icons.Default.Alarm, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(text = item.schedule.title, style = MaterialTheme.typography.titleMedium)
                }
                Row {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = "Reschedule reminder")
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete reminder")
                    }
                }
            }
            Text(
                text = "$formattedDate (${item.schedule.timezoneId})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            item.schedule.notes?.let { note ->
                Text(text = note, style = MaterialTheme.typography.bodyMedium)
            }
            if (onOpenScreenshot != null) {
                TextButton(onClick = onOpenScreenshot) { Text("Open Source Screenshot") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderEditorDialog(
    draft: ReminderEditorDraft,
    nowMs: Long,
    onDismiss: () -> Unit,
    onConfirm: (String, String, Long) -> Unit,
) {
    var title by rememberSaveable(draft) { mutableStateOf(draft.title) }
    var notes by rememberSaveable(draft) { mutableStateOf(draft.notes) }
    var selectedTriggerMs by rememberSaveable(draft) { mutableLongStateOf(draft.triggerAtMs) }

    val locale = LocalLocale.current.platformLocale
    val formatted = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
        .format(Date(selectedTriggerMs))

    val presets = listOf(
        "Keep" to draft.triggerAtMs,
        "+1 hr" to nowMs + 3_600_000L,
        "+1 day" to nowMs + 86_400_000L,
        "+3 days" to nowMs + 3 * 86_400_000L,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    draft.isSuggestionConfirmation -> "Confirm Reminder"
                    draft.editingId != null -> "Reschedule Reminder"
                    else -> "Schedule Reminder"
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(RecallSpacing.xs))
                Text(text = "Scheduled for: $formatted", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
                ) {
                    presets.forEach { (label, ms) ->
                        FilterChip(
                            selected = selectedTriggerMs == ms,
                            onClick = { selectedTriggerMs = ms },
                            label = { Text(label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(title, notes, selectedTriggerMs) },
                enabled = title.isNotBlank(),
            ) {
                Text("Schedule")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun checkNotificationPermission(context: android.content.Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
