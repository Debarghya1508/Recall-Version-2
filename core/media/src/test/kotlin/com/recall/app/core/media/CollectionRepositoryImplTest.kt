package com.recall.app.core.media

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.ai.RuleHybridCategoryClassifier
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.CollectionCountRow
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.database.entity.CollectionEntity
import com.recall.app.core.database.entity.ScreenshotCategoryCrossRef
import com.recall.app.core.database.entity.ScreenshotEntity
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import com.recall.app.core.model.SmartCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

class CollectionRepositoryImplTest {

    private class FakeLogger : RecallLogger {
        override fun d(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, throwable: Throwable?) = Unit
        override fun e(tag: String, message: String, throwable: Throwable?) = Unit
    }

    private class InMemoryCollectionDao : CollectionDao {
        val collections = LinkedHashMap<String, CollectionEntity>()
        val crossRefs = mutableListOf<ScreenshotCategoryCrossRef>()
        val sensitiveByShot = HashMap<String, Boolean>()
        val favoriteByShot = HashMap<String, Boolean>()
        val ftsLabelsByShot = HashMap<String, String>()

        override fun observeCollectionsWithCounts(): Flow<List<CollectionCountRow>> = flowOf(emptyList())
        override suspend fun insertDefaultCollections(collections: List<CollectionEntity>) {
            collections.forEach { this.collections.putIfAbsent(it.id, it) }
        }
        override suspend fun upsertCollection(collection: CollectionEntity) {
            collections[collection.id] = collection
        }
        override fun observeFavoritesCount(): Flow<Int> = MutableStateFlow(favoriteByShot.values.count { it })
        override fun observeCollection(collectionId: String): Flow<CollectionEntity?> =
            flowOf(collections[collectionId])
        override suspend fun findCollectionByName(name: String): CollectionEntity? =
            collections.values.firstOrNull { it.name.equals(name, ignoreCase = true) }
        override suspend fun findCollectionNamesByIds(ids: List<String>): List<String> =
            ids.mapNotNull { collections[it]?.name }
        override fun observeScreenshotsInCollection(collectionId: String): Flow<List<ScreenshotEntity>> =
            flowOf(emptyList())
        override fun observeFavoriteScreenshots(): Flow<List<ScreenshotEntity>> = flowOf(emptyList())
        override fun observeCategoryIdsForScreenshot(screenshotId: String): Flow<List<String>> = flowOf(emptyList())
        override suspend fun findCategoryIdsForScreenshot(screenshotId: String): List<String> =
            crossRefs.filter { it.screenshotId == screenshotId }.map { it.collectionId }
        override suspend fun findLockedCategoryIds(screenshotId: String): List<String> =
            crossRefs.filter { it.screenshotId == screenshotId && it.isUserLocked }.map { it.collectionId }
        override suspend fun findIndexedIdsWithoutCategories(): List<String> = emptyList()
        override suspend fun toggleFavoriteFlag(screenshotId: String) {
            favoriteByShot[screenshotId] = !(favoriteByShot[screenshotId] ?: false)
        }
        override suspend fun updateSensitiveFlag(screenshotId: String, isSensitive: Boolean) {
            sensitiveByShot[screenshotId] = isSensitive
        }
        override suspend fun deleteAllCategoriesForScreenshot(screenshotId: String) {
            crossRefs.removeAll { it.screenshotId == screenshotId }
        }
        override suspend fun deleteUnlockedCategoriesForScreenshot(screenshotId: String) {
            crossRefs.removeAll { it.screenshotId == screenshotId && !it.isUserLocked }
        }
        override suspend fun insertCategoryCrossRefs(refs: List<ScreenshotCategoryCrossRef>) {
            refs.forEach { incoming ->
                crossRefs.removeAll {
                    it.screenshotId == incoming.screenshotId && it.collectionId == incoming.collectionId
                }
                crossRefs.add(incoming)
            }
        }
        override suspend fun deleteCustomCollection(collectionId: String): Int =
            if (collections[collectionId]?.isSystem == false) {
                collections.remove(collectionId)
                1
            } else {
                0
            }
        override suspend fun updateFtsCollectionLabels(screenshotId: String, labels: String) {
            ftsLabelsByShot[screenshotId] = labels
        }
        override suspend fun setManualCategories(
            screenshotId: String,
            refs: List<ScreenshotCategoryCrossRef>,
            isSensitive: Boolean,
            labels: String,
        ) {
            deleteAllCategoriesForScreenshot(screenshotId)
            insertCategoryCrossRefs(refs)
            updateSensitiveFlag(screenshotId, isSensitive)
            updateFtsCollectionLabels(screenshotId, labels)
        }
        override suspend fun applyAutoCategoriesIfUnlocked(
            screenshotId: String,
            refs: List<ScreenshotCategoryCrossRef>,
            isSensitive: Boolean,
            labels: String,
        ) {
            if (findLockedCategoryIds(screenshotId).isNotEmpty()) return
            deleteUnlockedCategoriesForScreenshot(screenshotId)
            insertCategoryCrossRefs(refs)
            updateSensitiveFlag(screenshotId, isSensitive)
            updateFtsCollectionLabels(screenshotId, labels)
        }
    }

    @Test
    fun `custom collection creation validates blanks and duplicates`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dao = InMemoryCollectionDao()
        val helper = ScreenshotCategoryHelper(RuleHybridCategoryClassifier(), dao)
        val repo = CollectionRepositoryImpl(dao, helper, FakeLogger(), dispatcher)

        assertThat(repo.createCustomCollection("   ")).isInstanceOf(AppResult.Failure::class.java)

        val created = repo.createCustomCollection("Goa Trip")
        assertThat(created).isInstanceOf(AppResult.Success::class.java)
        val id = (created as AppResult.Success).value
        assertThat(dao.collections[id]?.isSystem).isFalse()

        val duplicate = repo.createCustomCollection("goa trip")
        assertThat(duplicate).isInstanceOf(AppResult.Failure::class.java)
    }

    @Test
    fun `manual category overrides lock selection and survive re-indexing`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dao = InMemoryCollectionDao()
        val helper = ScreenshotCategoryHelper(RuleHybridCategoryClassifier(), dao)
        val repo = CollectionRepositoryImpl(dao, helper, FakeLogger(), dispatcher)

        val updateRes = repo.updateScreenshotCategories(
            screenshotId = "shot_locked",
            categoryIds = listOf(SmartCategory.SENSITIVE_INFO.collectionId),
        )
        assertThat(updateRes).isInstanceOf(AppResult.Success::class.java)
        assertThat(dao.sensitiveByShot["shot_locked"]).isTrue()
        assertThat(dao.crossRefs.single { it.screenshotId == "shot_locked" }.isUserLocked).isTrue()

        // Simulate re-indexing with text that normally predicts TRAVEL; locked override must win.
        val doc = OcrDocument(
            screenshotId = "shot_locked",
            rawText = "IRCTC Train Ticket PNR 4829104512",
            normalizedText = "IRCTC Train Ticket PNR 4829104512",
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = emptyList(),
            engineVersion = 1,
            processedAtMs = 1L,
        )
        val outcome = helper.classifyRespectingLocks("shot_locked", doc)
        assertThat(outcome.crossRefsToInsert).isEmpty()
        assertThat(outcome.isSensitive).isTrue()
        assertThat(outcome.ftsCollectionLabels).contains("Sensitive")
    }
}
