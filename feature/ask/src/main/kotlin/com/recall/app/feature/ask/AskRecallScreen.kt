package com.recall.app.feature.ask

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recall.app.core.model.CategorySpendBreakdown
import com.recall.app.core.model.QaEvidence
import com.recall.app.core.model.QaResponse
import com.recall.app.core.model.RagCapabilityTier
import com.recall.app.core.model.SearchResultItem
import com.recall.app.core.model.SpendAnalyticsSummary
import com.recall.app.core.ui.components.ConfidenceBadge
import com.recall.app.core.ui.components.PulseDotIndicator
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.components.ScreenshotThumbnailBox
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import kotlinx.coroutines.launch

private val starterQuestions = listOf(
    "How much did I pay for my train ticket?",
    "How much did I spend on travel?",
    "What is my PNR number?",
    "What is my Wi-Fi password?",
    "List all my PNRs",
    "When is the internship deadline?",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskRecallScreen(
    onOpenScreenshot: (screenshotId: String, focusBlockId: String?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AskRecallViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val copyAnswerText: (String) -> Unit = { text ->
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Recall Answer", text))
        scope.launch {
            snackbarHostState.showSnackbar("Answer copied")
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            RecallTopBar(
                title = "Ask Recall",
                actions = {
                    if (state.conversationHistory.isNotEmpty()) {
                        IconButton(onClick = viewModel::clearThread) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = "Clear conversation thread",
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        AskRecallBody(
            state = state,
            onQuestionChange = viewModel::onQuestionChange,
            onSubmit = viewModel::submitQuestion,
            onClear = viewModel::clearAnswer,
            onCancel = viewModel::cancelGeneration,
            onSelectWindowDays = viewModel::loadSpendAnalytics,
            onCopyAnswer = copyAnswerText,
            onOpenScreenshot = onOpenScreenshot,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskRecallBody(
    state: AskRecallUiState,
    onQuestionChange: (String) -> Unit,
    onSubmit: (String?) -> Unit,
    onClear: () -> Unit,
    onCancel: () -> Unit,
    onSelectWindowDays: (Int) -> Unit,
    onCopyAnswer: (String) -> Unit,
    onOpenScreenshot: (screenshotId: String, focusBlockId: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val historyTurns = state.conversationHistory
    val analytics = state.spendAnalytics
    val isIdle = historyTurns.isEmpty() && state.submittedQuestion == null && !state.isSearching
    val displayTurns = resolveDisplayTurns(state)

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(RecallSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(RecallSpacing.lg),
    ) {
        item {
            QuestionInputBar(
                question = state.questionInput,
                onQuestionChange = onQuestionChange,
                onSubmit = { onSubmit(null) },
                onClear = onClear,
            )
        }
        item {
            SampleQuestionsSection(onSelectSample = { sample -> onSubmit(sample) })
        }
        if (state.isSearching) {
            item { AskThinkingBanner(onCancel = onCancel) }
        }
        state.errorMessage?.let { errorMsg ->
            item { AskErrorBanner(errorMsg = errorMsg) }
        }
        if (isIdle && analytics != null && analytics.receiptCount > 0) {
            item {
                SpendAnalyticsCard(
                    summary = analytics,
                    selectedWindowDays = state.spendWindowDays,
                    onSelectWindowDays = onSelectWindowDays,
                    onAskCategory = { categoryName ->
                        onSubmit("How much did I spend on $categoryName?")
                    },
                )
            }
        }
        if (isIdle) {
            item {
                RecallEmptyState(
                    icon = Icons.Default.AutoAwesome,
                    title = "Extractive, Grounded Answers",
                    description = "Ask Recall retrieves facts deterministically from your indexed screenshots " +
                        "and cites exact highlighted text boxes—never guessing or inventing numbers.",
                )
            }
        } else {
            items(displayTurns, key = { it.id }) { turn ->
                QaTurnSection(
                    turn = turn,
                    onCopyAnswer = onCopyAnswer,
                    onOpenScreenshot = onOpenScreenshot,
                )
            }
        }
    }
}

private fun resolveDisplayTurns(state: AskRecallUiState): List<QaTurnUi> = when {
    state.conversationHistory.isNotEmpty() -> state.conversationHistory.reversed()
    state.response != null && !state.isSearching -> {
        listOf(QaTurnUi(id = 0L, question = state.submittedQuestion.orEmpty(), response = state.response))
    }
    else -> emptyList()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SampleQuestionsSection(onSelectSample: (String) -> Unit) {
    Column {
        Text(text = "Sample Questions", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(RecallSpacing.sm))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
        ) {
            starterQuestions.forEach { sample ->
                AssistChip(
                    onClick = { onSelectSample(sample) },
                    label = { Text(sample) },
                )
            }
        }
    }
}

@Composable
private fun AskThinkingBanner(onCancel: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(RecallSpacing.md),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PulseDotIndicator(color = MaterialTheme.colorScheme.primary)
                Text(
                    text = "Running on-device hybrid retrieval & citation check...",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCancel) {
                    Text("Cancel")
                }
            }
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun AskErrorBanner(errorMsg: String) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = errorMsg,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(RecallSpacing.md),
        )
    }
}

@Composable
private fun QaTurnSection(
    turn: QaTurnUi,
    onCopyAnswer: (String) -> Unit,
    onOpenScreenshot: (screenshotId: String, focusBlockId: String?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(RecallSpacing.md)) {
        QaAnswerCard(
            question = turn.question,
            response = turn.response,
            onCopyAnswer = onCopyAnswer,
        )
        if (turn.response.citations.isNotEmpty()) {
            Text(
                text = "Cited Evidence (${turn.response.citations.size})",
                style = MaterialTheme.typography.titleMedium,
            )
            val evidenceByShot = turn.response.evidenceList.associateBy { it.screenshotId }
            turn.response.citations.forEach { citation ->
                QaEvidenceCard(
                    citation = citation,
                    evidence = evidenceByShot[citation.screenshot.id],
                    onClick = {
                        onOpenScreenshot(
                            citation.screenshot.id,
                            evidenceByShot[citation.screenshot.id]?.blockId,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun QuestionInputBar(
    question: String,
    onQuestionChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = question,
        onValueChange = onQuestionChange,
        placeholder = { Text("Ask a factual question over your screenshots") },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (question.isNotBlank()) {
                    IconButton(onClick = onClear) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear question")
                    }
                }
                IconButton(
                    onClick = onSubmit,
                    enabled = question.isNotBlank(),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Submit question",
                    )
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        shape = MaterialTheme.shapes.extraLarge,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun QaAnswerCard(
    question: String,
    response: QaResponse,
    onCopyAnswer: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = modifier.fillMaxWidth(),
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
                Text(
                    text = question,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.width(RecallSpacing.sm))
                ConfidenceBadge(confidence = response.confidence)
                if (!response.fallbackOnly && !response.answerText.isNullOrBlank()) {
                    IconButton(onClick = { onCopyAnswer(response.answerText.orEmpty()) }) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy answer",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            response.resolvedQuestion?.let { resolved ->
                Text(
                    text = "Context resolved: $resolved",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!response.fallbackOnly && response.answerText != null) {
                Text(
                    text = response.answerText.orEmpty(),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Text(
                    text = "Couldn't confirm an exact answer",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                )
            }

            response.explanation?.takeIf { it.isNotBlank() }?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            RagAnswerMetadataFooter(response = response)
        }
    }
}

@Composable
private fun RagAnswerMetadataFooter(response: QaResponse) {
    val tierLabel = when (response.capabilityTier) {
        RagCapabilityTier.ESSENTIAL -> "Essential • Deterministic"
        RagCapabilityTier.ENHANCED -> "Enhanced • Local RAG"
        RagCapabilityTier.ADVANCED -> "Advanced • Local Model"
    }
    Text(
        text = buildString {
            append(tierLabel)
            if (response.verifiedClaims.isNotEmpty()) {
                append(" • ${response.verifiedClaims.size} verified claim(s)")
            }
        },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    response.conflicts.forEach { conflict ->
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Conflict (${conflict.fieldLabel}): ${conflict.resolutionNote}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(RecallSpacing.sm),
            )
        }
    }
}

@Composable
private fun QaEvidenceCard(
    citation: SearchResultItem,
    evidence: QaEvidence?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snippetText = evidence?.snippet?.takeIf { it.isNotBlank() } ?: citation.snippet
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(RecallSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ScreenshotThumbnailBox(
                screenshot = citation.screenshot,
                modifier = Modifier
                    .size(width = 64.dp, height = 84.dp)
                    .clip(MaterialTheme.shapes.small),
            )
            Spacer(modifier = Modifier.width(RecallSpacing.md))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
            ) {
                evidence?.extractedValue?.let { extracted ->
                    Text(
                        text = extracted,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (!snippetText.isNullOrBlank() && !citation.screenshot.isSensitive) {
                    Text(
                        text = snippetText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (citation.screenshot.isSensitive) {
                    Text(
                        text = "Sensitive screenshot — open in Recall Lens to inspect",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = when {
                        evidence?.blockId != null && evidence.pageNumber > 1 ->
                            "Page ${evidence.pageNumber} • Tap to open highlighted text box"
                        evidence?.blockId != null -> "Tap to open highlighted text box"
                        else -> "Tap to inspect in Recall Lens"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = "Open in Recall Lens",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpendAnalyticsCard(
    summary: SpendAnalyticsSummary,
    selectedWindowDays: Int,
    onSelectWindowDays: (Int) -> Unit,
    onAskCategory: (String) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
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
                Text(
                    text = "Offline Spend Insights",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "${summary.receiptCount} receipts",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.xs)) {
                listOf(30, 90, 365).forEach { days ->
                    FilterChip(
                        selected = selectedWindowDays == days,
                        onClick = { onSelectWindowDays(days) },
                        label = { Text("${days}d") },
                    )
                }
            }
            summary.totalsByCurrency.forEach { total ->
                Text(
                    text = "${formatSpendTotal(total.currency, total.totalAmount)} (${total.transactionCount} txns)",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (summary.categoryBreakdown.isNotEmpty()) {
                SpendBreakdownCanvasBar(categories = summary.categoryBreakdown.take(4))
                HorizontalDivider()
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
                ) {
                    summary.categoryBreakdown.take(4).forEach { cat ->
                        AssistChip(
                            onClick = { onAskCategory(cat.categoryName) },
                            label = {
                                Text("${cat.categoryName}: ${formatSpendTotal(cat.currency, cat.totalAmount)}")
                            },
                        )
                    }
                }
            }
            if (summary.monthlyTrend.isNotEmpty()) {
                summary.monthlyTrend.take(3).forEach { bucket ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = bucket.monthLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${formatSpendTotal(bucket.currency, bucket.totalAmount)} (${bucket.itemCount})",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpendBreakdownCanvasBar(categories: List<CategorySpendBreakdown>) {
    val total = categories.sumOf { it.totalAmount }.coerceAtLeast(1.0)
    val reducedMotion = RecallThemeTokens.isReducedMotion
    val revealFraction by animateFloatAsState(
        targetValue = 1f,
        animationSpec = if (reducedMotion) tween(0) else tween(650, easing = FastOutSlowInEasing),
        label = "spendBarReveal",
    )
    val segmentPalette = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        RecallThemeTokens.extendedColors.success,
        RecallThemeTokens.extendedColors.warning,
    )
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Column(verticalArrangement = Arrangement.spacedBy(RecallSpacing.xs)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(6.dp)),
        ) {
            drawRoundRect(
                color = trackColor,
                size = size,
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
            var cursorX = 0f
            val totalWidth = size.width * revealFraction
            categories.forEachIndexed { idx, cat ->
                val segW = ((cat.totalAmount / total).toFloat() * totalWidth).coerceAtLeast(0f)
                if (segW > 0.5f) {
                    drawRect(
                        color = segmentPalette[idx % segmentPalette.size],
                        topLeft = Offset(cursorX, 0f),
                        size = Size(segW, size.height),
                    )
                    cursorX += segW
                }
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            categories.forEachIndexed { idx, cat ->
                val pct = ((cat.totalAmount / total) * 100.0).toInt().coerceIn(0, 100)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(segmentPalette[idx % segmentPalette.size]),
                    )
                    Text(
                        text = "${cat.categoryName} $pct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun formatSpendTotal(currency: String, amount: Double): String {
    val symbol = when (currency.uppercase(java.util.Locale.ROOT)) {
        "INR" -> "₹"
        "USD" -> "$"
        "EUR" -> "€"
        else -> "$currency "
    }
    return if (amount == amount.toLong().toDouble()) {
        "$symbol${String.format(java.util.Locale.US, "%,d", amount.toLong())}"
    } else {
        "$symbol${String.format(java.util.Locale.US, "%,.2f", amount)}"
    }
}
