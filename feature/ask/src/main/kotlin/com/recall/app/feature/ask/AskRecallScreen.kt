package com.recall.app.feature.ask

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens

private val starterQuestions = listOf(
    "How much did I pay for my train ticket?",
    "What is my PNR number?",
    "When is the internship deadline?",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskRecallScreen(modifier: Modifier = Modifier) {
    var question by rememberSaveable { mutableStateOf("") }
    var submittedQuestion by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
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
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    placeholder = { Text("Ask a factual question over your screenshots") },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                if (question.isNotBlank()) {
                                    submittedQuestion = question.trim()
                                }
                            },
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Submit question",
                            )
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.fillMaxWidth(),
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
                            onClick = {
                                question = sample
                                submittedQuestion = sample
                            },
                            label = { Text(sample) },
                        )
                    }
                }
            }

            item {
                val asked = submittedQuestion
                if (asked == null) {
                    RecallEmptyState(
                        icon = Icons.Default.AutoAwesome,
                        title = "Extractive, Grounded Answers",
                        description = "Ask Recall uses deterministic entity retrieval and evidence " +
                            "highlighting—never fabricated generative text. Wire-up completes in Phase 9.",
                    )
                } else {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            RecallThemeTokens.extendedColors.hairlineBorder,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(RecallSpacing.lg),
                            verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                        ) {
                            Text(text = asked, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "No indexed evidence matches this question yet. " +
                                    "Extractive QA engine is scheduled for Phase 9.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
