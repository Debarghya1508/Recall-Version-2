package com.recall.app.core.ai

import java.io.InputStream
import java.text.Normalizer

/**
 * Pure Kotlin WordPiece tokenizer compatible with BERT / sentence-transformers/all-MiniLM-L6-v2 vocab.txt.
 */
class WordPieceTokenizer(private val vocab: Map<String, Int>, private val doLowerCase: Boolean = true) {
    private val padId: Int = vocab[TOKEN_PAD] ?: 0
    private val unkId: Int = vocab[TOKEN_UNK] ?: 100
    private val clsId: Int = vocab[TOKEN_CLS] ?: 101
    private val sepId: Int = vocab[TOKEN_SEP] ?: 102

    data class TokenizedSequence(
        val inputIds: IntArray,
        val attentionMask: IntArray,
        val tokenTypeIds: IntArray,
        val contentTokenCount: Int,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is TokenizedSequence) return false
            return contentTokenCount == other.contentTokenCount &&
                inputIds.contentEquals(other.inputIds) &&
                attentionMask.contentEquals(other.attentionMask) &&
                tokenTypeIds.contentEquals(other.tokenTypeIds)
        }

        override fun hashCode(): Int {
            var result = inputIds.contentHashCode()
            result = 31 * result + attentionMask.contentHashCode()
            result = 31 * result + tokenTypeIds.contentHashCode()
            result = 31 * result + contentTokenCount
            return result
        }
    }

    fun tokenizeContentIds(text: String): List<Int> {
        if (text.isBlank()) return emptyList()
        val basicTokens = basicTokenize(text)
        val output = ArrayList<Int>(basicTokens.size * 2)
        for (token in basicTokens) {
            output.addAll(wordPieceTokenize(token))
        }
        return output
    }

    fun encode(text: String, maxSeqLen: Int = DEFAULT_MAX_SEQ_LEN): TokenizedSequence {
        val ids = tokenizeContentIds(text)
        return packIds(ids, maxSeqLen)
    }

    fun packIds(contentIds: List<Int>, maxSeqLen: Int = DEFAULT_MAX_SEQ_LEN): TokenizedSequence {
        val maxContent = (maxSeqLen - 2).coerceAtLeast(0)
        val clipped = if (contentIds.size > maxContent) contentIds.subList(0, maxContent) else contentIds

        val inputIds = IntArray(maxSeqLen) { padId }
        val attentionMask = IntArray(maxSeqLen) { 0 }
        val tokenTypeIds = IntArray(maxSeqLen) { 0 }

        inputIds[0] = clsId
        attentionMask[0] = 1
        for (i in clipped.indices) {
            inputIds[i + 1] = clipped[i]
            attentionMask[i + 1] = 1
        }
        val sepIdx = clipped.size + 1
        if (sepIdx < maxSeqLen) {
            inputIds[sepIdx] = sepId
            attentionMask[sepIdx] = 1
        }

        return TokenizedSequence(
            inputIds = inputIds,
            attentionMask = attentionMask,
            tokenTypeIds = tokenTypeIds,
            contentTokenCount = clipped.size,
        )
    }

    private fun basicTokenize(raw: String): List<String> {
        val cleaned = cleanText(raw)
        val normalized = if (doLowerCase) stripAccentsForLatin(cleaned.lowercase()) else cleaned
        val tokens = mutableListOf<String>()
        val current = StringBuilder()

        for (ch in normalized) {
            when {
                ch.isWhitespace() -> {
                    if (current.isNotEmpty()) {
                        tokens.add(current.toString())
                        current.clear()
                    }
                }
                isPunctuation(ch) -> {
                    if (current.isNotEmpty()) {
                        tokens.add(current.toString())
                        current.clear()
                    }
                    tokens.add(ch.toString())
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) tokens.add(current.toString())
        return tokens
    }

    private fun wordPieceTokenize(word: String): List<Int> {
        if (word.length > MAX_INPUT_CHARS_PER_WORD) return listOf(unkId)
        val subTokens = mutableListOf<Int>()
        var start = 0
        while (start < word.length) {
            var end = word.length
            var curSubId: Int? = null
            while (start < end) {
                var substr = word.substring(start, end)
                if (start > 0) substr = "##$substr"
                val id = vocab[substr]
                if (id != null) {
                    curSubId = id
                    break
                }
                end--
            }
            if (curSubId == null) {
                return listOf(unkId)
            }
            subTokens.add(curSubId)
            start = end
        }
        return subTokens
    }

    private fun cleanText(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            val code = ch.code
            if (code == 0 || code == 0xFFFD || isControlChar(ch)) continue
            if (ch.isWhitespace()) sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }

    private fun stripAccentsForLatin(text: String): String {
        // Preserve Devanagari combining marks (\u0900-\u097F); strip Latin diacritics only.
        if (OcrTextNormalizer.containsDevanagari(text)) {
            return text
        }
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun isControlChar(ch: Char): Boolean {
        if (ch == '\t' || ch == '\n' || ch == '\r') return false
        val type = Character.getType(ch)
        return type == Character.CONTROL.toInt() || type == Character.FORMAT.toInt()
    }

    private fun isPunctuation(ch: Char): Boolean {
        val code = ch.code
        val asciiPunct = (code in 33..47) || (code in 58..64) || (code in 91..96) || (code in 123..126)
        if (asciiPunct) return true
        val type = Character.getType(ch)
        return type == Character.CONNECTOR_PUNCTUATION.toInt() ||
            type == Character.DASH_PUNCTUATION.toInt() ||
            type == Character.START_PUNCTUATION.toInt() ||
            type == Character.END_PUNCTUATION.toInt() ||
            type == Character.INITIAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.FINAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.OTHER_PUNCTUATION.toInt()
    }

    companion object {
        const val DEFAULT_MAX_SEQ_LEN = 256
        private const val MAX_INPUT_CHARS_PER_WORD = 100
        private const val TOKEN_PAD = "[PAD]"
        private const val TOKEN_UNK = "[UNK]"
        private const val TOKEN_CLS = "[CLS]"
        private const val TOKEN_SEP = "[SEP]"

        fun fromVocabStream(inputStream: InputStream): WordPieceTokenizer {
            val map = HashMap<String, Int>(32768)
            inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEachIndexed { idx, token ->
                    map[token] = idx
                }
            }
            return WordPieceTokenizer(vocab = map)
        }
    }
}
