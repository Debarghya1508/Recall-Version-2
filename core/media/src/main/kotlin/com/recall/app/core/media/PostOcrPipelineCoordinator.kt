package com.recall.app.core.media

import com.recall.app.core.ai.VisualAnalysisResult
import com.recall.app.core.model.MemoryGraphRepository
import com.recall.app.core.model.OcrDocument
import javax.inject.Inject
import javax.inject.Singleton

internal data class PostOcrStageArtifacts(
    val embeddings: ScreenshotEmbeddingBuilder.EmbeddingBuildResult,
    val entities: ScreenshotEntityHelper.EntityArtifacts,
    val classification: ScreenshotCategoryHelper.ClassificationArtifacts,
    val ftsVisualTokens: String = "",
)

/**
 * Coordinates embedding generation, entity extraction, category classification,
 * reminder suggestion creation, and Connected Memories updates after OCR completes.
 */
@Singleton
class PostOcrPipelineCoordinator @Inject constructor(
    private val embeddingBuilder: ScreenshotEmbeddingBuilder,
    private val entityHelper: ScreenshotEntityHelper,
    private val categoryHelper: ScreenshotCategoryHelper,
    private val suggestionGenerator: ReminderSuggestionGenerator,
    private val memoryGraphRepository: MemoryGraphRepository,
) {
    internal suspend fun buildArtifacts(
        screenshotId: String,
        doc: OcrDocument,
        visualAnalysis: VisualAnalysisResult? = null,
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
                visualAnalysis.visualLabels.takeIf { it.isNotEmpty() }?.joinToString(", ") { it },
                visualAnalysis.dominantColors.takeIf { it.isNotEmpty() }?.joinToString(", ") { it },
            )
            parts.takeIf { it.isNotEmpty() }?.joinToString(". ")
        }
        val embeddingResult = embeddingBuilder.buildEmbeddings(screenshotId, doc, visualSentence)
        val entityArtifacts = entityHelper.extractAndPrepare(
            document = doc,
            extraEntities = visualAnalysis?.barcodeEntities.orEmpty(),
        )
        val classification = categoryHelper.classifyRespectingLocks(
            screenshotId = screenshotId,
            document = doc,
            entities = entityArtifacts.domainEntities,
        )
        return PostOcrStageArtifacts(
            embeddings = embeddingResult,
            entities = entityArtifacts,
            classification = classification,
            ftsVisualTokens = visualTokensList.distinct().joinToString(" "),
        )
    }

    internal suspend fun runFollowUpTasks(screenshotId: String, doc: OcrDocument, artifacts: PostOcrStageArtifacts) {
        suggestionGenerator.saveSuggestionsForScreenshot(
            screenshotId = screenshotId,
            document = doc,
            entities = artifacts.entities.domainEntities,
            isSensitive = artifacts.classification.isSensitive,
        )
        memoryGraphRepository.recomputeClusters()
    }
}
