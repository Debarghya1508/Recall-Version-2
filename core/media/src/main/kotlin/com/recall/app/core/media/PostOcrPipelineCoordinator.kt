package com.recall.app.core.media

import com.recall.app.core.model.MemoryGraphRepository
import com.recall.app.core.model.OcrDocument
import javax.inject.Inject
import javax.inject.Singleton

internal data class PostOcrStageArtifacts(
    val embeddings: ScreenshotEmbeddingBuilder.EmbeddingBuildResult,
    val entities: ScreenshotEntityHelper.EntityArtifacts,
    val classification: ScreenshotCategoryHelper.ClassificationArtifacts,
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
    internal suspend fun buildArtifacts(screenshotId: String, doc: OcrDocument): PostOcrStageArtifacts {
        val embeddingResult = embeddingBuilder.buildEmbeddings(screenshotId, doc)
        val entityArtifacts = entityHelper.extractAndPrepare(doc)
        val classification = categoryHelper.classifyRespectingLocks(
            screenshotId = screenshotId,
            document = doc,
            entities = entityArtifacts.domainEntities,
        )
        return PostOcrStageArtifacts(embeddingResult, entityArtifacts, classification)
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
