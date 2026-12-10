package com.recall.app.core.retrieval

import com.recall.app.core.model.SmartCategory

/**
 * Pure retrieval domain markers; full HybridSearchEngine, AskRecallEngine,
 * MemoryGraphEngine, and DuplicateFinder are implemented in Phases 5, 9, and 10.
 */
data class ParsedQueryFacets(
    val rawQuery: String,
    val lexicalTerms: List<String>,
    val categoryHints: Set<SmartCategory>,
)
