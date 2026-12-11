package com.recall.app.core.retrieval

import com.recall.app.core.model.EntityType
import com.recall.app.core.model.QaIntent
import com.recall.app.core.model.SearchMediaFilter
import java.util.Locale

internal data class ClassifiedQuestion(
    val intent: QaIntent,
    val searchQueryText: String,
    val subtypeHint: EntityType? = null,
    val isListQuery: Boolean = false,
    val mediaFilterHint: SearchMediaFilter = SearchMediaFilter.ALL,
)

/**
 * Classifies natural-language questions into deterministic extractive QA intents and strips
 * conversational framing so hybrid search matches factual content cleanly.
 */
internal object QaIntentClassifier {

    private val totalCues = listOf("spend", "spent", "total", "altogether", "overall", "sum", "expenses")
    private val singleAmountCues = listOf("how much", "price", "cost", "fare", "amount", "fee", "bill", "paid")
    private val deadlineCues = listOf(
        "when ",
        "deadline",
        "last date",
        "due date",
        "expires",
        "expiry",
        "what date",
        "check-in",
        "check in",
        "departure",
        "date of",
    )
    private val countCues = listOf("how many", "number of", "count of")
    private val listCues = listOf("list ", "all my", "show all", "which ", "what bookings", "compare ")

    private val prefixRegex = Regex(
        """^(?:how\s+much\s+did\s+i\s+(?:pay|spend)\s+(?:for|on)|""" +
            """how\s+much\s+(?:was|is|did|for)\s+|""" +
            """what\s+(?:was|is|are)\s+(?:my|the)\s+|""" +
            """when\s+(?:was|is|does)\s+(?:my|the)\s+|""" +
            """how\s+many\s+|can\s+you\s+tell\s+me\s+|tell\s+me\s+|""" +
            """list\s+(?:all\s+)?(?:my|the)\s+|""" +
            """find\s+(?:all\s+)?(?:my|the)\s+|show\s+(?:me\s+)?(?:all\s+)?(?:my|the)\s+)""",
        RegexOption.IGNORE_CASE,
    )

    private val stopFillers =
        setOf("my", "the", "a", "an", "please", "did", "was", "is", "are", "for", "on", "of", "all")

    fun classify(rawQuestion: String): ClassifiedQuestion {
        val trimmed = rawQuestion.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        val intentAndHint = resolveIntent(lower)
        val stripped = stripQuestionFraming(trimmed)
        val isList = listCues.any { it in lower }
        val mediaHint = if (intentAndHint.second in setOf(EntityType.QR_CODE, EntityType.BARCODE)) {
            SearchMediaFilter.HAS_QR_BARCODE
        } else {
            SearchMediaFilter.ALL
        }
        return ClassifiedQuestion(
            intent = intentAndHint.first,
            searchQueryText = stripped.ifBlank { trimmed },
            subtypeHint = intentAndHint.second,
            isListQuery = isList,
            mediaFilterHint = mediaHint,
        )
    }

    private fun resolveIntent(lower: String): Pair<QaIntent, EntityType?> {
        val identifierHint = matchIdentifierHint(lower)
        val contactHint = matchContactHint(lower)
        val hasTotalCue = totalCues.any { it in lower }
        val isTotal = ("how much" in lower && hasTotalCue) ||
            ("total" in lower && hasTotalCue) ||
            ("spent on" in lower) ||
            ("all expenses" in lower)

        return when {
            isTotal -> QaIntent.AMOUNT_TOTAL to EntityType.AMOUNT
            singleAmountCues.any { it in lower } -> QaIntent.AMOUNT_SINGLE to EntityType.AMOUNT
            identifierHint.first -> QaIntent.IDENTIFIER_LOOKUP to identifierHint.second
            deadlineCues.any { it in lower } -> QaIntent.DATE_DEADLINE to null
            contactHint != null -> QaIntent.CONTACT_LOOKUP to contactHint
            countCues.any { it in lower } -> QaIntent.COUNT_QUERY to null
            else -> QaIntent.FALLBACK_SEARCH to null
        }
    }

    private val identifierRules: List<Pair<String, EntityType?>> = listOf(
        "pnr" to EntityType.PNR,
        "upi" to EntityType.UPI_ID,
        "txn" to EntityType.TXN_ID,
        "transaction id" to EntityType.TXN_ID,
        "utr" to EntityType.TXN_ID,
        "order id" to EntityType.TXN_ID,
        "booking id" to EntityType.TXN_ID,
        "reference" to EntityType.TXN_ID,
        "tracking" to EntityType.TRACKING_ID,
        "awb" to EntityType.TRACKING_ID,
        "shipment" to EntityType.TRACKING_ID,
        "wi-fi" to EntityType.WIFI_CONFIG,
        "wifi" to EntityType.WIFI_CONFIG,
        "password" to EntityType.WIFI_CONFIG,
        "qr" to EntityType.QR_CODE,
        "barcode" to EntityType.BARCODE,
    )

    private fun matchIdentifierHint(lower: String): Pair<Boolean, EntityType?> {
        val match = identifierRules.firstOrNull { (cue, _) -> cue in lower }
        return if (match != null) true to match.second else false to null
    }

    private fun matchContactHint(lower: String): EntityType? = when {
        "phone" in lower || "mobile" in lower || "contact" in lower || "call" in lower -> EntityType.PHONE
        "email" in lower || "e-mail" in lower -> EntityType.EMAIL
        "website" in lower || "url" in lower || "link" in lower -> EntityType.URL
        else -> null
    }

    private fun stripQuestionFraming(question: String): String {
        val cleaned = question.replace(prefixRegex, " ")
            .replace("?", " ")
            .trim()
        val tokens = cleaned.split(Regex("""\s+""")).filter { token ->
            token.isNotBlank() && token.lowercase(Locale.ROOT) !in stopFillers
        }
        return tokens.joinToString(" ")
    }
}
