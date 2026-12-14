package com.recall.app.core.media

import android.graphics.Bitmap
import com.recall.app.core.ai.VisualAnalysisResult
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.model.IngestionStage
import com.recall.app.core.model.MemoryGraphRepository
import com.recall.app.core.model.MemoryVectorChunk
import com.recall.app.core.model.ModelProvenance
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.VectorIndexUpdater
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class PostOcrStageArtifacts(
    val embeddings: ScreenshotEmbeddingBuilder.EmbeddingBuildResult,
    val entities: ScreenshotEntityHelper.EntityArtifacts,
    val classification: ScreenshotCategoryHelper.ClassificationArtifacts,
    val ftsVisualTokens: String = "",
)

/**
 * Coordinates entity extraction, embedding generation, category classification, incremental vector
 * publication, reminder suggestion creation, and debounced Connected Memories updates after OCR.
 */
@Singleton
class PostOcrPipelineCoordinator(
    private val embeddingBuilder: ScreenshotEmbeddingBuilder,
    private val entityHelper: ScreenshotEntityHelper,
    private val categoryHelper: ScreenshotCategoryHelper,
    private val suggestionGenerator: ReminderSuggestionGenerator,
    private val memoryGraphRepository: MemoryGraphRepository,
    private val vectorIndexUpdater: VectorIndexUpdater? = null,
    private val stageTracker: IngestionStageTracker? = null,
    private val graphDebounceMs: Long = 0L,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    @Inject
    constructor(
        embeddingBuilder: ScreenshotEmbeddingBuilder,
        entityHelper: ScreenshotEntityHelper,
        categoryHelper: ScreenshotCategoryHelper,
        suggestionGenerator: ReminderSuggestionGenerator,
        memoryGraphRepository: MemoryGraphRepository,
        vectorIndexUpdater: VectorIndexUpdater,
        stageTracker: IngestionStageTracker,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(
        embeddingBuilder = embeddingBuilder,
        entityHelper = entityHelper,
        categoryHelper = categoryHelper,
        suggestionGenerator = suggestionGenerator,
        memoryGraphRepository = memoryGraphRepository,
        vectorIndexUpdater = vectorIndexUpdater,
        stageTracker = stageTracker,
        graphDebounceMs = DEFAULT_GRAPH_DEBOUNCE_MS,
        dispatcher = ioDispatcher,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val graphMutex = Mutex()
    private val pendingGraphIds = LinkedHashSet<String>()
    private var pendingGraphJob: Job? = null

    internal suspend fun buildArtifacts(
        screenshotId: String,
        doc: OcrDocument,
        visualAnalysis: VisualAnalysisResult? = null,
        onStage: suspend (IngestionStage) -> Unit = {},
    ): PostOcrStageArtifacts {
        val visualTokensList = buildList {
            visualAnalysis?.visualLabels?.let { addAll(it) }
            visualAnalysis?.dominantColors?.let { addAll(it) }
            if (visualAnalysis?.barcodeEntities?.isNotEmpty() == true) {
                add("qr")
                add("barcode")
            }
        }
        val visualSentence = if (visualAnalysis == null) {
            null
        } else {
            val parts = listOfNotNull(
                visualAnalysis.visualLabels.takeIf { it.isNotEmpty() }?.joinToString(", "),
                visualAnalysis.dominantColors.takeIf { it.isNotEmpty() }?.joinToString(", "),
            )
            parts.takeIf { it.isNotEmpty() }?.joinToString(". ")
        }

        val entityArtifacts = entityHelper.extractAndPrepare(
            document = doc,
            extraEntities = visualAnalysis?.barcodeEntities.orEmpty(),
        )
        onStage(IngestionStage.ENTITIES_DONE)

        val embeddingResult = embeddingBuilder.buildEmbeddings(screenshotId, doc, visualSentence)
        onStage(IngestionStage.EMBEDDED)

        val classification = categoryHelper.classifyRespectingLocks(
            screenshotId = screenshotId,
            document = doc,
            entities = entityArtifacts.domainEntities,
        )
        onStage(IngestionStage.CLASSIFIED)

        return PostOcrStageArtifacts(
            embeddings = embeddingResult,
            entities = entityArtifacts,
            classification = classification,
            ftsVisualTokens = visualTokensList.distinct().joinToString(" "),
        )
    }

    internal suspend fun buildOptionalVisionVectors(
        screenshotId: String,
        bitmap: Bitmap,
    ): Pair<ModelProvenance, List<MemoryVectorChunk>>? = embeddingBuilder.buildVisionVector(screenshotId, bitmap)

    internal suspend fun publishVectorsAndFollowUp(
        screenshotId: String,
        doc: OcrDocument,
        artifacts: PostOcrStageArtifacts,
        visionPayload: Pair<ModelProvenance, List<MemoryVectorChunk>>? = null,
    ) {
        if (artifacts.embeddings.succeeded && artifacts.embeddings.entities.isNotEmpty()) {
            vectorIndexUpdater?.upsertMemoryVectors(
                provenance = embeddingBuilder.activeProvenance,
                memoryId = screenshotId,
                chunks = embeddingBuilder.toMemoryVectorChunks(screenshotId, artifacts.embeddings.entities),
            )
        }
        if (visionPayload != null && visionPayload.second.isNotEmpty()) {
            vectorIndexUpdater?.upsertMemoryVectors(
                provenance = visionPayload.first,
                memoryId = screenshotId,
                chunks = visionPayload.second,
            )
        }
        runFollowUpTasks(screenshotId, doc, artifacts)
    }

    internal suspend fun runFollowUpTasks(screenshotId: String, doc: OcrDocument, artifacts: PostOcrStageArtifacts) {
        suggestionGenerator.saveSuggestionsForScreenshot(
            screenshotId = screenshotId,
            document = doc,
            entities = artifacts.entities.domainEntities,
            isSensitive = artifacts.classification.isSensitive,
        )
        scheduleGraphRecompute(screenshotId)
    }

    private suspend fun scheduleGraphRecompute(screenshotId: String) {
        if (graphDebounceMs <= 0L) {
            graphMutex.withLock { pendingGraphIds.add(screenshotId) }
            executeGraphRecompute()
            return
        }
        graphMutex.withLock {
            pendingGraphIds.add(screenshotId)
            pendingGraphJob?.cancel()
            pendingGraphJob = scope.launch {
                delay(graphDebounceMs)
                executeGraphRecompute()
            }
        }
    }

    private suspend fun executeGraphRecompute() {
        val settledIds = graphMutex.withLock {
            pendingGraphIds.toList().also { pendingGraphIds.clear() }
        }
        if (settledIds.isEmpty()) return
        val result = memoryGraphRepository.recomputeClusters()
        if (result !is com.recall.app.core.model.AppResult.Failure) {
            settledIds.forEach { id ->
                stageTracker?.recordStage(id, IngestionStage.GRAPH_UPDATED)
            }
        }
    }

    internal suspend fun flushPendingGraphRecomputeForTest() {
        val activeJob = graphMutex.withLock { pendingGraphJob }
        activeJob?.cancel()
        executeGraphRecompute()
    }

    companion object {
        const val DEFAULT_GRAPH_DEBOUNCE_MS = 2_500L
    }
}
