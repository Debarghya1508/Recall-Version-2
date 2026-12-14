package com.recall.app.core.retrieval

import com.recall.app.core.model.SmartCategory
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Deterministic natural-language query parser extracting exact identifiers, monetary constraints,
 * relative/named temporal ranges, category hints, and sanitized SQLite FTS4 expressions.
 */
object QueryParser {

    private val whitespaceRegex = Regex("""\s+""")
    private val upiOrEmailRegex = Regex("""\b[A-Za-z0-9._-]+@[A-Za-z0-9.-]+\b""")
    private val longDigitIdRegex = Regex("""\b\d{8,22}\b""")
    private val pnrRegex = Regex("""\bpnr\s*[:#-]?\s*([A-Z0-9]{6,10})\b""", RegexOption.IGNORE_CASE)
    private val alnumCodeRegex = Regex("""\b(?=[A-Za-z0-9_-]*\d)(?=[A-Za-z0-9_-]*[A-Za-z])[A-Za-z0-9_-]{5,24}\b""")

    private val rangeAmountRegex = Regex(
        """\bbetween\s+(?:₹|rs\.?|inr|\$)?\s*(\d[\d,]*(?:\.\d{1,2})?)""" +
            """\s+and\s+(?:₹|rs\.?|inr|\$)?\s*(\d[\d,]*(?:\.\d{1,2})?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val underAmountRegex = Regex(
        """\b(?:under|below|less\s+than|<)\s+(?:₹|rs\.?|inr|\$)?\s*(\d[\d,]*(?:\.\d{1,2})?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val overAmountRegex = Regex(
        """\b(?:above|over|more\s+than|greater\s+than|>)\s+(?:₹|rs\.?|inr|\$)?\s*(\d[\d,]*(?:\.\d{1,2})?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val prefixCurrencyAmountRegex = Regex(
        """(₹|\$|€)\s*(\d[\d,]*(?:\.\d{1,2})?)|\b(rs\.?|inr|usd|eur)\s*(\d[\d,]*(?:\.\d{1,2})?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val suffixCurrencyAmountRegex = Regex(
        """\b(\d[\d,]*(?:\.\d{1,2})?)\s*(rupees|rupee|rs\.?|inr|dollars|dollar|usd)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val yearRegex = Regex("""\b(20\d{2})\b""")
    private const val MONTH_ALT =
        "january|jan|february|feb|march|mar|april|apr|may|june|jun|" +
            "july|jul|august|aug|september|sep|sept|october|oct|november|nov|december|dec"
    private val dayMonthRegex = Regex(
        """\b(\d{1,2})(?:st|nd|rd|th)?\s+($MONTH_ALT)\b|\b($MONTH_ALT)\s+(\d{1,2})(?:st|nd|rd|th)?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val monthOnlyRegex = Regex("""\b($MONTH_ALT)\b""", RegexOption.IGNORE_CASE)

    private val stopWords = setOf(
        "a", "an", "and", "are", "at", "by", "did", "do", "for", "from", "how",
        "i", "in", "is", "it", "last", "me", "much", "my", "of", "on", "or",
        "paid", "pay", "saved", "show", "that", "the", "this", "to", "was",
        "what", "when", "where", "which", "with", "under", "below", "above",
        "over", "between", "less", "more", "than", "rupees", "rupee", "rs", "inr",
        "dollars", "dollar", "usd", "screenshot", "screenshots", "find",
    )

    private val visualColorWords = setOf(
        "red", "blue", "green", "yellow", "black", "white", "pink", "purple",
        "orange", "brown", "grey", "gray", "dark", "light", "photo", "picture", "wearing",
    )

    private val visualSceneWords = setOf(
        "background", "warning", "error", "alert", "mountain", "mountains", "lake",
        "river", "sky", "tree", "beach", "sunset", "shirt", "shoe", "shoes", "car",
        "flower", "portrait", "selfie", "qr", "barcode",
    )

    fun parse(rawQuery: String, nowEpochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): ParsedQueryFacets {
        val trimmed = rawQuery.trim()
        val normalized = trimmed.lowercase(Locale.ROOT).replace(whitespaceRegex, " ").trim()
        if (normalized.isEmpty()) {
            return ParsedQueryFacets(
                rawQuery = rawQuery,
                normalizedQuery = "",
                lexicalTerms = emptyList(),
                ftsMatchQuery = "",
            )
        }

        val exactIds = extractExactIdentifiers(trimmed)
        val amount = extractAmountConstraint(normalized)
        val temporal = extractTemporalConstraint(normalized, nowEpochMs, zoneId)
        val categoryHints = extractCategoryHints(normalized)
        val lexicalTerms = extractLexicalTerms(normalized, exactIds, amount)
        val ftsQuery = buildFtsQuery(lexicalTerms, exactIds)
        val visualAttributes = lexicalTerms
            .filter { it in visualColorWords || it in visualSceneWords }
            .toSet()
        val visualHint = visualAttributes.isNotEmpty()

        return ParsedQueryFacets(
            rawQuery = rawQuery,
            normalizedQuery = normalized,
            lexicalTerms = lexicalTerms,
            ftsMatchQuery = ftsQuery,
            exactIdentifiers = exactIds,
            amountConstraint = amount,
            temporalConstraint = temporal,
            categoryHints = categoryHints,
            isVisualAppearanceHint = visualHint,
            visualAttributeTerms = visualAttributes,
        )
    }

    private fun extractExactIdentifiers(raw: String): List<String> {
        val found = LinkedHashSet<String>()
        upiOrEmailRegex.findAll(raw).forEach { found.add(it.value.lowercase(Locale.ROOT)) }
        pnrRegex.findAll(raw).forEach { match ->
            found.add(match.groupValues[1].uppercase(Locale.ROOT))
        }
        longDigitIdRegex.findAll(raw).forEach { found.add(it.value) }
        alnumCodeRegex.findAll(raw).forEach { match ->
            val token = match.value
            val looksLikeOrdinals = token.matches(Regex("""^\d+(?:st|nd|rd|th)$""", RegexOption.IGNORE_CASE))
            if (!looksLikeOrdinals) {
                found.add(token.uppercase(Locale.ROOT))
            }
        }
        return found.toList()
    }

    private val amountExtractors: List<(String) -> AmountConstraint?> = listOf(
        { q ->
            rangeAmountRegex.find(q)?.let { m ->
                val low = m.groupValues[1].replace(",", "").toDoubleOrNull()
                val high = m.groupValues[2].replace(",", "").toDoubleOrNull()
                if (low != null && high != null) {
                    AmountConstraint(min = minOf(low, high), max = maxOf(low, high), currency = detectCurrency(q))
                } else {
                    null
                }
            }
        },
        { q ->
            underAmountRegex.find(q)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()?.let { maxVal ->
                AmountConstraint(max = maxVal, currency = detectCurrency(q))
            }
        },
        { q ->
            overAmountRegex.find(q)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()?.let { minVal ->
                AmountConstraint(min = minVal, currency = detectCurrency(q))
            }
        },
        { q ->
            prefixCurrencyAmountRegex.find(q)?.let { m ->
                val num = m.groupValues[2].ifBlank { m.groupValues[4] }.replace(",", "").toDoubleOrNull()
                val sym = m.groupValues[1].ifBlank { m.groupValues[3] }.lowercase(Locale.ROOT).trimEnd('.')
                val currency = currencyByToken[sym] ?: sym.uppercase(Locale.ROOT)
                num?.let { AmountConstraint(exact = it, currency = currency) }
            }
        },
        { q ->
            suffixCurrencyAmountRegex.find(q)?.let { m ->
                val num = m.groupValues[1].replace(",", "").toDoubleOrNull()
                val unit = m.groupValues[2].lowercase(Locale.ROOT).trimEnd('.')
                val currency = currencyByToken[unit] ?: unit.uppercase(Locale.ROOT)
                num?.let { AmountConstraint(exact = it, currency = currency) }
            }
        },
    )

    private fun extractAmountConstraint(normalized: String): AmountConstraint? =
        amountExtractors.firstNotNullOfOrNull { extractor -> extractor(normalized) }

    private fun extractTemporalConstraint(normalized: String, nowEpochMs: Long, zoneId: ZoneId): TemporalConstraint? {
        val target = detectDateTarget(normalized)
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val endOfToday = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L

        return when {
            normalized.contains("today") -> TemporalConstraint(
                startEpochMs = today.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                endEpochMs = endOfToday,
                target = target,
                label = "Today",
            )
            normalized.contains("yesterday") -> {
                val y = today.minusDays(1)
                TemporalConstraint(
                    startEpochMs = y.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    endEpochMs = today.atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L,
                    target = target,
                    label = "Yesterday",
                )
            }
            normalized.contains("this week") -> {
                val startOfWeek = today.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                TemporalConstraint(
                    startEpochMs = startOfWeek.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    endEpochMs = endOfToday,
                    target = target,
                    label = "This week",
                )
            }
            normalized.contains("last week") || normalized.contains("past 7 days") -> {
                val start = today.minusDays(14)
                TemporalConstraint(
                    startEpochMs = start.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    endEpochMs = endOfToday,
                    target = target,
                    label = "Last week",
                )
            }
            normalized.contains("this month") -> {
                val ym = YearMonth.from(today)
                TemporalConstraint(
                    startEpochMs = ym.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    endEpochMs = ym.atEndOfMonth().plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L,
                    target = target,
                    label = "This month",
                    monthNumber = ym.monthValue,
                    year = ym.year,
                )
            }
            normalized.contains("last month") -> {
                val ym = YearMonth.from(today).minusMonths(1)
                TemporalConstraint(
                    startEpochMs = ym.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    endEpochMs = ym.atEndOfMonth().plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L,
                    target = target,
                    label = "Last month",
                    monthNumber = ym.monthValue,
                    year = ym.year,
                )
            }
            normalized.contains("last 30 days") || normalized.contains("past 30 days") -> TemporalConstraint(
                startEpochMs = today.minusDays(30).atStartOfDay(zoneId).toInstant().toEpochMilli(),
                endEpochMs = endOfToday,
                target = target,
                label = "Last 30 days",
            )
            else -> extractNamedDateConstraint(normalized, today, zoneId, target)
        }
    }

    private fun extractNamedDateConstraint(
        normalized: String,
        today: LocalDate,
        zoneId: ZoneId,
        target: DateTarget,
    ): TemporalConstraint? {
        val explicitYear = yearRegex.find(normalized)?.groupValues?.get(1)?.toIntOrNull()
        val dayMatch = dayMonthRegex.find(normalized)
        val monthMatch = monthOnlyRegex.find(normalized)
        var resolved: TemporalConstraint? = null

        if (dayMatch != null) {
            val day = dayMatch.groupValues[1].ifBlank { dayMatch.groupValues[4] }.toIntOrNull()
            val month = monthsByName[dayMatch.groupValues[2].ifBlank { dayMatch.groupValues[3] }.lowercase(Locale.ROOT)]
            if (day != null && month != null && day in 1..month.maxLength()) {
                val yr = explicitYear ?: today.year
                runCatching { LocalDate.of(yr, month, day) }.getOrNull()?.let { date ->
                    resolved = TemporalConstraint(
                        startEpochMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                        endEpochMs = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L,
                        target = target,
                        label = "${month.name.take(3)} $day",
                        monthNumber = month.value,
                        dayOfMonth = day,
                        year = yr,
                    )
                }
            }
        } else if (monthMatch != null) {
            val month = monthsByName[monthMatch.groupValues[1].lowercase(Locale.ROOT)]
            if (month != null) {
                val ym = YearMonth.of(explicitYear ?: today.year, month)
                resolved = TemporalConstraint(
                    startEpochMs = ym.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    endEpochMs = ym.atEndOfMonth().plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L,
                    target = target,
                    label = month.name.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) },
                    monthNumber = month.value,
                    year = explicitYear,
                )
            }
        }
        return resolved
    }

    private fun detectDateTarget(normalized: String): DateTarget {
        val hasCaptureSignal = normalized.contains("captured") ||
            normalized.contains("taken ") ||
            normalized.contains("saved ")
        val hasContentSignal = normalized.contains("deadline") ||
            normalized.contains("due ") ||
            normalized.contains("expire") ||
            normalized.contains("trip") ||
            normalized.contains("booking") ||
            normalized.contains("event")
        return when {
            hasCaptureSignal && !hasContentSignal -> DateTarget.CAPTURE_DATE
            hasContentSignal && !hasCaptureSignal -> DateTarget.CONTENT_DATE
            else -> DateTarget.BOTH
        }
    }

    private fun extractCategoryHints(normalized: String): Set<SmartCategory> {
        val hints = LinkedHashSet<SmartCategory>()
        val tokens = normalized.split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotBlank() }.toSet()
        for ((category, keywords) in categoryKeywordMap) {
            if (tokens.any { it in keywords }) {
                hints.add(category)
            }
        }
        return hints
    }

    private fun extractLexicalTerms(
        normalized: String,
        exactIds: List<String>,
        amount: AmountConstraint?,
    ): List<String> {
        val terms = LinkedHashSet<String>()
        normalized
            .split(Regex("""[^\p{L}\p{N}]+"""))
            .map { it.trim() }
            .filter { it.length >= 2 && it !in stopWords }
            .forEach { terms.add(it) }

        exactIds.forEach { id ->
            id.split(Regex("""[^\p{L}\p{N}]+"""))
                .filter { it.length >= 2 }
                .forEach { terms.add(it.lowercase(Locale.ROOT)) }
        }
        amount?.exact?.let { exact ->
            val intPart = exact.toLong()
            if (exact == intPart.toDouble()) {
                terms.add(intPart.toString())
            }
        }
        return terms.toList()
    }

    private fun buildFtsQuery(lexicalTerms: List<String>, exactIds: List<String>): String {
        val ftsTokens = LinkedHashSet<String>()
        exactIds.forEach { id ->
            id.split(Regex("""[^\p{L}\p{N}]+"""))
                .map { it.lowercase(Locale.ROOT) }
                .filter { it.length >= 2 }
                .forEach { ftsTokens.add(it) }
        }
        lexicalTerms.forEach { token ->
            if (token.length >= 3 && token.all { it.isLetterOrDigit() }) {
                ftsTokens.add("$token*")
            } else if (token.length >= 2) {
                ftsTokens.add(token)
            }
        }
        return ftsTokens.take(16).joinToString(" OR ")
    }

    private fun detectCurrency(normalized: String): String? = when {
        normalized.contains("₹") ||
            normalized.contains("rupee") ||
            normalized.contains("inr") ||
            Regex("""\brs\.?\b""").containsMatchIn(normalized) -> "INR"
        normalized.contains("$") || normalized.contains("dollar") || normalized.contains("usd") -> "USD"
        normalized.contains("€") || normalized.contains("eur") -> "EUR"
        else -> null
    }

    private val currencyByToken = mapOf(
        "₹" to "INR",
        "rs" to "INR",
        "inr" to "INR",
        "rupee" to "INR",
        "rupees" to "INR",
        "$" to "USD",
        "usd" to "USD",
        "dollar" to "USD",
        "dollars" to "USD",
        "€" to "EUR",
        "eur" to "EUR",
    )

    private val monthsByName = mapOf(
        "january" to Month.JANUARY, "jan" to Month.JANUARY,
        "february" to Month.FEBRUARY, "feb" to Month.FEBRUARY,
        "march" to Month.MARCH, "mar" to Month.MARCH,
        "april" to Month.APRIL, "apr" to Month.APRIL,
        "may" to Month.MAY,
        "june" to Month.JUNE, "jun" to Month.JUNE,
        "july" to Month.JULY, "jul" to Month.JULY,
        "august" to Month.AUGUST, "aug" to Month.AUGUST,
        "september" to Month.SEPTEMBER, "sep" to Month.SEPTEMBER, "sept" to Month.SEPTEMBER,
        "october" to Month.OCTOBER, "oct" to Month.OCTOBER,
        "november" to Month.NOVEMBER, "nov" to Month.NOVEMBER,
        "december" to Month.DECEMBER, "dec" to Month.DECEMBER,
    )

    private val categoryKeywordMap: Map<SmartCategory, Set<String>> = mapOf(
        SmartCategory.PAYMENTS_FINANCE to setOf(
            "upi", "payment", "receipt", "rupees", "inr", "bank", "gpay", "phonepe",
            "paytm", "utr", "invoice", "refund", "transaction", "paid",
        ),
        SmartCategory.TRAVEL to setOf(
            "train", "flight", "pnr", "ticket", "hotel", "boarding", "irctc",
            "trip", "itinerary", "booking", "indigo", "airport", "shimla",
        ),
        SmartCategory.CAREER_INTERNSHIPS to setOf(
            "internship",
            "job",
            "hiring",
            "resume",
            "interview",
            "career",
            "offer",
            "application",
        ),
        SmartCategory.PROGRAMMING_CODE to setOf(
            "code", "python", "kotlin", "java", "algorithm", "binary", "github", "bug", "sql",
        ),
        SmartCategory.FOOD_RECIPES to setOf(
            "recipe", "restaurant", "menu", "food", "dinner", "cafe", "ingredients", "zomato", "swiggy",
        ),
        SmartCategory.SHOPPING to setOf(
            "shirt", "shoes", "amazon", "flipkart", "myntra", "cart", "discount", "order", "tracking",
        ),
        SmartCategory.EDUCATION to setOf(
            "notes",
            "lecture",
            "syllabus",
            "exam",
            "course",
            "assignment",
            "study",
        ),
        SmartCategory.SENSITIVE_INFO to setOf(
            "aadhaar",
            "pan",
            "passport",
            "otp",
            "password",
            "pin",
            "cvv",
            "wifi",
        ),
    )
}
