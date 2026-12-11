package com.recall.app.core.media

import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.database.entity.CollectionEntity
import com.recall.app.core.database.entity.ScreenshotCategoryCrossRef
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.CollectionRepository
import com.recall.app.core.model.CollectionWithCount
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.model.SmartCategory
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class CollectionRepositoryImpl @Inject constructor(
    private val collectionDao: CollectionDao,
    private val categoryHelper: ScreenshotCategoryHelper,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : CollectionRepository {

    override fun observeCollections(): Flow<List<CollectionWithCount>> =
        collectionDao.observeCollectionsWithCounts().map { rows ->
            if (rows.isEmpty()) {
                SmartCategory.entries.map { cat ->
                    CollectionWithCount(
                        id = cat.collectionId,
                        name = cat.displayName,
                        isSystem = true,
                        isSensitiveMasked = cat.isSensitiveByDefault,
                        itemCount = 0,
                    )
                }
            } else {
                rows.map { row ->
                    CollectionWithCount(
                        id = row.id,
                        name = row.name,
                        isSystem = row.isSystem,
                        isSensitiveMasked = row.isSensitiveMasked,
                        itemCount = row.itemCount,
                    )
                }
            }
        }

    override fun observeFavoritesCount(): Flow<Int> = collectionDao.observeFavoritesCount()

    override fun observeCollectionName(collectionId: String): Flow<String> =
        if (collectionId == CollectionRepository.FAVORITES_COLLECTION_ID) {
            kotlinx.coroutines.flow.flowOf("Favorites")
        } else {
            collectionDao.observeCollection(collectionId).map { entity ->
                entity?.name
                    ?: SmartCategory.entries.firstOrNull { it.collectionId == collectionId }?.displayName
                    ?: collectionId
            }
        }

    override fun observeScreenshotsInCollection(collectionId: String): Flow<List<ScreenshotSummary>> {
        val systemCategory = SmartCategory.entries.firstOrNull { it.collectionId == collectionId }
        val cats = systemCategory?.let(::listOf) ?: emptyList()
        return if (collectionId == CollectionRepository.FAVORITES_COLLECTION_ID) {
            observeFavoriteScreenshots()
        } else {
            collectionDao.observeScreenshotsInCollection(collectionId).map { rows ->
                rows.map { it.toSummary(cats) }
            }
        }
    }

    override fun observeFavoriteScreenshots(): Flow<List<ScreenshotSummary>> =
        collectionDao.observeFavoriteScreenshots().map { rows ->
            rows.map { it.toSummary() }
        }

    override suspend fun getCategoryIdsForScreenshot(screenshotId: String): AppResult<List<String>> =
        withContext(ioDispatcher) {
            runCatching {
                AppResult.Success(collectionDao.findCategoryIdsForScreenshot(screenshotId))
            }.getOrElse { error ->
                logger.e(TAG, "getCategoryIdsForScreenshot failed", error)
                AppResult.Failure(AppError.StorageIo("Unable to load categories"))
            }
        }

    override suspend fun updateScreenshotCategories(screenshotId: String, categoryIds: List<String>): AppResult<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                categoryHelper.ensureDefaultCollections()
                val normalizedIds = categoryIds
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .ifEmpty { listOf(SmartCategory.MISCELLANEOUS.collectionId) }

                val refs = normalizedIds.map { catId ->
                    ScreenshotCategoryCrossRef(
                        screenshotId = screenshotId,
                        collectionId = catId,
                        confidence = 1.0f,
                        isUserLocked = true,
                    )
                }
                val isSensitive = SmartCategory.SENSITIVE_INFO.collectionId in normalizedIds
                val labels = collectionDao.findCollectionNamesByIds(normalizedIds).joinToString(" ")
                collectionDao.setManualCategories(
                    screenshotId = screenshotId,
                    refs = refs,
                    isSensitive = isSensitive,
                    labels = labels,
                )
                AppResult.Success(Unit)
            }.getOrElse { error ->
                logger.e(TAG, "updateScreenshotCategories failed", error)
                AppResult.Failure(AppError.StorageIo("Unable to update screenshot categories"))
            }
        }

    override suspend fun createCustomCollection(name: String): AppResult<String> = withContext(ioDispatcher) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            return@withContext AppResult.Failure(AppError.Validation("Collection name cannot be empty"))
        }
        runCatching {
            categoryHelper.ensureDefaultCollections()
            val existing = collectionDao.findCollectionByName(trimmed)
            if (existing != null) {
                return@withContext AppResult.Failure(
                    AppError.Validation("A collection named \"$trimmed\" already exists"),
                )
            }
            val id = "usr_${UUID.randomUUID().toString().replace("-", "").take(10)}"
            collectionDao.upsertCollection(
                CollectionEntity(
                    id = id,
                    name = trimmed,
                    isSystem = false,
                    isSensitiveMasked = false,
                    sortOrder = 100,
                ),
            )
            AppResult.Success(id)
        }.getOrElse { error ->
            logger.e(TAG, "createCustomCollection failed", error)
            AppResult.Failure(AppError.StorageIo("Unable to create collection"))
        }
    }

    override suspend fun deleteCustomCollection(collectionId: String): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            collectionDao.deleteCustomCollection(collectionId)
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "deleteCustomCollection failed", error)
            AppResult.Failure(AppError.StorageIo("Unable to delete collection"))
        }
    }

    override suspend fun toggleFavorite(screenshotId: String): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            collectionDao.toggleFavoriteFlag(screenshotId)
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "toggleFavorite failed", error)
            AppResult.Failure(AppError.StorageIo("Unable to toggle favorite"))
        }
    }

    companion object {
        private const val TAG = "CollectionRepo"
    }
}
