package com.recall.app.core.ai

import com.recall.app.core.model.EntityType
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.SmartCategory
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Multi-label offline classifier assigning screenshots across the 12 [SmartCategory] groups
 * using entity signals, structural syntax cues, and calibrated weighted keyword rules.
 */
@Singleton
class RuleHybridCategoryClassifier @Inject constructor() : CategoryClassifier {

    override fun classify(ocrDocument: OcrDocument, entities: List<ExtractedEntity>): Map<SmartCategory, Float> {
        val rawText = ocrDocument.normalizedText.ifBlank { ocrDocument.rawText }.trim()
        if (rawText.isEmpty() && entities.isEmpty()) {
            return mapOf(SmartCategory.MISCELLANEOUS to FALLBACK_CONFIDENCE)
        }

        val lower = rawText.lowercase(Locale.ROOT)
        val entityTypes = entities.map { it.type }.toSet()
        val scores = LinkedHashMap<SmartCategory, Float>()

        scoreRuleCategories(lower, rawText, entityTypes, scores)
        scoreSensitiveCategory(lower, rawText, entityTypes, scores)

        val filtered = scores
            .filterValues { it >= ASSIGN_THRESHOLD }
            .entries
            .sortedByDescending { it.value }
            .associate { it.key to it.value }

        return if (filtered.isEmpty()) {
            mapOf(SmartCategory.MISCELLANEOUS to FALLBACK_CONFIDENCE)
        } else {
            filtered
        }
    }

    private fun scoreRuleCategories(
        lower: String,
        raw: String,
        entityTypes: Set<EntityType>,
        out: MutableMap<SmartCategory, Float>,
    ) {
        for (rule in categoryRules) {
            var score = 0f
            if (rule.boostEntityTypes.any { it in entityTypes }) {
                score += ENTITY_TYPE_BONUS
            }
            score += matchKeywordWeight(lower, rule.strongKeywords, STRONG_KEYWORD_WEIGHT)
            score += matchKeywordWeight(lower, rule.supportingKeywords, SUPPORTING_KEYWORD_WEIGHT)
            score += rule.structuralScorer?.invoke(lower, raw) ?: 0f

            val clamped = score.coerceIn(0f, 0.99f)
            if (clamped >= ASSIGN_THRESHOLD) {
                out[rule.category] = clamped
            }
        }
    }

    /**
     * High-precision sensitive detector avoiding false positives on ordinary UPI/bank receipts.
     */
    private fun scoreSensitiveCategory(
        lower: String,
        raw: String,
        entityTypes: Set<EntityType>,
        out: MutableMap<SmartCategory, Float>,
    ) {
        val signals: List<Pair<Float, Boolean>> = listOf(
            0.92f to otpSecretRegex.containsMatchIn(lower),
            0.90f to credentialRegex.containsMatchIn(lower),
            0.88f to (wifiCredentialRegex.containsMatchIn(lower) || EntityType.WIFI_CONFIG in entityTypes),
            0.86f to (panRegex.containsMatchIn(raw) && lower.contains("pan")),
            0.88f to (aadhaarRegex.containsMatchIn(raw) && ("aadhaar" in lower || "uidai" in lower)),
            0.84f to (lower.contains("passport") && passportRegex.containsMatchIn(raw)),
            0.90f to listOf("seed phrase", "recovery phrase", "private key").any { it in lower },
        )
        val total = signals.sumOf { (weight, matched) -> if (matched) weight.toDouble() else 0.0 }.toFloat()
        val clamped = total.coerceIn(0f, 0.99f)
        if (clamped >= SENSITIVE_THRESHOLD) {
            out[SmartCategory.SENSITIVE_INFO] = clamped
        }
    }

    private fun matchKeywordWeight(lower: String, keywords: List<String>, perHitWeight: Float): Float {
        var hits = 0
        for (kw in keywords) {
            if (containsKeyword(lower, kw)) hits++
        }
        return (hits * perHitWeight).coerceAtMost(MAX_KEYWORD_CONTRIBUTION)
    }

    private fun containsKeyword(lower: String, keyword: String): Boolean {
        if (keyword.length <= 3 && keyword.all { it.isLetterOrDigit() }) {
            return Regex("""\b${Regex.escape(keyword)}\b""").containsMatchIn(lower)
        }
        return lower.contains(keyword)
    }

    private data class CategoryRule(
        val category: SmartCategory,
        val strongKeywords: List<String>,
        val supportingKeywords: List<String>,
        val boostEntityTypes: Set<EntityType> = emptySet(),
        val structuralScorer: ((String, String) -> Float)? = null,
    )

    companion object {
        const val ASSIGN_THRESHOLD = 0.45f
        const val SENSITIVE_THRESHOLD = 0.70f
        private const val FALLBACK_CONFIDENCE = 0.50f
        private const val STRONG_KEYWORD_WEIGHT = 0.34f
        private const val SUPPORTING_KEYWORD_WEIGHT = 0.16f
        private const val ENTITY_TYPE_BONUS = 0.30f
        private const val MAX_KEYWORD_CONTRIBUTION = 0.95f

        private val currencyOrUpiRegex = Regex("""(₹|\brs\.?\s*\d|@[a-z]{2,})""", RegexOption.IGNORE_CASE)
        private val pnrRegex = Regex("""\bpnr\b""", RegexOption.IGNORE_CASE)
        private val codeSyntaxRegex = Regex(
            """(\b(?:fun|def|class|import|return|SELECT|FROM|WHERE)\b|\{\s*$|=>|println\(|console\.log)""",
            RegexOption.MULTILINE,
        )
        private val chatTimestampRegex = Regex("""\b\d{1,2}:\d{2}\s?(?:am|pm)\b""", RegexOption.IGNORE_CASE)
        private val otpSecretRegex = Regex(
            """\b(?:otp|one[- ]time password|verification code)\b[\s\S]{0,40}\b\d{4,8}\b""",
        )
        private val credentialRegex = Regex(
            """\b(?:password|passcode|cvv|pin)\s*[:=]\s*\S{3,}""",
        )
        private val wifiCredentialRegex = Regex(
            """\b(?:wi-?fi|ssid|wpa2?)\b[\s\S]{0,50}\b(?:password|passkey|psk|key)\b""",
        )
        private val panRegex = Regex("""\b[A-Z]{5}\d{4}[A-Z]\b""")
        private val aadhaarRegex = Regex("""\b\d{4}\s?\d{4}\s?\d{4}\b""")
        private val passportRegex = Regex("""\b[A-Z]\d{7}\b""")

        private val categoryRules: List<CategoryRule> = listOf(
            CategoryRule(
                category = SmartCategory.PAYMENTS_FINANCE,
                strongKeywords = listOf(
                    "paid to", "upi", "utr", "gpay", "phonepe", "paytm", "bhim",
                    "debited", "credited", "transaction id", "payment receipt", "tax invoice",
                ),
                supportingKeywords = listOf("rupees", "inr", "subtotal", "gst", "refund", "bank", "invoice", "amount"),
                boostEntityTypes = setOf(EntityType.AMOUNT, EntityType.UPI_ID, EntityType.TXN_ID),
                structuralScorer = { lower, _ -> if (currencyOrUpiRegex.containsMatchIn(lower)) 0.25f else 0f },
            ),
            CategoryRule(
                category = SmartCategory.TRAVEL,
                strongKeywords = listOf(
                    "irctc", "boarding pass", "indigo", "air india", "vistara", "spicejet",
                    "flight booking", "train ticket", "hotel reservation", "makemytrip", "goibibo", "itinerary",
                ),
                supportingKeywords = listOf(
                    "pnr", "flight", "train", "hotel", "terminal", "gate", "seat",
                    "coach", "berth", "check-in", "check-out", "departure", "arrival",
                ),
                boostEntityTypes = setOf(EntityType.PNR),
                structuralScorer = { lower, _ -> if (pnrRegex.containsMatchIn(lower)) 0.25f else 0f },
            ),
            CategoryRule(
                category = SmartCategory.EDUCATION,
                strongKeywords = listOf(
                    "syllabus", "lecture", "assignment", "semester", "university",
                    "coursera", "nptel", "theorem", "exam", "homework",
                ),
                supportingKeywords = listOf("notes", "chapter", "cgpa", "gpa", "study", "course", "quiz", "marks"),
            ),
            CategoryRule(
                category = SmartCategory.CAREER_INTERNSHIPS,
                strongKeywords = listOf(
                    "internship", "intern", "apply before", "application deadline",
                    "software engineer", "hiring", "stipend", "offer letter", "wellfound", "internshala",
                ),
                supportingKeywords = listOf("resume", "interview", "career", "role", "job", "shortlisted", "deadline"),
            ),
            CategoryRule(
                category = SmartCategory.SHOPPING,
                strongKeywords = listOf(
                    "add to cart", "buy now", "out for delivery", "order id",
                    "amazon", "flipkart", "myntra", "ajio", "nykaa", "meesho",
                ),
                supportingKeywords = listOf("tracking", "shipped", "delivered", "mrp", "discount", "wishlist", "shirt"),
                boostEntityTypes = setOf(EntityType.TRACKING_ID),
            ),
            CategoryRule(
                category = SmartCategory.FOOD_RECIPES,
                strongKeywords = listOf(
                    "recipe",
                    "ingredients",
                    "tablespoon",
                    "preheat",
                    "zomato",
                    "swiggy",
                ),
                supportingKeywords = listOf(
                    "restaurant", "menu", "bake", "cook", "calories", "biryani", "cafe", "coffee", "dinner",
                ),
            ),
            CategoryRule(
                category = SmartCategory.PROGRAMMING_CODE,
                strongKeywords = listOf(
                    "binary search", "stacktrace", "nullpointerexception", "git commit",
                    "kotlin", "python", "typescript", "javascript", "algorithm",
                ),
                supportingKeywords = listOf("code", "github", "sql", "function", "compile", "syntax", "java", "debug"),
                structuralScorer = { _, raw ->
                    val linesWithBraces = raw.lines().count { it.contains('{') || it.contains('}') }
                    var boost = if (codeSyntaxRegex.containsMatchIn(raw)) 0.36f else 0f
                    if (linesWithBraces >= 2) boost += 0.25f
                    boost
                },
            ),
            CategoryRule(
                category = SmartCategory.DOCUMENTS,
                strongKeywords = listOf(
                    "certificate",
                    "affidavit",
                    "bank statement",
                    "terms and conditions",
                    "agreement",
                    "issued by",
                    "declaration",
                    "policy document",
                ),
                supportingKeywords = listOf("application no", "reference no", "verified", "official", "form"),
            ),
            CategoryRule(
                category = SmartCategory.CONVERSATIONS,
                strongKeywords = listOf(
                    "whatsapp",
                    "telegram",
                    "slack",
                    "discord",
                    "unread messages",
                    "typing...",
                    "last seen",
                ),
                supportingKeywords = listOf("replied", "forwarded", "delivered", "message", "chat"),
                structuralScorer = { _, raw ->
                    if (chatTimestampRegex.findAll(raw).count() >= 2) 0.38f else 0f
                },
            ),
            CategoryRule(
                category = SmartCategory.ENTERTAINMENT,
                strongKeywords = listOf(
                    "bookmyshow", "netflix", "spotify", "prime video", "youtube",
                    "pvr", "inox", "concert ticket", "showtime",
                ),
                supportingKeywords = listOf("movie", "cinema", "episode", "season", "playlist", "podcast", "lyrics"),
            ),
        )
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ClassifierModule {
    @Binds
    @Singleton
    abstract fun bindCategoryClassifier(impl: RuleHybridCategoryClassifier): CategoryClassifier
}
