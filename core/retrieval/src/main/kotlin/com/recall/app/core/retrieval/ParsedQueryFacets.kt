package com.recall.app.core.retrieval

import com.recall.app.core.model.SmartCategory

data class AmountConstraint(
    val exact: Double? = null,
    val min: Double? = null,
    val max: Double? = null,
    val currency: String? = null,
)

enum class DateTarget {
    BOTH,
    CONTENT_DATE,
    CAPTURE_DATE,
}

data class TemporalConstraint(
    val startEpochMs: Long,
    val endEpochMs: Long,
    val target: DateTarget,
    val label: String,
    val monthNumber: Int? = null,
    val dayOfMonth: Int? = null,
    val year: Int? = null,
)

data class ParsedQueryFacets(
    val rawQuery: String,
    val normalizedQuery: String,
    val lexicalTerms: List<String>,
    val ftsMatchQuery: String,
    val exactIdentifiers: List<String> = emptyList(),
    val amountConstraint: AmountConstraint? = null,
    val temporalConstraint: TemporalConstraint? = null,
    val categoryHints: Set<SmartCategory> = emptySet(),
    val isVisualAppearanceHint: Boolean = false,
    val visualAttributeTerms: Set<String> = emptySet(),
)
