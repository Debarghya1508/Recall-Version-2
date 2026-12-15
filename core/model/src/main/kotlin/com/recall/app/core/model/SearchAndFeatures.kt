package com.recall.app.core.model

data class ScreenshotSummary(
    val id: String,
    val thumbnailPath: String?,
    val sourceUri: String?,
    val mediaStatus: MediaStatus,
    val indexingStatus: IndexingStatus,
    val capturedAtMs: Long,
    val contentDateMs: Long?,
    val isFavorite: Boolean,
    val isSensitive: Boolean,
    val isDemo: Boolean,
    val categories: List<SmartCategory>,
    val visualTags: List<String> = emptyList(),
    val dominantColors: List<String> = emptyList(),
    val isVaulted: Boolean = false,
)

data class ScreenshotDetail(
    val summary: ScreenshotSummary,
    val privateMediaPath: String?,
    val width: Int,
    val height: Int,
    val fileSizeBytes: Long,
    val ocrDocument: OcrDocument?,
    val entities: List<ExtractedEntity>,
    val vaultEncryptedPath: String? = null,
)

data class IndexingJobStatus(val screenshotId: String, val status: IndexingStatus, val failureReason: String?)

data class ImportBatchSummary(val enqueuedCount: Int, val deduplicatedSkippedCount: Int, val failedCount: Int)

data class CleanupResult(val removedFromRecallCount: Int, val freedBytesEstimate: Long)

enum class MatchReasonType {
    EXACT_ID,
    EXACT_AMOUNT,
    LEXICAL_SNIPPET,
    SEMANTIC_CONCEPT,
    VISUAL_SEMANTIC,
    DOCUMENT_PAGE,
    CONTENT_DATE,
    CAPTURE_DATE,
    CATEGORY_MATCH,
    VISUAL_OBJECT,
    DOMINANT_COLOR,
    QR_BARCODE,
    FUZZY_MATCH,
}

enum class SearchMediaFilter {
    ALL,
    HAS_QR_BARCODE,
    VAULTED_ONLY,
    VISUAL_NO_TEXT,
    FAVORITES_ONLY,
}

enum class SearchSortOrder {
    RELEVANCE,
    NEWEST,
    OLDEST,
    AMOUNT_DESC,
}

data class MatchReason(val type: MatchReasonType, val label: String)

data class SearchQuery(
    val rawText: String,
    val categoryFilter: Set<String> = emptySet(),
    val includeSensitive: Boolean = false,
    val preferContentDate: Boolean? = null,
    val mediaFilter: SearchMediaFilter = SearchMediaFilter.ALL,
    val dateFromMs: Long? = null,
    val dateToMs: Long? = null,
    val sortBy: SearchSortOrder = SearchSortOrder.RELEVANCE,
    val limit: Int = 50,
)

data class SearchResultItem(
    val screenshot: ScreenshotSummary,
    val score: Double,
    val snippet: String?,
    val reasons: List<MatchReason>,
)

enum class SearchEmptyReason {
    NO_INDEXED_ITEMS,
    LOW_CONFIDENCE,
    SENSITIVE_EXCLUDED,
}

data class SearchResponse(val results: List<SearchResultItem>, val emptyReason: SearchEmptyReason? = null)

enum class QaIntent {
    AMOUNT_TOTAL,
    AMOUNT_SINGLE,
    DATE_DEADLINE,
    IDENTIFIER_LOOKUP,
    CONTACT_LOOKUP,
    COUNT_QUERY,
    FALLBACK_SEARCH,
}

data class QaEvidence(
    val screenshotId: String,
    val blockId: String?,
    val snippet: String,
    val extractedValue: String? = null,
    val pageNumber: Int = 1,
    val claimId: String? = null,
)

data class QaResponse(
    val answerText: String?,
    val confidence: ConfidenceLevel,
    val citations: List<SearchResultItem>,
    val fallbackOnly: Boolean,
    val intent: QaIntent = QaIntent.FALLBACK_SEARCH,
    val explanation: String? = null,
    val evidenceList: List<QaEvidence> = emptyList(),
    val capabilityTier: RagCapabilityTier = RagCapabilityTier.ESSENTIAL,
    val verifiedClaims: List<VerifiedClaim> = emptyList(),
    val conflicts: List<EvidenceConflict> = emptyList(),
    val abstained: Boolean = fallbackOnly,
    val reasoningSteps: List<String> = emptyList(),
    val resolvedQuestion: String? = null,
    val promptInjectionsNeutralized: Int = 0,
)

data class ReminderSchedule(
    val title: String,
    val notes: String?,
    val triggerAtMs: Long,
    val timezoneId: String,
    val exactRequested: Boolean,
)

data class ReminderItem(
    val id: String,
    val screenshotId: String?,
    val schedule: ReminderSchedule,
    val isSuggestion: Boolean,
)

data class MemoryCluster(
    val id: String,
    val title: String,
    val status: String,
    val startMs: Long,
    val endMs: Long,
    val screenshotIds: List<String>,
    val clusterType: String = "ACTIVITY",
    val confidence: Float = 0f,
    val memberThumbnails: Map<String, String?> = emptyMap(),
)

data class CollectionWithCount(
    val id: String,
    val name: String,
    val isSystem: Boolean,
    val isSensitiveMasked: Boolean,
    val itemCount: Int,
)

enum class CleanupGroupType {
    EXACT_DUPLICATE,
    NEAR_DUPLICATE,
}

data class CleanupCandidateItem(
    val screenshot: ScreenshotSummary,
    val fileSizeBytes: Long,
    val width: Int,
    val height: Int,
    val resolutionLabel: String,
    val isRecommendedKeep: Boolean,
    val similarityScore: Float,
    val matchTags: List<String> = emptyList(),
    val ocrExcerpt: String? = null,
)

data class DuplicateCluster(
    val id: String,
    val groupType: CleanupGroupType,
    val reasonSummary: String,
    val items: List<CleanupCandidateItem>,
    val potentialSavingsBytes: Long,
)

data class ClutterItem(
    val screenshot: ScreenshotSummary,
    val reason: String,
    val ageLabel: String,
    val fileSizeBytes: Long,
)

data class CleanupOverview(
    val exactGroups: List<DuplicateCluster>,
    val nearDuplicateGroups: List<DuplicateCluster>,
    val clutterItems: List<ClutterItem>,
    val totalReclaimableBytes: Long,
    val dismissedGroupCount: Int = 0,
)
