package com.recall.app.feature.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.recall.app.core.model.MediaAccessLevel
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.permissions.MediaPermissionHelper
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import kotlinx.coroutines.launch

private data class OnboardingPage(val icon: ImageVector, val title: String, val body: String)

private val onboardingPages = listOf(
    OnboardingPage(
        icon = Icons.Default.Lock,
        title = "Capture anything privately",
        body = "Your screenshots stay on your device. Recall runs OCR, embeddings, and entity extraction " +
            "offline with zero cloud servers.",
    ),
    OnboardingPage(
        icon = Icons.Default.Search,
        title = "Find by meaning or exact ID",
        body = "Search receipts by amount, trains by PNR, internships by deadline, or code snippets " +
            "in natural language.",
    ),
    OnboardingPage(
        icon = Icons.Default.AutoAwesome,
        title = "Act with Recall Lens & Reminders",
        body = "Tap extracted UPI IDs, URLs, and dates directly on screenshots—and set reminders " +
            "only when you confirm.",
    ),
)

@Composable
fun OnboardingScreen(onContinueToPermissions: () -> Unit, onSkip: () -> Unit, modifier: Modifier = Modifier) {
    val pagerState = rememberPagerState(pageCount = { onboardingPages.size })
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(RecallSpacing.xl),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onSkip) {
                Text("Skip")
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f),
        ) { index ->
            val page = onboardingPages[index]
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(84.dp),
                ) {
                    Icon(
                        imageVector = page.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(22.dp),
                    )
                }
                Spacer(modifier = Modifier.height(RecallSpacing.xl))
                Text(
                    text = page.title,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(RecallSpacing.md))
                Text(
                    text = page.body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = RecallSpacing.lg),
            horizontalArrangement = Arrangement.Center,
        ) {
            repeat(onboardingPages.size) { index ->
                val selected = pagerState.currentPage == index
                Surface(
                    shape = CircleShape,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .size(if (selected) 10.dp else 8.dp),
                ) {}
            }
        }

        Button(
            onClick = {
                if (pagerState.currentPage < onboardingPages.lastIndex) {
                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                } else {
                    onContinueToPermissions()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Text(
                if (pagerState.currentPage < onboardingPages.lastIndex) "Next" else "Continue",
            )
        }
    }
}

@Composable
fun PermissionPrivacyScreen(
    onBack: () -> Unit,
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (MediaPermissionHelper.resolveAccessLevel(context) != MediaAccessLevel.NONE) {
            viewModel.enableAutoImportAndComplete(onCompleted)
        } else {
            viewModel.completeManualOnlyOnboarding(onCompleted)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        RecallTopBar(
            title = "Privacy & Permissions",
            onNavigateBack = onBack,
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
        ) {
            Text(
                text = "Offline. Intelligent. Private.",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "Recall is built without network permissions or cloud accounts. " +
                    "Your screenshots and text never leave your phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrivacyPromiseCard(
                icon = Icons.Default.Shield,
                title = "Zero Internet Permission",
                body = "Recall v1.0 declares no INTERNET permission. All OCR, search, and entity " +
                    "extraction run locally.",
            )
            PrivacyPromiseCard(
                icon = Icons.Default.PhotoLibrary,
                title = "Automatic Photo & Screenshot Discovery",
                body = "Grant photo access so Recall automatically indexes new photos and screenshots " +
                    "offline via MediaStore, or skip anytime to pick photos manually.",
            )
            PrivacyPromiseCard(
                icon = Icons.Default.NotificationsNone,
                title = "Optional Reminder Notifications",
                body = "Notification access is requested only if you confirm a deadline reminder in Recall Remind.",
            )
        }

        Column(
            modifier = Modifier.padding(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
        ) {
            Button(
                onClick = {
                    if (MediaPermissionHelper.resolveAccessLevel(context) != MediaAccessLevel.NONE) {
                        viewModel.enableAutoImportAndComplete(onCompleted)
                    } else {
                        mediaPermissionLauncher.launch(MediaPermissionHelper.requiredMediaPermissions())
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text("Enable Automatic Import & Start")
            }
            OutlinedButton(
                onClick = { viewModel.completeManualOnlyOnboarding(onCompleted) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text("Use Manual Picker Only")
            }
        }
    }
}

@Composable
private fun PrivacyPromiseCard(icon: ImageVector, title: String, body: String) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(RecallSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
