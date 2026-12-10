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
)

data class ScreenshotDetail(
    val summary: ScreenshotSummary,
    val privateMediaPath: String?,
    val width: Int,
    val height: Int,
    val fileSizeBytes: Long,
    val ocrDocument: OcrDocument?,
    val entities: List<ExtractedEntity>,
)

data class IndexingJobStatus(val screenshotId: String, val status: IndexingStatus, val failureReason: String?)

data class ImportBatchSummary(val enqueuedCount: Int, val deduplicatedSkippedCount: Int, val failedCount: Int)

data class CleanupResult(val removedFromRecallCount: Int, val freedBytesEstimate: Long)

enum class MatchReasonType {
    EXACT_ID,
    EXACT_AMOUNT,
    LEXICAL_SNIPPET,
    SEMANTIC_CONCEPT,
    CONTENT_DATE,
    CAPTURE_DATE,
    CATEGORY_MATCH,
}

data class MatchReason(val type: MatchReasonType, val label: String)

data class SearchQuery(
    val rawText: String,
    val categoryFilter: Set<String> = emptySet(),
    val includeSensitive: Boolean = false,
    val preferContentDate: Boolean? = null,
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

data class QaResponse(
    val answerText: String?,
    val confidence: ConfidenceLevel,
    val citations: List<SearchResultItem>,
    val fallbackOnly: Boolean,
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
)

data class CollectionWithCount(
    val id: String,
    val name: String,
    val isSystem: Boolean,
    val isSensitiveMasked: Boolean,
    val itemCount: Int,
)
