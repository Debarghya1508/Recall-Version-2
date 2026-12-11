package com.recall.app.core.ai

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import org.junit.Test

class RegexContextualEntityExtractorTest {

    private val extractor = RegexContextualEntityExtractor()

    @Test
    fun `extracts all 11 entity types with Indian formats and bounding-box provenance`() {
        val b0 = OcrBlock(
            id = "blk_0",
            screenshotId = "shot_1",
            blockIndex = 0,
            text = "Paid to Blue Cafe via GPay rahul@okaxis\nTotal ₹1,48,500 UTR: 918273645512",
            bounds = NormalizedRect(0.05f, 0.10f, 0.95f, 0.28f),
            script = OcrScript.LATIN,
        )
        val b1 = OcrBlock(
            id = "blk_1",
            screenshotId = "shot_1",
            blockIndex = 1,
            text = "IRCTC PNR: 4829104512 Departure: 20/12/2026 06:30 PM\nIndiGo Tracking AWB: BD9988776655",
            bounds = NormalizedRect(0.05f, 0.30f, 0.95f, 0.55f),
            script = OcrScript.LATIN,
        )
        val b2 = OcrBlock(
            id = "blk_2",
            screenshotId = "shot_1",
            blockIndex = 2,
            text = "Mob: +91 9876543210 | support@irctc.co.in | https://irctc.co.in/eticket\nBooked on 15 Dec 2026",
            bounds = NormalizedRect(0.05f, 0.60f, 0.95f, 0.85f),
            script = OcrScript.LATIN,
        )
        val doc = OcrDocument(
            screenshotId = "shot_1",
            rawText = listOf(b0.text, b1.text, b2.text).joinToString("\n"),
            normalizedText = listOf(b0.text, b1.text, b2.text).joinToString("\n"),
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = listOf(b0, b1, b2),
            engineVersion = 1,
            processedAtMs = 1L,
        )

        val entities = extractor.extract(doc)
        val typesFound = entities.map { it.type }.toSet()

        val expectedTextEntities = listOf(
            EntityType.PHONE,
            EntityType.EMAIL,
            EntityType.URL,
            EntityType.DATE_TIME,
            EntityType.AMOUNT,
            EntityType.UPI_ID,
            EntityType.TXN_ID,
            EntityType.PNR,
            EntityType.TRACKING_ID,
            EntityType.ORG,
            EntityType.DEADLINE,
        )
        assertThat(typesFound).containsExactlyElementsIn(expectedTextEntities)

        val upi = entities.first { it.type == EntityType.UPI_ID }
        assertThat(upi.normalizedValue).isEqualTo("rahul@okaxis")
        assertThat(upi.confidence).isEqualTo(ConfidenceLevel.HIGH)
        assertThat(upi.blockId).isEqualTo("blk_0")
        assertThat(upi.bounds).isEqualTo(b0.bounds)

        val amount = entities.first { it.type == EntityType.AMOUNT }
        assertThat(amount.numericValue).isEqualTo(148500.0)
        assertThat(amount.currency).isEqualTo("INR")

        val pnr = entities.first { it.type == EntityType.PNR }
        assertThat(pnr.normalizedValue).isEqualTo("4829104512")
        assertThat(entities.none { it.type == EntityType.PHONE && it.normalizedValue == "4829104512" }).isTrue()

        val phone = entities.first { it.type == EntityType.PHONE }
        assertThat(phone.normalizedValue).isEqualTo("919876543210")
        assertThat(phone.confidence).isEqualTo(ConfidenceLevel.HIGH)

        val deadline = entities.first { it.type == EntityType.DEADLINE }
        assertThat(deadline.normalizedValue).isEqualTo("2026-12-20")
        assertThat(deadline.epochMs).isNotNull()

        val dt = entities.first { it.type == EntityType.DATE_TIME }
        assertThat(dt.normalizedValue).isEqualTo("2026-12-15")
    }

    @Test
    fun `ambiguous unknown UPI handle receives LOW confidence while email is not confused with UPI`() {
        val doc = OcrDocument(
            screenshotId = "shot_2",
            rawText = "Contact alice@example.com or handle bob@unknownpsp",
            normalizedText = "Contact alice@example.com or handle bob@unknownpsp",
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = emptyList(),
            engineVersion = 1,
            processedAtMs = 1L,
        )

        val entities = extractor.extract(doc)
        assertThat(entities.filter { it.type == EntityType.EMAIL }.map { it.normalizedValue })
            .containsExactly("alice@example.com")

        val upis = entities.filter { it.type == EntityType.UPI_ID }
        assertThat(upis).hasSize(1)
        assertThat(upis.first().normalizedValue).isEqualTo("bob@unknownpsp")
        assertThat(upis.first().confidence).isEqualTo(ConfidenceLevel.LOW)
    }

    @Test
    fun `extracts contextual labeled amount when OCR drops currency glyph`() {
        val doc = OcrDocument(
            screenshotId = "shot_3",
            rawText = "Paid to IRCTC Rail Connect\nAmount: 1,485.00\nTrain: 12005 Kalka Shatabdi",
            normalizedText = "Paid to IRCTC Rail Connect\nAmount: 1,485.00\nTrain: 12005 Kalka Shatabdi",
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = emptyList(),
            engineVersion = 1,
            processedAtMs = 1L,
        )

        val amounts = extractor.extract(doc).filter { it.type == EntityType.AMOUNT }
        assertThat(amounts).hasSize(1)
        assertThat(amounts.first().numericValue).isEqualTo(1485.0)
        assertThat(amounts.first().currency).isEqualTo("INR")
        assertThat(amounts.first().confidence).isEqualTo(ConfidenceLevel.MEDIUM)
    }
}
