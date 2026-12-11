package com.recall.app.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrScript
import com.recall.app.core.ui.components.RecallLensOverlay
import com.recall.app.core.ui.theme.RecallTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class RecallLensOverlayUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun tapInsideOverlayBlockSelectsMatchingOcrBlock() {
        var selectedBlock: OcrBlock? = null
        val fullCoverBlock = OcrBlock(
            id = "b_center",
            screenshotId = "s1",
            blockIndex = 0,
            text = "₹1,485 Paid",
            bounds = NormalizedRect(0.1f, 0.1f, 0.9f, 0.9f),
            script = OcrScript.LATIN,
        )

        composeRule.setContent {
            RecallTheme(darkTheme = true) {
                Box(modifier = Modifier.size(300.dp)) {
                    RecallLensOverlay(
                        imageModel = null,
                        imageWidth = 300,
                        imageHeight = 300,
                        blocks = listOf(fullCoverBlock),
                        entities = emptyList(),
                        selectedBlockId = null,
                        overlayEnabled = true,
                        onSelectBlock = { selectedBlock = it },
                    )
                }
            }
        }

        val node = composeRule.onNodeWithContentDescription(
            "Interactive Recall Lens viewer",
            substring = true,
        )
        node.assertIsDisplayed()
        node.performTouchInput { click(center) }
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertThat(selectedBlock?.id).isEqualTo("b_center")
    }
}
