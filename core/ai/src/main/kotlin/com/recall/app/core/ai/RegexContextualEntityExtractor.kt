package com.recall.app.core.ai

import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrDocument
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Deterministic + context-aware extractor covering all 11 [EntityType] categories
 * with OCR bounding-box provenance and calibrated confidence tiers.
 */
@Singleton
class RegexContextualEntityExtractor @Inject constructor() : EntityExtractor {

    override fun extract(ocrDocument: OcrDocument): List<ExtractedEntity> {
        val units = if (ocrDocument.blocks.isNotEmpty()) {
            ocrDocument.blocks.map { ExtractionUnit(text = it.text, blockId = it.id, bounds = it.bounds) }
        } else {
            val text = ocrDocument.normalizedText.ifBlank { ocrDocument.rawText }
            if (text.isBlank()) emptyList() else listOf(ExtractionUnit(text = text, blockId = null, bounds = null))
        }
        if (units.isEmpty()) return emptyList()

        val collected = ArrayList<ExtractedEntity>()
        for (unit in units) {
            extractFromUnit(ocrDocument.screenshotId, unit, collected)
        }
        return deduplicateEntities(collected)
    }

    private fun extractFromUnit(screenshotId: String, unit: ExtractionUnit, out: MutableList<ExtractedEntity>) {
        val lineItems = unit.text.lines()
        for (rawLine in lineItems) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            ContactUrlExtractor.extract(screenshotId, line, unit.blockId, unit.bounds, out)
            IdentifierAmountExtractor.extract(screenshotId, line, unit.blockId, unit.bounds, out)
            DateDeadlineExtractor.extract(screenshotId, line, unit.blockId, unit.bounds, out)
            OrgNameExtractor.extract(screenshotId, line, unit.blockId, unit.bounds, out)
        }
    }

    private fun deduplicateEntities(entities: List<ExtractedEntity>): List<ExtractedEntity> {
        val bestByKey = LinkedHashMap<Pair<EntityType, String>, ExtractedEntity>()
        for (entity in entities) {
            val key = entity.type to entity.normalizedValue
            val existing = bestByKey[key]
            if (existing == null || scorePriority(entity) > scorePriority(existing)) {
                bestByKey[key] = entity
            }
        }
        return bestByKey.values.sortedWith(
            compareByDescending<ExtractedEntity> { confidenceRank(it.confidence) }
                .thenBy { it.type.ordinal },
        )
    }

    private fun scorePriority(entity: ExtractedEntity): Int {
        val boxBonus = if (entity.bounds != null) 10 else 0
        return confidenceRank(entity.confidence) * 100 + boxBonus
    }

    private fun confidenceRank(level: ConfidenceLevel): Int = when (level) {
        ConfidenceLevel.HIGH -> 3
        ConfidenceLevel.MEDIUM -> 2
        ConfidenceLevel.LOW -> 1
    }

    private data class ExtractionUnit(val text: String, val blockId: String?, val bounds: NormalizedRect?)
}

internal object EntityIdFactory {
    fun make(screenshotId: String, type: EntityType, normalizedValue: String, blockId: String?): String {
        val input = "$screenshotId|${type.name}|$normalizedValue|${blockId.orEmpty()}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        return "ent_$hex"
    }
}

private object ContactUrlExtractor {
    private val emailRegex = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")
    private val upiRegex = Regex("""\b[A-Za-z0-9._-]{2,}@([A-Za-z0-9]{2,})\b""")
    private val urlRegex = Regex(
        """\b(?:https?://[^\s<>"]+|(?:www\.)[A-Za-z0-9.-]+\.[A-Za-z]{2,}(?:/[^\s<>"]*)?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val phoneRegex = Regex("""(?<!\d)(?:\+91[\s-]?)?([6-9]\d{9}|\+\d{1,3}[\s-]?\d[\d\s-]{7,12}\d)(?!\d)""")
    private val phoneContextRegex = Regex(
        """\b(?:call|mob|mobile|tel|phone|contact|helpline|support|\+91)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val pnrContextRegex = Regex("""\b(?:pnr|irctc|utr|ref|txn|order)\b""", RegexOption.IGNORE_CASE)

    private val knownUpiHandles = setOf(
        "okicici", "okaxis", "okhdfcbank", "oksbi", "ybl", "ibl", "axl",
        "paytm", "upi", "icici", "sbi", "hdfcbank", "fam", "apl", "rapl",
        "slice", "jupiteraxis", "barodampay", "kotak", "indus", "pnb", "abfspay",
    )

    fun extract(
        screenshotId: String,
        line: String,
        blockId: String?,
        bounds: NormalizedRect?,
        out: MutableList<ExtractedEntity>,
    ) {
        val emails = emailRegex.findAll(line).map { it.value }.toList()
        val emailSpans = emailRegex.findAll(line).map { it.range }.toList()
        for (email in emails) {
            val norm = email.lowercase(Locale.ROOT)
            out.add(
                ExtractedEntity(
                    id = EntityIdFactory.make(screenshotId, EntityType.EMAIL, norm, blockId),
                    screenshotId = screenshotId,
                    blockId = blockId,
                    type = EntityType.EMAIL,
                    rawValue = email,
                    normalizedValue = norm,
                    confidence = ConfidenceLevel.HIGH,
                    bounds = bounds,
                ),
            )
        }

        upiRegex.findAll(line).forEach { match ->
            val overlapsEmail = emailSpans.any { span -> match.range.first in span || match.range.last in span }
            if (!overlapsEmail) {
                val handle = match.groupValues[1].lowercase(Locale.ROOT)
                val raw = match.value
                val norm = raw.lowercase(Locale.ROOT)
                val conf = if (handle in knownUpiHandles) ConfidenceLevel.HIGH else ConfidenceLevel.LOW
                out.add(
                    ExtractedEntity(
                        id = EntityIdFactory.make(screenshotId, EntityType.UPI_ID, norm, blockId),
                        screenshotId = screenshotId,
                        blockId = blockId,
                        type = EntityType.UPI_ID,
                        rawValue = raw,
                        normalizedValue = norm,
                        confidence = conf,
                        bounds = bounds,
                    ),
                )
            }
        }

        urlRegex.findAll(line).forEach { match ->
            val raw = match.value.trimEnd('.', ',', ')', ';')
            val norm = if (raw.startsWith("http", ignoreCase = true)) raw else "https://$raw"
            out.add(
                ExtractedEntity(
                    id = EntityIdFactory.make(screenshotId, EntityType.URL, norm.lowercase(Locale.ROOT), blockId),
                    screenshotId = screenshotId,
                    blockId = blockId,
                    type = EntityType.URL,
                    rawValue = raw,
                    normalizedValue = norm.lowercase(Locale.ROOT),
                    confidence = ConfidenceLevel.HIGH,
                    bounds = bounds,
                ),
            )
        }

        extractPhones(screenshotId, line, blockId, bounds, out)
    }

    private fun extractPhones(
        screenshotId: String,
        line: String,
        blockId: String?,
        bounds: NormalizedRect?,
        out: MutableList<ExtractedEntity>,
    ) {
        val hasPhoneContext = phoneContextRegex.containsMatchIn(line)
        val hasPnrOrTxnContext = pnrContextRegex.containsMatchIn(line)
        if (hasPnrOrTxnContext && !hasPhoneContext) return

        phoneRegex.findAll(line).forEach { match ->
            val digits = match.value.filter { it.isDigit() }
            if (digits.length in 10..15) {
                val conf = if (hasPhoneContext || match.value.startsWith("+")) {
                    ConfidenceLevel.HIGH
                } else {
                    ConfidenceLevel.MEDIUM
                }
                out.add(
                    ExtractedEntity(
                        id = EntityIdFactory.make(screenshotId, EntityType.PHONE, digits, blockId),
                        screenshotId = screenshotId,
                        blockId = blockId,
                        type = EntityType.PHONE,
                        rawValue = match.value.trim(),
                        normalizedValue = digits,
                        confidence = conf,
                        bounds = bounds,
                    ),
                )
            }
        }
    }
}

private object IdentifierAmountExtractor {
    private val pnrPattern = Regex("""\bpnr\s*[:#-]?\s*([A-Z0-9]{6,10})\b""", RegexOption.IGNORE_CASE)
    private val bookingRefPattern = Regex(
        """\b(?:booking\s*ref|ref\s*code)\s*[:#-]?\s*([A-Z0-9]{6})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val txnPattern = Regex(
        """\b(?:utr|txn\s*id|transaction\s*id|upi\s*ref(?:\s*no)?|""" +
            """ref\s*no|order\s*id|payment\s*id)\s*[:#-]?\s*([A-Z0-9-]{8,24})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val standalone12DigitUtr = Regex("""\b\d{12}\b""")
    private val trackingPattern = Regex(
        """\b(?:tracking\s*(?:id|no|number)?|awb|waybill)\s*[:#-]?\s*([A-Z0-9-]{8,22})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val courierContext = Regex(
        """\b(?:bluedart|delhivery|fedex|ekart|india\s*post|shipped|courier)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val amountPrefixRegex = Regex(
        """(₹|\$|€|rs\.?|inr|usd|eur)\s*(\d{1,3}(?:,\d{2,3})*(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE,
    )
    private val amountSuffixRegex = Regex(
        """\b(\d{1,3}(?:,\d{2,3})*(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(rupees|inr|usd|eur)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val amountBoostRegex =
        Regex("""\b(?:total|paid|fare|price|amount|bill|fee|stipend)\b""", RegexOption.IGNORE_CASE)
    private val labeledAmountFallbackRegex = Regex(
        """\b(?:amount(?:\s+paid)?|total(?:\s+fare|\s+paid)?|fare|paid|price|bill|fee|stipend)""" +
            """\s*[:\-]\s*(\d{1,3}(?:,\d{2,3})+(?:\.\d{1,2})?|\d+(?:\.\d{2}))\b""",
        RegexOption.IGNORE_CASE,
    )

    fun extract(
        screenshotId: String,
        line: String,
        blockId: String?,
        bounds: NormalizedRect?,
        out: MutableList<ExtractedEntity>,
    ) {
        extractPnrs(screenshotId, line, blockId, bounds, out)
        extractTxnIds(screenshotId, line, blockId, bounds, out)
        extractTrackingIds(screenshotId, line, blockId, bounds, out)
        extractAmounts(screenshotId, line, blockId, bounds, out)
    }

    private fun extractPnrs(
        screenshotId: String,
        line: String,
        blockId: String?,
        bounds: NormalizedRect?,
        out: MutableList<ExtractedEntity>,
    ) {
        val matches = pnrPattern.findAll(line).toList() + bookingRefPattern.findAll(line).toList()
        for (match in matches) {
            val code = match.groupValues[1].uppercase(Locale.ROOT)
            val isIrctc = code.length == 10 && code.all { it.isDigit() }
            val isAirline = code.length == 6 && code.any { it.isLetter() }
            if (isIrctc || isAirline) {
                out.add(
                    ExtractedEntity(
                        id = EntityIdFactory.make(screenshotId, EntityType.PNR, code, blockId),
                        screenshotId = screenshotId,
                        blockId = blockId,
                        type = EntityType.PNR,
                        rawValue = code,
                        normalizedValue = code,
                        confidence = ConfidenceLevel.HIGH,
                        bounds = bounds,
                    ),
                )
            }
        }
    }

    private fun extractTxnIds(
        screenshotId: String,
        line: String,
        blockId: String?,
        bounds: NormalizedRect?,
        out: MutableList<ExtractedEntity>,
    ) {
        var foundAnchored = false
        txnPattern.findAll(line).forEach { match ->
            foundAnchored = true
            val code = match.groupValues[1].uppercase(Locale.ROOT)
            out.add(
                ExtractedEntity(
                    id = EntityIdFactory.make(screenshotId, EntityType.TXN_ID, code, blockId),
                    screenshotId = screenshotId,
                    blockId = blockId,
                    type = EntityType.TXN_ID,
                    rawValue = match.groupValues[1],
                    normalizedValue = code,
                    confidence = ConfidenceLevel.HIGH,
                    bounds = bounds,
                ),
            )
        }
        if (!foundAnchored && line.contains("upi", ignoreCase = true)) {
            standalone12DigitUtr.findAll(line).forEach { match ->
                val code = match.value
                out.add(
                    ExtractedEntity(
                        id = EntityIdFactory.make(screenshotId, EntityType.TXN_ID, code, blockId),
                        screenshotId = screenshotId,
                        blockId = blockId,
                        type = EntityType.TXN_ID,
                        rawValue = code,
                        normalizedValue = code,
                        confidence = ConfidenceLevel.MEDIUM,
                        bounds = bounds,
                    ),
                )
            }
        }
    }

    private fun extractTrackingIds(
        screenshotId: String,
        line: String,
        blockId: String?,
        bounds: NormalizedRect?,
        out: MutableList<ExtractedEntity>,
    ) {
        trackingPattern.findAll(line).forEach { match ->
            val code = match.groupValues[1].uppercase(Locale.ROOT)
            val conf = if (courierContext.containsMatchIn(line)) ConfidenceLevel.HIGH else ConfidenceLevel.MEDIUM
            out.add(
                ExtractedEntity(
                    id = EntityIdFactory.make(screenshotId, EntityType.TRACKING_ID, code, blockId),
                    screenshotId = screenshotId,
                    blockId = blockId,
                    type = EntityType.TRACKING_ID,
                    rawValue = match.groupValues[1],
                    normalizedValue = code,
                    confidence = conf,
                    bounds = bounds,
                ),
            )
        }
    }

    private fun extractAmounts(
        screenshotId: String,
        line: String,
        blockId: String?,
        bounds: NormalizedRect?,
        out: MutableList<ExtractedEntity>,
    ) {
        val hasContext = amountBoostRegex.containsMatchIn(line)
        var foundExplicitCurrency = false
        amountPrefixRegex.findAll(line).forEach { match ->
            foundExplicitCurrency = true
            val currency = normalizeCurrency(match.groupValues[1])
            val value = match.groupValues[2].replace(",", "").toDoubleOrNull()
            if (value != null && value > 0.0) {
                val norm = "$currency:${formatAmount(value)}"
                out.add(
                    ExtractedEntity(
                        id = EntityIdFactory.make(screenshotId, EntityType.AMOUNT, norm, blockId),
                        screenshotId = screenshotId,
                        blockId = blockId,
                        type = EntityType.AMOUNT,
                        rawValue = match.value.trim(),
                        normalizedValue = norm,
                        numericValue = value,
                        currency = currency,
                        confidence = if (hasContext || match.groupValues[1].contains("₹")) {
                            ConfidenceLevel.HIGH
                        } else {
                            ConfidenceLevel.MEDIUM
                        },
                        bounds = bounds,
                    ),
                )
            }
        }
        amountSuffixRegex.findAll(line).forEach { match ->
            foundExplicitCurrency = true
            val value = match.groupValues[1].replace(",", "").toDoubleOrNull()
            val currency = normalizeCurrency(match.groupValues[2])
            if (value != null && value > 0.0) {
                val norm = "$currency:${formatAmount(value)}"
                out.add(
                    ExtractedEntity(
                        id = EntityIdFactory.make(screenshotId, EntityType.AMOUNT, norm, blockId),
                        screenshotId = screenshotId,
                        blockId = blockId,
                        type = EntityType.AMOUNT,
                        rawValue = match.value.trim(),
                        normalizedValue = norm,
                        numericValue = value,
                        currency = currency,
                        confidence = if (hasContext) ConfidenceLevel.HIGH else ConfidenceLevel.MEDIUM,
                        bounds = bounds,
                    ),
                )
            }
        }
        if (!foundExplicitCurrency) {
            labeledAmountFallbackRegex.findAll(line).forEach { match ->
                val value = match.groupValues[1].replace(",", "").toDoubleOrNull()
                if (value != null && value > 0.0) {
                    val norm = "INR:${formatAmount(value)}"
                    out.add(
                        ExtractedEntity(
                            id = EntityIdFactory.make(screenshotId, EntityType.AMOUNT, norm, blockId),
                            screenshotId = screenshotId,
                            blockId = blockId,
                            type = EntityType.AMOUNT,
                            rawValue = match.groupValues[1].trim(),
                            normalizedValue = norm,
                            numericValue = value,
                            currency = "INR",
                            confidence = ConfidenceLevel.MEDIUM,
                            bounds = bounds,
                        ),
                    )
                }
            }
        }
    }

    private fun normalizeCurrency(raw: String): String = when (raw.lowercase(Locale.ROOT).trimEnd('.')) {
        "₹", "rs", "inr", "rupees" -> "INR"
        "$", "usd" -> "USD"
        "€", "eur" -> "EUR"
        else -> raw.uppercase(Locale.ROOT)
    }

    private fun formatAmount(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString() else String.format(Locale.ROOT, "%.2f", value)
}

private object DateDeadlineExtractor {
    private val isoDateRegex = Regex("""\b(20\d{2})-(\d{2})-(\d{2})\b""")
    private val dmyDateRegex = Regex("""\b(\d{1,2})[/-](\d{1,2})[/-](20\d{2})\b""")
    private const val MONTH_WORDS =
        "january|jan|february|feb|march|mar|april|apr|may|june|jun|" +
            "july|jul|august|aug|september|sep|sept|october|oct|november|nov|december|dec"
    private val namedDateRegex = Regex(
        """\b(?:(\d{1,2})(?:st|nd|rd|th)?\s+($MONTH_WORDS)|""" +
            """($MONTH_WORDS)\s+(\d{1,2})(?:st|nd|rd|th)?)(?:,?\s+(20\d{2}))?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val timeRegex = Regex("""\b(\d{1,2}):(\d{2})\s*(am|pm)?\b""", RegexOption.IGNORE_CASE)
    private val deadlineCueRegex = Regex(
        """\b(?:last\s+date|deadline|apply\s+by|apply\s+before|""" +
            """due(?:\s+date)?|expires?|valid\s+till|departure|check-in|boarding)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val monthMap = mapOf(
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

    fun extract(
        screenshotId: String,
        line: String,
        blockId: String?,
        bounds: NormalizedRect?,
        out: MutableList<ExtractedEntity>,
    ) {
        val isDeadline = deadlineCueRegex.containsMatchIn(line)
        val type = if (isDeadline) EntityType.DEADLINE else EntityType.DATE_TIME
        val parsedTime = extractTime(line)
        val zone = ZoneId.systemDefault()

        val ctx = DateEmitCtx(screenshotId, blockId, bounds, parsedTime, zone, type, out)

        isoDateRegex.findAll(line).forEach { match ->
            val date = safeDate(
                year = match.groupValues[1].toInt(),
                month = match.groupValues[2].toInt(),
                day = match.groupValues[3].toInt(),
            )
            date?.let { emitDate(ctx, match.value, it, ConfidenceLevel.HIGH) }
        }
        dmyDateRegex.findAll(line).forEach { match ->
            val date = safeDate(
                year = match.groupValues[3].toInt(),
                month = match.groupValues[2].toInt(),
                day = match.groupValues[1].toInt(),
            )
            date?.let { emitDate(ctx, match.value, it, ConfidenceLevel.HIGH) }
        }
        namedDateRegex.findAll(line).forEach { match ->
            val dayStr = match.groupValues[1].ifBlank { match.groupValues[4] }
            val monthStr = match.groupValues[2].ifBlank { match.groupValues[3] }.lowercase(Locale.ROOT)
            val year = match.groupValues[5].toIntOrNull() ?: LocalDate.now(zone).year
            val month = monthMap[monthStr]
            val day = dayStr.toIntOrNull()
            if (month != null && day != null) {
                val date = safeDate(year, month.value, day)
                val conf = if (match.groupValues[5].isNotBlank()) ConfidenceLevel.HIGH else ConfidenceLevel.MEDIUM
                date?.let { emitDate(ctx, match.value.trim(), it, conf) }
            }
        }
    }

    private data class DateEmitCtx(
        val screenshotId: String,
        val blockId: String?,
        val bounds: NormalizedRect?,
        val time: LocalTime?,
        val zone: ZoneId,
        val type: EntityType,
        val out: MutableList<ExtractedEntity>,
    )

    private fun emitDate(ctx: DateEmitCtx, raw: String, date: LocalDate, confidence: ConfidenceLevel) {
        val ldt = LocalDateTime.of(date, ctx.time ?: LocalTime.of(9, 0))
        val epochMs = ldt.atZone(ctx.zone).toInstant().toEpochMilli()
        val norm = date.toString()
        ctx.out.add(
            ExtractedEntity(
                id = EntityIdFactory.make(ctx.screenshotId, ctx.type, norm, ctx.blockId),
                screenshotId = ctx.screenshotId,
                blockId = ctx.blockId,
                type = ctx.type,
                rawValue = raw,
                normalizedValue = norm,
                epochMs = epochMs,
                confidence = confidence,
                bounds = ctx.bounds,
            ),
        )
    }

    private fun extractTime(line: String): LocalTime? {
        val m = timeRegex.find(line) ?: return null
        val hourRaw = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        val amPm = m.groupValues[3].lowercase(Locale.ROOT)
        val hour24 = when {
            amPm == "pm" && hourRaw in 1..11 -> hourRaw + 12
            amPm == "am" && hourRaw == 12 -> 0
            else -> hourRaw
        }
        return if (hour24 in 0..23 && min in 0..59) LocalTime.of(hour24, min) else null
    }

    private fun safeDate(year: Int, month: Int, day: Int): LocalDate? =
        runCatching { LocalDate.of(year, month, day) }.getOrNull()
}

private object OrgNameExtractor {
    private val prefixOrgRegex = Regex(
        """\b(?:paid\s+to|merchant|from|issued\s+by|company|organization)\s*[:#-]?\s*""" +
            """([A-Z][A-Za-z0-9&.'-]*(?:\s+[A-Z][A-Za-z0-9&.'-]*){0,3})""",
    )
    private val knownOrgs = listOf(
        "IRCTC", "IndiGo", "Air India", "Vistara", "Zomato", "Swiggy", "Amazon",
        "Flipkart", "Myntra", "Google", "HDFC Bank", "ICICI Bank", "SBI",
        "PhonePe", "GPay", "Paytm", "BookMyShow", "BESCOM", "ChiSquareX",
    )

    fun extract(
        screenshotId: String,
        line: String,
        blockId: String?,
        bounds: NormalizedRect?,
        out: MutableList<ExtractedEntity>,
    ) {
        prefixOrgRegex.findAll(line).forEach { match ->
            val org = match.groupValues[1].trim()
            if (org.length >= 2) {
                val norm = org.lowercase(Locale.ROOT)
                out.add(
                    ExtractedEntity(
                        id = EntityIdFactory.make(screenshotId, EntityType.ORG, norm, blockId),
                        screenshotId = screenshotId,
                        blockId = blockId,
                        type = EntityType.ORG,
                        rawValue = org,
                        normalizedValue = norm,
                        confidence = ConfidenceLevel.MEDIUM,
                        bounds = bounds,
                    ),
                )
            }
        }
        knownOrgs.forEach { known ->
            if (Regex("""\b${Regex.escape(known)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(line)) {
                val norm = known.lowercase(Locale.ROOT)
                out.add(
                    ExtractedEntity(
                        id = EntityIdFactory.make(screenshotId, EntityType.ORG, norm, blockId),
                        screenshotId = screenshotId,
                        blockId = blockId,
                        type = EntityType.ORG,
                        rawValue = known,
                        normalizedValue = norm,
                        confidence = ConfidenceLevel.HIGH,
                        bounds = bounds,
                    ),
                )
            }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class EntityExtractorModule {
    @Binds
    @Singleton
    abstract fun bindEntityExtractor(impl: RegexContextualEntityExtractor): EntityExtractor
}
