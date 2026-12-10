package com.recall.app.core.ai

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

class WordPieceTokenizerTest {

    private fun loadBundledTokenizer(): WordPieceTokenizer {
        val candidates = listOf(
            File("src/main/assets/models/vocab.txt"),
            File("core/ai/src/main/assets/models/vocab.txt"),
        )
        val vocabFile = candidates.firstOrNull { it.exists() }
            ?: error("vocab.txt not found in expected asset paths")
        return vocabFile.inputStream().use(WordPieceTokenizer::fromVocabStream)
    }

    @Test
    fun `encode wraps tokens with CLS and SEP and pads to seqLen`() {
        val tokenizer = loadBundledTokenizer()
        val encoded = tokenizer.encode("Train ticket to Delhi", maxSeqLen = 16)

        assertThat(encoded.inputIds).hasLength(16)
        assertThat(encoded.attentionMask).hasLength(16)
        assertThat(encoded.tokenTypeIds).hasLength(16)

        // [CLS] = 101, [SEP] = 102, [PAD] = 0
        assertThat(encoded.inputIds.first()).isEqualTo(101)
        assertThat(encoded.inputIds[encoded.contentTokenCount + 1]).isEqualTo(102)
        assertThat(encoded.inputIds.last()).isEqualTo(0)
        assertThat(encoded.attentionMask.take(encoded.contentTokenCount + 2)).containsExactly(
            *Array(encoded.contentTokenCount + 2) { 1 },
        )
        assertThat(encoded.attentionMask.drop(encoded.contentTokenCount + 2)).containsExactly(
            *Array(16 - encoded.contentTokenCount - 2) { 0 },
        )
    }

    @Test
    fun `encode splits rare subwords using WordPiece prefix`() {
        val tokenizer = loadBundledTokenizer()
        val contentIds = tokenizer.tokenizeContentIds("hyperparameterized")
        assertThat(contentIds.size).isGreaterThan(1)
        assertThat(contentIds).doesNotContain(0)
    }

    @Test
    fun `encode strips accents on Latin text and preserves Devanagari without crashing`() {
        val tokenizer = loadBundledTokenizer()
        val accented = tokenizer.tokenizeContentIds("Café receipt")
        val plain = tokenizer.tokenizeContentIds("cafe receipt")
        assertThat(accented).isEqualTo(plain)

        val bilingual = tokenizer.encode("UPI भुगतान 500 रुपये", maxSeqLen = 32)
        assertThat(bilingual.inputIds.first()).isEqualTo(101)
        assertThat(bilingual.contentTokenCount).isGreaterThan(0)
    }

    @Test
    fun `encode truncates long sequence cleanly preserving trailing SEP`() {
        val tokenizer = loadBundledTokenizer()
        val longText = (1..200).joinToString(" ") { "payment" }
        val encoded = tokenizer.encode(longText, maxSeqLen = 32)

        assertThat(encoded.contentTokenCount).isEqualTo(30)
        assertThat(encoded.inputIds[0]).isEqualTo(101)
        assertThat(encoded.inputIds[31]).isEqualTo(102)
    }
}
