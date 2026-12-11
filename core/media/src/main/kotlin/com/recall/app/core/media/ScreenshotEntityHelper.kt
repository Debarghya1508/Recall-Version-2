package com.recall.app.core.media

import com.recall.app.core.ai.EntityExtractor
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrDocument
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared entity extraction and DB persistence adapter used across indexing and backfill workers.
 */
@Singleton
class ScreenshotEntityHelper @Inject constructor(private val entityExtractor: EntityExtractor) {
    data class EntityArtifacts(
        val domainEntities: List<ExtractedEntity>,
        val rows: List<ExtractedEntityRow>,
        val contentDateMs: Long?,
        val ftsEntityTokens: String,
    )

    fun extractAndPrepare(document: OcrDocument, extraEntities: List<ExtractedEntity> = emptyList()): EntityArtifacts {
        val domainEntities = (extraEntities + entityExtractor.extract(document))
            .distinctBy { it.id }
        val rows = domainEntities.map { it.toEntityRow() }
        val contentDateMs = domainEntities
            .filter { it.epochMs != null && (it.type == EntityType.DEADLINE || it.type == EntityType.DATE_TIME) }
            .sortedWith(compareBy<ExtractedEntity> { it.type != EntityType.DEADLINE }.thenBy { it.epochMs })
            .firstOrNull()
            ?.epochMs
        val entityTokens = domainEntities
            .flatMap { listOf(it.rawValue, it.normalizedValue) }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")
        return EntityArtifacts(
            domainEntities = domainEntities,
            rows = rows,
            contentDateMs = contentDateMs,
            ftsEntityTokens = entityTokens,
        )
    }
}

internal fun ExtractedEntity.toEntityRow(): ExtractedEntityRow = ExtractedEntityRow(
    id = id,
    screenshotId = screenshotId,
    blockId = blockId,
    entityType = type.name,
    rawValue = rawValue,
    normalizedValue = normalizedValue,
    numericValue = numericValue,
    currency = currency,
    epochMs = epochMs,
    confidence = confidence.name,
    leftNorm = bounds?.left,
    topNorm = bounds?.top,
    rightNorm = bounds?.right,
    bottomNorm = bounds?.bottom,
)

internal fun ExtractedEntityRow.toDomainModel(): ExtractedEntity {
    val box = toNormalizedRectOrNull(leftNorm, topNorm, rightNorm, bottomNorm)
    return ExtractedEntity(
        id = id,
        screenshotId = screenshotId,
        blockId = blockId,
        type = runCatching { EntityType.valueOf(entityType) }.getOrDefault(EntityType.ORG),
        rawValue = rawValue,
        normalizedValue = normalizedValue,
        numericValue = numericValue,
        currency = currency,
        epochMs = epochMs,
        confidence = runCatching { ConfidenceLevel.valueOf(confidence) }.getOrDefault(ConfidenceLevel.LOW),
        bounds = box,
    )
}

private fun toNormalizedRectOrNull(l: Float?, t: Float?, r: Float?, b: Float?): NormalizedRect? {
    if (l == null || t == null) return null
    if (r == null || b == null) return null
    val left = l.coerceIn(0f, 1f)
    val top = t.coerceIn(0f, 1f)
    return NormalizedRect(
        left = left,
        top = top,
        right = r.coerceIn(left, 1f),
        bottom = b.coerceIn(top, 1f),
    )
}
