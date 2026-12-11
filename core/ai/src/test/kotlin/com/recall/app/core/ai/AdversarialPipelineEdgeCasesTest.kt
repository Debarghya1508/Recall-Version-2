package com.recall.app.core.ai

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import com.recall.app.core.model.SmartCategory
import org.junit.Test

/**
 * Verifies adversarial inputs from TESTING.md §2 across OCR normalization, chunking,
 * entity extraction, and category classification without exceptions or data leaks.
 */
class AdversarialPipelineEdgeCasesTest {

    @Test
    fun `empty OCR document yields safe defaults without crashes`() {
        val emptyDoc = OcrDocument(
            screenshotId = "blank_1",
            rawText = "",
            normalizedText = "",
            detectedScripts = emptySet(),
            blocks = emptyList(),
            engineVersion = 1,
            processedAtMs = 1_000L,
        )
        val extractor = RegexContextualEntityExtractor()
        val classifier = RuleHybridCategoryClassifier()

        assertThat(TextChunker.buildChunks(emptyDoc)).isEmpty()
        assertThat(extractor.extract(emptyDoc)).isEmpty()
        val cats = classifier.classify(emptyDoc, emptyList())
        assertThat(cats.keys).containsExactly(SmartCategory.MISCELLANEOUS)
    }

    @Test
    fun `unsupported Bengali Unicode script is handled gracefully without crash`() {
        val bengaliText = "আমার ট্রেন টিকিট ২০২৬ কলকাতা"
        val doc = OcrDocument(
            screenshotId = "bn_1",
            rawText = bengaliText,
            normalizedText = OcrTextNormalizer.normalize(bengaliText),
            detectedScripts = emptySet(),
            blocks = listOf(OcrBlock("b1", "bn_1", 0, bengaliText, NormalizedRect(0f, 0f, 1f, 0.2f), OcrScript.LATIN)),
            engineVersion = 1,
            processedAtMs = 1_000L,
        )
        val extractor = RegexContextualEntityExtractor()
        val classifier = RuleHybridCategoryClassifier()

        val chunks = TextChunker.buildChunks(doc)
        val entities = extractor.extract(doc)
        val cats = classifier.classify(doc, entities)

        assertThat(chunks).isNotEmpty()
        assertThat(cats).isNotEmpty()
    }

    @Test
    fun `long scroll 500-word screenshot chunks deterministically within bounds`() {
        val longParagraph = (1..50).joinToString(" ") { idx -> "receipt entry item$idx payment confirmed rs 100" }
        val blocks = (0 until 10).map { idx ->
            OcrBlock(
                id = "long_b_$idx",
                screenshotId = "long_1",
                blockIndex = idx,
                text = longParagraph,
                bounds = NormalizedRect(0f, idx * 0.09f, 1f, (idx + 1) * 0.09f),
                script = OcrScript.LATIN,
            )
        }
        val doc = OcrDocument(
            screenshotId = "long_1",
            rawText = blocks.joinToString("\n") { it.text },
            normalizedText = blocks.joinToString("\n") { it.text },
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = blocks,
            engineVersion = 1,
            processedAtMs = 1_000L,
        )

        val chunks = TextChunker.buildChunks(doc)
        assertThat(chunks.size).isAtLeast(2)
        assertThat(chunks.size).isAtMost(24)
    }
}
