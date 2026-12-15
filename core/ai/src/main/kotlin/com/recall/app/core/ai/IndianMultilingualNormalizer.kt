package com.recall.app.core.ai

import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.OcrScript
import java.time.LocalDate
import java.time.Month
import java.util.Locale

/**
 * Result of disambiguating an Indian `dd/MM/yyyy` vs US `MM/dd/yyyy` slash/dash date.
 */
data class SlashDateResolution(
    val date: LocalDate,
    val isAmbiguous: Boolean,
    val confidence: ConfidenceLevel,
    val note: String,
)

/**
 * Offline multilingual normalizer for Indian scripts (Latin, Devanagari, Bengali), regional digits,
 * Romanized Hindi/Bengali transliteration bridges, lakh/crore multipliers, and date disambiguation.
 */
object IndianMultilingualNormalizer {

    private val whitespaceSplit = Regex("""[\s,;:()\[\]{}|/]+""")

    private val regionalMonths: Map<String, Month> = mapOf(
        "जनवरी" to Month.JANUARY, "januari" to Month.JANUARY, "জানুয়ারি" to Month.JANUARY,
        "জানুয়ারী" to Month.JANUARY,
        "फरवरी" to Month.FEBRUARY, "फ़रवरी" to Month.FEBRUARY, "ফেব্রুয়ারি" to Month.FEBRUARY,
        "ফেব্রুয়ারী" to Month.FEBRUARY,
        "मार्च" to Month.MARCH, "মার্চ" to Month.MARCH,
        "अप्रैल" to Month.APRIL, "এপ্রিল" to Month.APRIL,
        "मई" to Month.MAY, "মে" to Month.MAY,
        "जून" to Month.JUNE, "জুন" to Month.JUNE,
        "जुलाई" to Month.JULY, "জুলাই" to Month.JULY,
        "अगस्त" to Month.AUGUST, "agast" to Month.AUGUST, "আগস্ট" to Month.AUGUST, "আগষ্ট" to Month.AUGUST,
        "सितंबर" to Month.SEPTEMBER, "सितम्बर" to Month.SEPTEMBER, "সেপ্টেম্বর" to Month.SEPTEMBER,
        "अक्टूबर" to Month.OCTOBER, "अक्तूबर" to Month.OCTOBER, "অক্টোবর" to Month.OCTOBER,
        "नवंबर" to Month.NOVEMBER, "नवम्बर" to Month.NOVEMBER, "নভেম্বর" to Month.NOVEMBER,
        "दिसंबर" to Month.DECEMBER, "दिसम्बर" to Month.DECEMBER, "disambar" to Month.DECEMBER,
        "ডিসেম্বর" to Month.DECEMBER,
    )

    fun detectScripts(text: String): Set<OcrScript> {
        val scripts = LinkedHashSet<OcrScript>()
        for (ch in text) {
            when {
                ch in '\u0900'..'\u097F' -> scripts.add(OcrScript.DEVANAGARI)
                ch in '\u0980'..'\u09FF' -> scripts.add(OcrScript.BENGALI)
                ch in 'A'..'Z' || ch in 'a'..'z' -> scripts.add(OcrScript.LATIN)
            }
        }
        return scripts
    }

    fun normalizeRegionalDigits(text: String): String {
        if (text.none { it in '\u0966'..'\u096F' || it in '\u09E6'..'\u09EF' }) return text
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                in '\u0966'..'\u096F' -> sb.append(('0'.code + (ch.code - 0x0966)).toChar())
                in '\u09E6'..'\u09EF' -> sb.append(('0'.code + (ch.code - 0x09E6)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun transliterateIndicToRoman(text: String): String = normalizeRegionalDigits(text)
        .split(whitespaceSplit)
        .filter { it.isNotBlank() }
        .map { token -> MultilingualTranslationTable.transliterateToken(token) ?: token }
        .joinToString(" ")

    fun expandSearchTokens(rawText: String, maxExtraTokens: Int = 24): List<String> {
        val asciiDigits = normalizeRegionalDigits(rawText)
        val rawTokens = asciiDigits.split(whitespaceSplit)
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.length >= 2 }

        val expanded = LinkedHashSet<String>()
        val maxSize = rawTokens.size + maxExtraTokens
        for (tok in rawTokens) {
            expanded.add(tok)
            appendEquivalents(tok, maxSize, expanded)
            MultilingualTranslationTable.transliterateToken(tok)?.let { translit ->
                expanded.add(translit)
                appendEquivalents(translit, maxSize, expanded)
            }
        }
        return expanded.toList()
    }

    private fun appendEquivalents(token: String, maxSize: Int, out: LinkedHashSet<String>) {
        MultilingualTranslationTable.lookupEquivalents(token).forEach { eq ->
            if (out.size < maxSize) out.add(eq)
        }
    }

    fun buildFtsAugmentedText(normalizedText: String): String {
        val scripts = detectScripts(normalizedText)
        val hasIndicOrRegionalDigits = OcrScript.DEVANAGARI in scripts ||
            OcrScript.BENGALI in scripts ||
            normalizedText.any { it in '\u0966'..'\u096F' || it in '\u09E6'..'\u09EF' }
        if (!hasIndicOrRegionalDigits) return normalizedText
        val extra = expandSearchTokens(normalizedText, maxExtraTokens = 32)
            .filter { token -> token.any { it.code < 128 } }
            .distinct()
        return if (extra.isEmpty()) normalizedText else "$normalizedText\n${extra.joinToString(" ")}"
    }

    fun parseScaledIndianNumber(rawDigits: String, unitToken: String?): Double? {
        val clean = normalizeRegionalDigits(rawDigits).replace(",", "").toDoubleOrNull() ?: return null
        val mult = indianUnitMultiplier(unitToken)
        return clean * mult
    }

    fun indianUnitMultiplier(unitToken: String?): Double = when (unitToken?.trim()?.lowercase(Locale.ROOT)) {
        "k", "hazaar", "hajar", "thousand", "हज़ार", "हजार", "হাজার" -> 1_000.0
        "l", "lac", "lacs", "lakh", "lakhs", "लाख", "লক্ষ", "লাখ" -> 100_000.0
        "cr", "crore", "crores", "करोड़", "কোটি" -> 10_000_000.0
        else -> 1.0
    }

    fun parseRegionalMonth(token: String): Month? = regionalMonths[token.trim().lowercase(Locale.ROOT)]

    fun disambiguateSlashDate(part1: Int, part2: Int, year: Int): SlashDateResolution? = when {
        part1 > 12 -> runCatching { LocalDate.of(year, part2, part1) }.getOrNull()?.let {
            SlashDateResolution(it, isAmbiguous = false, ConfidenceLevel.HIGH, "dd/MM/yyyy")
        }
        part2 > 12 -> runCatching { LocalDate.of(year, part1, part2) }.getOrNull()?.let {
            SlashDateResolution(it, isAmbiguous = false, ConfidenceLevel.HIGH, "MM/dd/yyyy")
        }
        else -> runCatching { LocalDate.of(year, part2, part1) }.getOrNull()?.let {
            SlashDateResolution(
                date = it,
                isAmbiguous = true,
                confidence = ConfidenceLevel.MEDIUM,
                note = "Defaulted dd/MM/yyyy (also valid MM/dd/yyyy)",
            )
        }
    }
}
