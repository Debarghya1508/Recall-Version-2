package com.recall.app.feature.ask

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recall.app.core.model.QaEvidence
import com.recall.app.core.model.QaResponse
import com.recall.app.core.model.SearchResultItem
import com.recall.app.core.model.SpendAnalyticsSummary
import com.recall.app.core.ui.components.ConfidenceBadge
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
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = { RecallTopBar(title = "Ask Recall") },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.lg),
        ) {
            item {
                QuestionInputBar(
                    question = state.questionInput,
                    onQuestionChange = viewModel::onQuestionChange,
                    onSubmit = { viewModel.submitQuestion() },
                    onClear = viewModel::clearAnswer,
                )
            }

            item {
                Text(text = "Sample Questions", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(RecallSpacing.sm))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                ) {
                    starterQuestions.forEach { sample ->
                        AssistChip(
                            onClick = { viewModel.submitQuestion(sample) },
                            label = { Text(sample) },
                        )
                    }
                }
            }

            if (state.isSearching) {
                item {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            val errorMsg = state.errorMessage
            if (errorMsg != null) {
                item {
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
            }

            val response = state.response
            val asked = state.submittedQuestion
            val analytics = state.spendAnalytics
            val showAnalytics = asked == null && !state.isSearching && (analytics?.receiptCount ?: 0) > 0
            if (showAnalytics && analytics != null) {
                item {
                    SpendAnalyticsCard(
                        summary = analytics,
                        selectedWindowDays = state.spendWindowDays,
                        onSelectWindowDays = viewModel::loadSpendAnalytics,
                        onAskCategory = { categoryName ->
                            viewModel.submitQuestion("How much did I spend on $categoryName?")
                        },
                    )
                }
            }
            if (asked == null && !state.isSearching) {
                item {
                    RecallEmptyState(
                        icon = Icons.Default.AutoAwesome,
                        title = "Extractive, Grounded Answers",
                        description = "Ask Recall retrieves facts deterministically from your indexed screenshots " +
                            "and cites exact highlighted text boxes—never guessing or inventing numbers.",
                    )
                }
            } else if (response != null && !state.isSearching) {
                item {
                    QaAnswerCard(
                        question = asked.orEmpty(),
                        response = response,
                        onCopyAnswer = { text ->
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as? android.content.ClipboardManager
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("Recall Answer", text))
                            scope.launch {
                                snackbarHostState.showSnackbar("Answer copied")
                            }
                        },
                    )
                }

                if (response.citations.isNotEmpty()) {
                    item {
                        Text(
                            text = "Cited Evidence (${response.citations.size})",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    val evidenceByShot = response.evidenceList.associateBy { it.screenshotId }
                    items(response.citations, key = { it.screenshot.id }) { citation ->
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
                    text = if (evidence?.blockId !=
                        null
                    ) {
                        "Tap to open highlighted text box"
                    } else {
                        "Tap to inspect in Recall Lens"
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
