package com.recall.app.core.media

import android.graphics.Bitmap
import com.recall.app.core.ai.TextChunker
import com.recall.app.core.ai.TextEmbedder
import com.recall.app.core.ai.VisionEmbeddingProvider
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.OcrBlockEntity
import com.recall.app.core.database.entity.OcrDocumentEntity
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.BlockRegionRole
import com.recall.app.core.model.DocumentLayoutType
import com.recall.app.core.model.MemoryVectorChunk
import com.recall.app.core.model.ModelProvenance
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared generator translating [OcrDocument] chunks into L2-normalized Int8 Room [EmbeddingEntity] rows.
 */
@Singleton
class ScreenshotEmbeddingBuilder(
    private val visionEmbeddingProvider: VisionEmbeddingProvider?,
    private val textEmbedder: TextEmbedder,
    private val logger: RecallLogger,
) {
    @Inject
    constructor(
        textEmbedder: TextEmbedder,
        logger: RecallLogger,
        visionEmbeddingProvider: VisionEmbeddingProvider,
    ) : this(visionEmbeddingProvider, textEmbedder, logger)

    constructor(
        textEmbedder: TextEmbedder,
        logger: RecallLogger,
    ) : this(null, textEmbedder, logger)
    data class EmbeddingBuildResult(
        val entities: List<EmbeddingEntity>,
        val appliedModelVersion: Int,
        val succeeded: Boolean,
    )

    val targetModelVersion: Int
        get() = textEmbedder.modelVersion

    val activeProvenance: ModelProvenance
        get() = ModelProvenance(
            modelId = textEmbedder.modelId,
            modelVersion = textEmbedder.modelVersion,
            dimension = textEmbedder.dimension,
        )

    val activeVisionProvenance: ModelProvenance?
        get() = visionEmbeddingProvider?.activeProvenance()

    suspend fun buildVisionVector(
        screenshotId: String,
        bitmap: Bitmap,
    ): Pair<ModelProvenance, List<MemoryVectorChunk>>? {
        val provider = visionEmbeddingProvider ?: return null
        val provenance = provider.activeProvenance() ?: return null
        return when (val emb = provider.embedImage(bitmap)) {
            is AppResult.Success -> {
                val normalized = VectorBlobCodec.l2Normalize(emb.value)
                val quantized = VectorBlobCodec.quantizeInt8(normalized)
                if (quantized.bytes.isEmpty()) return null
                provenance to listOf(
                    MemoryVectorChunk(
                        memoryId = screenshotId,
                        chunkIndex = VISION_SEMANTIC_CHUNK_INDEX,
                        blockId = null,
                        quantized = quantized.bytes,
                        scale = quantized.scale,
                    ),
                )
            }
            is AppResult.Failure -> {
                logger.w(TAG, "Optional vision embedding failed for $screenshotId (${emb.error::class.simpleName})")
                null
            }
        }
    }

    fun toMemoryVectorChunks(screenshotId: String, entities: List<EmbeddingEntity>): List<MemoryVectorChunk> =
        entities.map { entity ->
            MemoryVectorChunk(
                memoryId = screenshotId,
                chunkIndex = entity.chunkIndex,
                blockId = entity.blockId,
                quantized = entity.vectorBlob,
                scale = entity.scale,
            )
        }

    suspend fun buildEmbeddings(
        screenshotId: String,
        document: OcrDocument,
        visualContextText: String? = null,
    ): EmbeddingBuildResult {
        val textChunks = TextChunker.buildChunks(document)
        val visualChunk = visualContextText?.trim()?.takeIf { it.isNotBlank() }?.let {
            TextChunker.TextChunk(
                chunkIndex = VISUAL_CHUNK_INDEX,
                blockId = null,
                text = it,
            )
        }
        val chunks = if (visualChunk != null) textChunks + visualChunk else textChunks
        if (chunks.isEmpty()) {
            return EmbeddingBuildResult(
                entities = emptyList(),
                appliedModelVersion = textEmbedder.modelVersion,
                succeeded = true,
            )
        }

        return when (val result = textEmbedder.embedBatch(chunks.map { it.text })) {
            is AppResult.Success -> {
                val entities = chunks.zip(result.value).mapNotNull { (chunk, rawVector) ->
                    val normalized = VectorBlobCodec.l2Normalize(rawVector)
                    val quantized = VectorBlobCodec.quantizeInt8(normalized)
                    if (quantized.bytes.isEmpty()) return@mapNotNull null
                    EmbeddingEntity(
                        id = "${screenshotId}_c${chunk.chunkIndex}",
                        screenshotId = screenshotId,
                        chunkIndex = chunk.chunkIndex,
                        blockId = chunk.blockId,
                        modelId = textEmbedder.modelId,
                        modelVersion = textEmbedder.modelVersion,
                        dimension = textEmbedder.dimension,
                        quantization = QUANTIZATION_INT8_L2,
                        scale = quantized.scale,
                        vectorBlob = quantized.bytes,
                    )
                }
                EmbeddingBuildResult(
                    entities = entities,
                    appliedModelVersion = textEmbedder.modelVersion,
                    succeeded = true,
                )
            }

            is AppResult.Failure -> {
                logger.w(TAG, "Embedding failed for $screenshotId (${result.error::class.simpleName})")
                EmbeddingBuildResult(
                    entities = emptyList(),
                    appliedModelVersion = 0,
                    succeeded = false,
                )
            }
        }
    }

    fun toDomainOcrDocument(doc: OcrDocumentEntity, blocks: List<OcrBlockEntity>): OcrDocument {
        val scripts = doc.detectedScripts
            .split(',')
            .mapNotNull { token -> runCatching { OcrScript.valueOf(token.trim()) }.getOrNull() }
            .toSet()
        val domainBlocks = blocks.map { block ->
            val script = runCatching { OcrScript.valueOf(block.script) }.getOrDefault(OcrScript.LATIN)
            val role = runCatching { BlockRegionRole.valueOf(block.regionRole) }.getOrDefault(BlockRegionRole.UNKNOWN)
            val left = block.leftNorm.coerceIn(0f, 1f)
            val top = block.topNorm.coerceIn(0f, 1f)
            val right = block.rightNorm.coerceIn(left, 1f)
            val bottom = block.bottomNorm.coerceIn(top, 1f)
            OcrBlock(
                id = block.id,
                screenshotId = block.screenshotId,
                blockIndex = block.blockIndex,
                text = block.text,
                bounds = NormalizedRect(left = left, top = top, right = right, bottom = bottom),
                script = script,
                pageNumber = block.pageNumber,
                readingOrder = block.readingOrder,
                regionRole = role,
            )
        }
        val layoutType = runCatching { DocumentLayoutType.valueOf(doc.layoutType) }
            .getOrDefault(DocumentLayoutType.UNKNOWN)
        return OcrDocument(
            screenshotId = doc.screenshotId,
            rawText = doc.rawText,
            normalizedText = doc.normalizedText,
            detectedScripts = scripts,
            blocks = domainBlocks,
            engineVersion = doc.ocrEngineVersion,
            processedAtMs = doc.processedAtMs,
            layoutType = layoutType,
        )
    }

    companion object {
        const val QUANTIZATION_INT8_L2 = "INT8_L2"
        private const val VISUAL_CHUNK_INDEX = -2
        private const val VISION_SEMANTIC_CHUNK_INDEX = -3
        private const val TAG = "ScreenshotEmbedBuild"
    }
}
