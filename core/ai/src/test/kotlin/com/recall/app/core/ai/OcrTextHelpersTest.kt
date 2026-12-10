package com.recall.app.core.ai

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrScript
import kotlin.math.abs
import org.junit.Test

class OcrTextHelpersTest {

    @Test
    fun `normalize applies NFKC and collapses extra spaces and blank lines`() {
        val raw = "  Paid   ₹1,485\u00A0\u00A0to   IRCTC  \r\n\r\n\r\n  PNR:  4829104756  "
        val normalized = OcrTextNormalizer.normalize(raw)

        assertThat(normalized).isEqualTo("Paid ₹1,485 to IRCTC\n\nPNR: 4829104756")
        assertThat(OcrTextNormalizer.countWords(normalized)).isEqualTo(6)
    }

    @Test
    fun `containsDevanagari detects Hindi script accurately`() {
        assertThat(OcrTextNormalizer.containsDevanagari("यात्रा सूचना")).isTrue()
        assertThat(OcrTextNormalizer.containsDevanagari("Train 12005")).isFalse()
    }

    @Test
    fun `merge deduplicates overlapping Latin and Devanagari blocks preferring Devanagari`() {
        val box = NormalizedRect(0.1f, 0.1f, 0.8f, 0.25f)
        val latin = listOf(
            OcrBlock("l1", "s1", 0, "Garbled", box, OcrScript.LATIN),
        )
        val dev = listOf(
            OcrBlock("d1", "s1", 0, "यात्रा सूचना", box, OcrScript.DEVANAGARI),
            OcrBlock("d2", "s1", 1, "प्लेटफॉर्म 4", NormalizedRect(0.1f, 0.4f, 0.7f, 0.5f), OcrScript.DEVANAGARI),
        )

        val merged = OcrBlockMerger.merge(latin, dev)
        assertThat(merged).hasSize(2)
        assertThat(merged[0].text).isEqualTo("यात्रा सूचना")
        assertThat(merged[0].script).isEqualTo(OcrScript.DEVANAGARI)
        assertThat(merged[1].text).isEqualTo("प्लेटफॉर्म 4")
    }

    @Test
    fun `clampNormalizedRect handles out-of-bounds pixels safely`() {
        val rect = OcrBlockMerger.clampNormalizedRect(-10, 50, 1200, 1000, 1000, 1000)
        assertThat(rect.left).isEqualTo(0f)
        assertThat(abs(rect.top - 0.05f)).isLessThan(0.001f)
        assertThat(rect.right).isEqualTo(1f)
        assertThat(rect.bottom).isEqualTo(1f)
    }
}
