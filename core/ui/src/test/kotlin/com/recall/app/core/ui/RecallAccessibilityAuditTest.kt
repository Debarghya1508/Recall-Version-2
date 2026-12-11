package com.recall.app.core.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrScript
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.ui.components.RecallLensOverlay
import com.recall.app.core.ui.components.ScreenshotGridCard
import com.recall.app.core.ui.theme.RecallTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class RecallAccessibilityAuditTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `sensitive screenshot card exposes privacy-safe TalkBack label and hides text`() {
        val sensitive = ScreenshotSummary(
            id = "otp_secret_999",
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
                ScreenshotGridCard(screenshot = sensitive, onClick = {})
            }
        }

        composeRule.onNodeWithContentDescription("Sensitive screenshot preview hidden").assertIsDisplayed()
    }

    @Test
    fun `lens overlay exposes custom TalkBack block traversal actions`() {
        val block = OcrBlock("b1", "s1", 0, "PNR 4829104756", NormalizedRect(0.1f, 0.1f, 0.9f, 0.3f), OcrScript.LATIN)

        composeRule.setContent {
            RecallTheme(darkTheme = true) {
                RecallLensOverlay(
                    imageModel = null,
                    imageWidth = 1080,
                    imageHeight = 1920,
                    blocks = listOf(block),
                    entities = emptyList(),
                    selectedBlockId = null,
                    overlayEnabled = true,
                    onSelectBlock = {},
                )
            }
        }

        val node = composeRule.onNode(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ContentDescription,
                listOf("Interactive Recall Lens viewer with 1 text blocks"),
            ),
        ).fetchSemanticsNode()

        val customActions = node.config[SemanticsActions.CustomActions]
        assertThat(customActions.map { it.label }).contains("Select block: PNR 4829104756")
    }
}
