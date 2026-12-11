package com.recall.app.feature.lens

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import com.recall.app.core.model.ScreenshotDetail
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.model.SmartCategory
import java.util.Locale
import org.junit.Test

class LensNoteDigestFormatterTest {

    @Test
    fun `formats structured Markdown digest with categories, visual tags, entities, and OCR`() {
        val detail = ScreenshotDetail(
            summary = ScreenshotSummary(
                id = "s1",
                thumbnailPath = null,
                sourceUri = null,
                mediaStatus = MediaStatus.AVAILABLE,
                indexingStatus = IndexingStatus.INDEXED,
                capturedAtMs = 1_765_000_000_000L,
                contentDateMs = null,
                isFavorite = true,
                isSensitive = false,
                isDemo = false,
                categories = listOf(SmartCategory.TRAVEL),
                visualTags = listOf("Ticket", "Receipt"),
                dominantColors = listOf("Blue", "White"),
            ),
            privateMediaPath = null,
            width = 1080,
            height = 2400,
            fileSizeBytes = 204_800L,
            ocrDocument = OcrDocument(
                screenshotId = "s1",
                rawText = "IndiGo Flight XY88KZ Total ₹5,400",
                normalizedText = "indigo flight xy88kz total rs 5400",
                detectedScripts = setOf(OcrScript.LATIN),
                blocks = emptyList(),
                engineVersion = 1,
                processedAtMs = 1_765_000_000_000L,
            ),
            entities = listOf(
                ExtractedEntity(
                    id = "e1",
                    screenshotId = "s1",
                    blockId = null,
                    type = EntityType.PNR,
                    rawValue = "XY88KZ",
                    normalizedValue = "xy88kz",
                    confidence = ConfidenceLevel.HIGH,
                ),
                ExtractedEntity(
                    id = "e2",
                    screenshotId = "s1",
                    blockId = null,
                    type = EntityType.AMOUNT,
                    rawValue = "₹5,400",
                    normalizedValue = "5400",
                    numericValue = 5400.0,
                    currency = "INR",
                    confidence = ConfidenceLevel.HIGH,
                ),
            ),
        )

        val md = LensNoteDigestFormatter.toMarkdown(detail, Locale.US)
        assertThat(md).contains("# Recall Memory Note")
        assertThat(md).contains("Travel")
        assertThat(md).contains("Ticket, Receipt")
        assertThat(md).contains("Blue, White")
        assertThat(md).contains("**PNR:** XY88KZ")
        assertThat(md).contains("**AMOUNT:** ₹5,400")
        assertThat(md).contains("IndiGo Flight XY88KZ Total ₹5,400")
    }
}
