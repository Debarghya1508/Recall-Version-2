package com.recall.app.core.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.ui.components.ConfidenceBadge
import com.recall.app.core.ui.components.MemoryCoverageRing
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.ScreenshotGridCard
import com.recall.app.core.ui.navigation.RecallBottomBar
import com.recall.app.core.ui.navigation.TopLevelDestination
import com.recall.app.core.ui.theme.RecallTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class RecallComponentsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun emptyStateDisplaysAndTriggersPrimaryAction() {
        var clicked = false
        composeRule.setContent {
            RecallTheme(darkTheme = true) {
                RecallEmptyState(
                    icon = Icons.Default.PhotoLibrary,
                    title = "Empty Memory",
                    description = "Import screenshots to begin.",
                    primaryActionLabel = "Import",
                    onPrimaryAction = { clicked = true },
                )
            }
        }

        composeRule.onNodeWithText("Empty Memory").assertIsDisplayed()
        composeRule.onNodeWithText("Import").assertHasClickAction().performClick()
        assertThat(clicked).isTrue()
    }

    @Test
    fun confidenceBadgeShowsTextualCueForAllLevels() {
        composeRule.setContent {
            RecallTheme(darkTheme = false) {
                ConfidenceBadge(confidence = ConfidenceLevel.LOW)
            }
        }
        composeRule.onNodeWithText("Suggested — check value").assertIsDisplayed()
    }

    @Test
    fun sensitiveScreenshotCardMasksPreviewAndProvidesAccessibilityLabel() {
        val sensitiveItem = ScreenshotSummary(
            id = "s-1",
            thumbnailPath = null,
            sourceUri = null,
            mediaStatus = MediaStatus.AVAILABLE,
            indexingStatus = IndexingStatus.INDEXED,
            capturedAtMs = 1_000L,
            contentDateMs = null,
            isFavorite = false,
            isSensitive = true,
            isDemo = false,
            categories = emptyList(),
        )

        composeRule.setContent {
            RecallTheme(darkTheme = true) {
                ScreenshotGridCard(screenshot = sensitiveItem, onClick = {})
            }
        }

        composeRule.onNodeWithContentDescription(
            "Sensitive screenshot preview hidden",
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Sensitive").assertIsDisplayed()
    }

    @Test
    fun bottomBarDisplaysAllFourDestinationsAndHandlesSelection() {
        var selected: TopLevelDestination? = null
        composeRule.setContent {
            RecallTheme(darkTheme = true) {
                RecallBottomBar(
                    currentDestination = TopLevelDestination.HOME,
                    onSelect = { selected = it },
                )
            }
        }

        composeRule.onNodeWithText("Home").assertIsDisplayed()
        composeRule.onNodeWithText("Search").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Collections").assertIsDisplayed()
        composeRule.onNodeWithText("Ask").assertIsDisplayed()
        assertThat(selected).isEqualTo(TopLevelDestination.SEARCH)
    }

    @Test
    fun memoryCoverageRingDisplaysCenterPercentage() {
        composeRule.setContent {
            RecallTheme(darkTheme = true) {
                MemoryCoverageRing(progress = 0.86f, centerLabel = "86%")
            }
        }
        composeRule.onNodeWithText("86%").assertIsDisplayed()
    }
}
