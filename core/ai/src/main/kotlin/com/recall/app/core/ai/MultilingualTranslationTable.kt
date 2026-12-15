package com.recall.app.core.ai

import java.util.Locale

/**
 * Pure phonetic transliteration tables (Devanagari & Bengali -> ASCII/Romanized) and bidirectional
 * bilingual domain concept equivalents across English, Hindi/Hinglish, and Bengali/Banglish.
 */
internal object MultilingualTranslationTable {

    private val devaConsonants = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "n",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "ny",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "sh",
        'ष' to "sh", 'स' to "s", 'ह' to "h",
        '\u0958' to "q", '\u0959' to "kh", '\u095A' to "g", '\u095B' to "z",
        '\u095C' to "r", '\u095D' to "rh", '\u095E' to "f",
    )

    private val devaIndepVowels = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo",
        'ऋ' to "ri", 'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au",
    )

    private val devaMatras = mapOf(
        'ा' to "a", 'ि' to "i", 'ी' to "i", 'ु' to "u", 'ू' to "u",
        'ृ' to "ri", 'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au",
        'ं' to "n", 'ँ' to "n", 'ः' to "h",
    )

    private val bengConsonants = mapOf(
        'ক' to "k", 'খ' to "kh", 'গ' to "g", 'ঘ' to "gh", 'ঙ' to "ng",
        'চ' to "ch", 'ছ' to "chh", 'জ' to "j", 'ঝ' to "jh", 'ঞ' to "ny",
        'ট' to "t", 'ঠ' to "th", 'ড' to "d", 'ঢ' to "dh", 'ণ' to "n",
        'ত' to "t", 'থ' to "th", 'দ' to "d", 'ধ' to "dh", 'ন' to "n",
        'প' to "p", 'ফ' to "ph", 'ব' to "b", 'ভ' to "bh", 'ম' to "m",
        'য' to "j", 'র' to "r", 'ল' to "l", 'শ' to "sh", 'ষ' to "sh",
        'স' to "s", 'হ' to "h", '\u09DC' to "r", '\u09DD' to "rh", '\u09DF' to "y", 'ৎ' to "t",
    )

    private val bengIndepVowels = mapOf(
        'অ' to "o", 'আ' to "a", 'ই' to "i", 'ঈ' to "i", 'উ' to "u",
        'ঊ' to "u", 'ঋ' to "ri", 'এ' to "e", 'ঐ' to "oi", 'ও' to "o", 'ঔ' to "ou",
    )

    private val bengMatras = mapOf(
        'া' to "a", 'ি' to "i", 'ী' to "i", 'ু' to "u", 'ূ' to "u",
        'ৃ' to "ri", 'ে' to "e", 'ৈ' to "oi", 'ো' to "o", 'ৌ' to "ou",
        'ং' to "ng", 'ঁ' to "n", 'ঃ' to "h",
    )

    private val synonymGroups: List<Set<String>> = listOf(
        setOf("exam", "examination", "परीक्षा", "परिक्षा", "পরীক্ষা", "pariksha", "poriksha"),
        setOf("receipt", "bill", "रसीद", "बिल", "রসিদ", "বিল", "rasid", "rashid", "hishab"),
        setOf("train", "rail", "railway", "ट्रेन", "रेल", "ट्रেন", "রেল", "gadi", "irctc"),
        setOf("ticket", "tickets", "टिकट", "টিকিট", "tikat"),
        setOf("payment", "paid", "भुगतान", "পেমেন্ট", "bhugtan", "rupaye", "rupees", "taka", "টাকা", "रुपये"),
        setOf("deadline", "due", "अंतिम", "तिथि", "তারিখ", "tarikh", "shesh", "aakhri"),
        setOf("hospital", "clinic", "medicine", "अस्पताल", "दवा", "হাসপাতাল", "ওষুধ", "dawai", "osudh"),
        setOf("scholarship", "stipend", "छात्रवृत्ति", "বৃত্তি", "chhatravritti", "britti"),
        setOf("fee", "fees", "tuition", "शुल्क", "फीस", "ফি", "বেতন", "shulk"),
        setOf("salary", "payroll", "वेतन", "তনখা", "vetan", "beton"),
        setOf("bank", "account", "बैंक", "खाता", "ব্যাংক", "khata"),
        setOf("invoice", "challan", "चालान", "চালান"),
    )

    private val tokenToEquivalents: Map<String, Set<String>> by lazy {
        val index = HashMap<String, MutableSet<String>>()
        synonymGroups.forEach { group ->
            group.forEach { term ->
                val set = index.getOrPut(term) { LinkedHashSet() }
                group.forEach { peer ->
                    if (peer != term) set.add(peer)
                }
            }
        }
        index
    }

    fun lookupEquivalents(tokenLower: String): Set<String> = tokenToEquivalents[tokenLower].orEmpty()

    fun transliterateToken(token: String): String? {
        if (token.none { isIndicChar(it) }) return null
        val sb = StringBuilder(token.length * 2)
        var i = 0
        while (i < token.length) {
            val ch = token[i]
            val next = token.getOrNull(i + 1)
            val appended = appendIndicUnit(ch, next, sb)
            if (appended > 0) {
                i += appended
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString().lowercase(Locale.ROOT).takeIf { it.isNotBlank() && it != token }
    }

    private fun appendIndicUnit(ch: Char, next: Char?, sb: StringBuilder): Int {
        val cons = devaConsonants[ch] ?: bengConsonants[ch]
        if (cons != null) {
            sb.append(cons)
            val isHalant = next == '\u094D' || next == '\u09CD'
            if (shouldAppendInherentVowel(next, isHalant)) sb.append('a')
            return if (isHalant) 2 else 1
        }
        val vowel = resolveVowelOrMatra(ch)
        if (vowel != null) {
            sb.append(vowel)
            return 1
        }
        return 0
    }

    private fun shouldAppendInherentVowel(next: Char?, isHalant: Boolean): Boolean {
        if (next == null || isHalant || !isIndicChar(next)) return false
        return next !in devaMatras && next !in bengMatras
    }

    private fun resolveVowelOrMatra(ch: Char): String? =
        devaIndepVowels[ch] ?: bengIndepVowels[ch] ?: devaMatras[ch] ?: bengMatras[ch]

    private fun isIndicChar(ch: Char): Boolean = ch in '\u0900'..'\u097F' || ch in '\u0980'..'\u09FF'
}
