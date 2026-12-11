package com.recall.app.core.media

import com.recall.app.core.ai.CategoryClassifier
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.database.entity.CollectionEntity
import com.recall.app.core.database.entity.ScreenshotCategoryCrossRef
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.SmartCategory
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared classification helper bridging [CategoryClassifier], Room `collections` FK seeding,
 * and manual `is_user_locked` category override preservation.
 */
@Singleton
class ScreenshotCategoryHelper @Inject constructor(
    private val categoryClassifier: CategoryClassifier,
    private val collectionDao: CollectionDao,
) {
    data class ClassificationArtifacts(
        val crossRefsToInsert: List<ScreenshotCategoryCrossRef>,
        val isSensitive: Boolean,
        val ftsCollectionLabels: String,
    )

    suspend fun classifyRespectingLocks(
        screenshotId: String,
        document: OcrDocument,
        entities: List<ExtractedEntity> = emptyList(),
    ): ClassificationArtifacts {
        ensureDefaultCollections()
        val lockedIds = collectionDao.findLockedCategoryIds(screenshotId)
        if (lockedIds.isNotEmpty()) {
            val isSensitive = SmartCategory.SENSITIVE_INFO.collectionId in lockedIds
            val labels = collectionDao.findCollectionNamesByIds(lockedIds).joinToString(" ")
            return ClassificationArtifacts(
                crossRefsToInsert = emptyList(),
                isSensitive = isSensitive,
                ftsCollectionLabels = labels,
            )
        }

        val predicted = categoryClassifier.classify(document, entities)
        val crossRefs = predicted.entries.map { (cat, confidence) ->
            ScreenshotCategoryCrossRef(
                screenshotId = screenshotId,
                collectionId = cat.collectionId,
                confidence = confidence,
                isUserLocked = false,
            )
        }
        val isSensitive = SmartCategory.SENSITIVE_INFO in predicted
        val labels = predicted.keys.joinToString(" ") { it.displayName }
        return ClassificationArtifacts(
            crossRefsToInsert = crossRefs,
            isSensitive = isSensitive,
            ftsCollectionLabels = labels,
        )
    }

    internal suspend fun ensureDefaultCollections() {
        val defaults = SmartCategory.entries.mapIndexed { index, cat ->
            CollectionEntity(
                id = cat.collectionId,
                name = cat.displayName,
                isSystem = true,
                isSensitiveMasked = cat.isSensitiveByDefault,
                sortOrder = index,
            )
        }
        collectionDao.insertDefaultCollections(defaults)
    }
}
