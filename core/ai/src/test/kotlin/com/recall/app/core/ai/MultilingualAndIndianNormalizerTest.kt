package com.recall.app.core.ai

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import kotlinx.coroutines.test.runTest
import org.junit.Test

class MultilingualAndIndianNormalizerTest {

    private val extractor = RegexContextualEntityExtractor()

    @Test
    fun `script detector and router classify mixed scripts and keep Bengali pixel support honest`() = runTest {
        val mixed = "ChiSquareX परीक्षा 2026 পরীক্ষা"
        val scripts = IndianMultilingualNormalizer.detectScripts(mixed)
        assertThat(scripts).containsExactly(OcrScript.LATIN, OcrScript.DEVANAGARI, OcrScript.BENGALI)

        assertThat(ScriptOcrRouter.capabilityFor(OcrScript.LATIN)?.status).isEqualTo(ScriptRecognizerStatus.BUNDLED)
        assertThat(ScriptOcrRouter.capabilityFor(OcrScript.DEVANAGARI)?.status)
            .isEqualTo(ScriptRecognizerStatus.BUNDLED)
        assertThat(ScriptOcrRouter.capabilityFor(OcrScript.BENGALI)?.status)
            .isEqualTo(ScriptRecognizerStatus.UNSUPPORTED_BY_DEFAULT)
        assertThat(NoOpBengaliOcrFallback.isInstalled()).isFalse()
    }

    @Test
    fun `entity extractor normalizes lakh, crore, regional numerals, and months while keeping raw intact`() {
        val rawHindiDoc = """
            अंतिम तिथि: १५ दिसंबर २०२६
            शुल्क भुगतान ₹१,५०,०००
            यूटीआर: 918273645512 पीएनआर: 4829104512
        """.trimIndent()
        val hiDoc = OcrDocument(
            screenshotId = "hi_1",
            rawText = rawHindiDoc,
            normalizedText = rawHindiDoc,
            detectedScripts = setOf(OcrScript.DEVANAGARI),
            blocks = emptyList(),
            engineVersion = 1,
            processedAtMs = 1_000L,
        )
        val hiEntities = extractor.extract(hiDoc)

        val amount = hiEntities.first { it.type == EntityType.AMOUNT }
        assertThat(amount.rawValue).contains("₹१,५०,०००")
        assertThat(amount.normalizedValue).isEqualTo("INR:150000")
        assertThat(amount.numericValue).isEqualTo(150000.0)

        val deadline = hiEntities.first { it.type == EntityType.DEADLINE }
        assertThat(deadline.rawValue).contains("१५ दिसंबर २०२६")
        assertThat(deadline.normalizedValue).isEqualTo("2026-12-15")

        assertThat(hiEntities.first { it.type == EntityType.TXN_ID }.normalizedValue).isEqualTo("918273645512")
        assertThat(hiEntities.first { it.type == EntityType.PNR }.normalizedValue).isEqualTo("4829104512")

        val bnText = "রসিদ ৫০০ টাকা তারিখ ১৫ ডিসেম্বর ২০২৬ এবং ₹2.5 crore"
        val bnDoc = OcrDocument(
            screenshotId = "bn_1",
            rawText = bnText,
            normalizedText = bnText,
            detectedScripts = setOf(OcrScript.BENGALI),
            blocks = emptyList(),
            engineVersion = 1,
            processedAtMs = 1_000L,
        )
        val bnEntities = extractor.extract(bnDoc)
        val amounts = bnEntities.filter { it.type == EntityType.AMOUNT }.map { it.numericValue }
        assertThat(amounts).containsAtLeast(500.0, 25_000_000.0)
        assertThat(bnEntities.first { it.type == EntityType.DATE_TIME }.normalizedValue).isEqualTo("2026-12-15")
    }

    @Test
    fun `ambiguous slash dates receive MEDIUM confidence while unambiguous dates receive HIGH`() {
        val doc = OcrDocument(
            screenshotId = "date_amb",
            rawText = "Invoice date: 05/06/2026\nConfirmed travel: 22/12/2026",
            normalizedText = "Invoice date: 05/06/2026\nConfirmed travel: 22/12/2026",
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = emptyList(),
            engineVersion = 1,
            processedAtMs = 1_000L,
        )
        val dates = extractor.extract(doc).filter { it.type == EntityType.DATE_TIME }
        val amb = dates.first { it.normalizedValue == "2026-06-05" }
        val clear = dates.first { it.normalizedValue == "2026-12-22" }
        assertThat(amb.confidence).isEqualTo(ConfidenceLevel.MEDIUM)
        assertThat(clear.confidence).isEqualTo(ConfidenceLevel.HIGH)

        val resolvedAmb = IndianMultilingualNormalizer.disambiguateSlashDate(5, 6, 2026)
        assertThat(resolvedAmb?.isAmbiguous).isTrue()
        val resolvedUnamb = IndianMultilingualNormalizer.disambiguateSlashDate(22, 12, 2026)
        assertThat(resolvedUnamb?.isAmbiguous).isFalse()
    }

    @Test
    fun `transliteration and bilingual expansion connect English, Devanagari, Bengali, and Romanized terms`() {
        val fts = IndianMultilingualNormalizer.buildFtsAugmentedText("परीक्षा शुल्क ₹५००")
        assertThat(fts).contains("pariksha")
        assertThat(fts).contains("exam")
        assertThat(fts).contains("500")

        val expandedQuery = IndianMultilingualNormalizer.expandSearchTokens("exam fee 500 taka")
        assertThat(expandedQuery).containsAtLeast("exam", "পরীক্ষা", "परीक्षा", "pariksha", "500", "টাকা", "payment")
    }
}
