package com.recall.app.core.retrieval

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.recall.app.core.ai.PerceptualHasher
import com.recall.app.core.common.DefaultDispatcher
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.CleanupHashSourceRow
import com.recall.app.core.database.dao.CleanupScreenshotRow
import com.recall.app.core.database.dao.DuplicateDao
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.DuplicateGroupEntity
import com.recall.app.core.database.entity.DuplicateGroupMemberCrossRef
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.CleanupCandidateItem
import com.recall.app.core.model.CleanupGroupType
import com.recall.app.core.model.CleanupOverview
import com.recall.app.core.model.CleanupResult
import com.recall.app.core.model.ClutterItem
import com.recall.app.core.model.DuplicateCluster
import com.recall.app.core.model.DuplicateRepository
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.ScreenshotRepository
import com.recall.app.core.model.ScreenshotSummary
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext

/**
 * Coordinates perceptual hash backfill, duplicate/clutter detection, dismissal persistence,
 * and user-confirmed deletion delegation for Recall Clean (`Module 11`).
 */
@Singleton
class DuplicateRepositoryImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val duplicateDao: DuplicateDao,
    private val searchDao: SearchDao,
    private val screenshotRepository: ScreenshotRepository,
    private val perceptualHasher: PerceptualHasher,
    private val timeProvider: TimeProvider,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
) : DuplicateRepository {

    override fun observeCleanupOverview(includeSensitive: Boolean): Flow<CleanupOverview> = combine(
        duplicateDao.observeActiveGroups(),
        duplicateDao.observeAllGroupMembers(),
        duplicateDao.observeCleanupRows(includeSensitive),
    ) { groups, members, rows ->
        Triple(groups, members, rows)
    }.mapLatest { (groups, members, rows) ->
        withContext(ioDispatcher) {
            buildOverview(groups, members, rows, includeSensitive)
        }
    }

    override suspend fun scanDuplicatesAndClutter(includeSensitive: Boolean): AppResult<Int> =
        withContext(ioDispatcher) {
            runCatching {
                backfillMissingHashes()
                val rows = duplicateDao.loadCleanupRows(includeSensitive)
                val nodes = hydrateNodes(rows, includeSensitive)
                val dismissedIds = duplicateDao.findDismissedGroupIds().toSet()

                val detected = withContext(defaultDispatcher) {
                    DuplicateFinder.findDuplicateGroups(nodes, dismissedIds)
                }

                val groupEntities = detected.map { grp ->
                    DuplicateGroupEntity(id = grp.id, groupType = grp.groupType.name, dismissed = false)
                }
                val memberRefs = detected.flatMap { grp ->
                    grp.members.map { m ->
                        DuplicateGroupMemberCrossRef(
                            groupId = grp.id,
                            screenshotId = m.screenshotId,
                            isRecommendedKeep = m.isRecommendedKeep,
                            similarityScore = m.similarityScore,
                        )
                    }
                }
                duplicateDao.replaceActiveGroups(groupEntities, memberRefs)
                AppResult.Success(groupEntities.size)
            }.getOrElse { error ->
                logger.e(TAG, "Failed scanning duplicates", error)
                AppResult.Failure(AppError.Unexpected("Unable to scan duplicates"))
            }
        }

    override suspend fun dismissGroup(groupId: String): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            duplicateDao.dismissGroup(groupId)
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "Failed dismissing duplicate group $groupId", error)
            AppResult.Failure(AppError.StorageIo("Unable to dismiss duplicate group"))
        }
    }

    override suspend fun markDeleteCandidates(ids: List<String>, deleteSystemMedia: Boolean): AppResult<CleanupResult> =
        screenshotRepository.deleteScreenshots(ids, deleteSystemMedia)

    private suspend fun buildOverview(
        groups: List<DuplicateGroupEntity>,
        members: List<DuplicateGroupMemberCrossRef>,
        rows: List<CleanupScreenshotRow>,
        includeSensitive: Boolean,
    ): CleanupOverview {
        val rowById = rows.associateBy { it.id }
        val membersByGroup = members.groupBy { it.groupId }

        val mappedGroups = groups.mapNotNull { group ->
            mapDuplicateGroup(group, membersByGroup[group.id].orEmpty(), rowById)
        }
        val exactGroups = mappedGroups.filter { it.groupType == CleanupGroupType.EXACT_DUPLICATE }
        val nearGroups = mappedGroups.filter { it.groupType == CleanupGroupType.NEAR_DUPLICATE }

        val nodes = hydrateNodes(rows, includeSensitive)
        val clutterList = withContext(defaultDispatcher) {
            DuplicateFinder.findClutter(nodes, timeProvider.nowEpochMs())
        }.mapNotNull { detected ->
            val row = rowById[detected.screenshotId] ?: return@mapNotNull null
            ClutterItem(
                screenshot = row.toSummary(),
                reason = detected.reason,
                ageLabel = if (detected.ageDays <= 1) "1+ day old" else "${detected.ageDays} days old",
                fileSizeBytes = row.fileSizeBytes,
            )
        }

        val duplicateSavings = mappedGroups.sumOf { it.potentialSavingsBytes }
        val clutterSavings = clutterList.sumOf { it.fileSizeBytes }
        return CleanupOverview(
            exactGroups = exactGroups,
            nearDuplicateGroups = nearGroups,
            clutterItems = clutterList,
            totalReclaimableBytes = duplicateSavings + clutterSavings,
        )
    }

    private fun mapDuplicateGroup(
        group: DuplicateGroupEntity,
        refs: List<DuplicateGroupMemberCrossRef>,
        rowById: Map<String, CleanupScreenshotRow>,
    ): DuplicateCluster? {
        val items = refs.mapNotNull { ref ->
            val row = rowById[ref.screenshotId] ?: return@mapNotNull null
            CleanupCandidateItem(
                screenshot = row.toSummary(),
                fileSizeBytes = row.fileSizeBytes,
                width = row.width,
                height = row.height,
                resolutionLabel = if (row.width > 0 && row.height > 0) "${row.width}×${row.height}" else "Unknown",
                isRecommendedKeep = ref.isRecommendedKeep,
                similarityScore = ref.similarityScore,
            )
        }
        if (items.size < 2) return null

        val type = runCatching { CleanupGroupType.valueOf(group.groupType) }
            .getOrDefault(CleanupGroupType.NEAR_DUPLICATE)
        val reason = if (type == CleanupGroupType.EXACT_DUPLICATE) {
            "Identical SHA-256 file fingerprint"
        } else {
            val pct = (items.first().similarityScore * 100).toInt().coerceIn(0, 100)
            "Visual match (~$pct% perceptual similarity)"
        }
        val savings = items.filterNot { it.isRecommendedKeep }.sumOf { it.fileSizeBytes }
        return DuplicateCluster(
            id = group.id,
            groupType = type,
            reasonSummary = reason,
            items = items,
            potentialSavingsBytes = savings,
        )
    }

    private suspend fun hydrateNodes(
        rows: List<CleanupScreenshotRow>,
        includeSensitive: Boolean,
    ): List<DuplicateCandidateNode> {
        if (rows.isEmpty()) return emptyList()
        val ids = rows.map { it.id }
        val textById = mutableMapOf<String, String>()
        val entitiesById = mutableMapOf<String, List<ExtractedEntityRow>>()

        ids.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
            searchDao.loadSearchCandidates(chunk, includeSensitive)
                .forEach { textById[it.id] = it.normalizedText }
            searchDao.loadEntitiesForScreenshots(chunk)
                .groupBy { it.screenshotId }
                .forEach { (k, v) -> entitiesById[k] = v }
        }

        return rows.map { row ->
            DuplicateCandidateNode(
                id = row.id,
                sha256 = row.sha256,
                width = row.width,
                height = row.height,
                fileSizeBytes = row.fileSizeBytes,
                capturedAtMs = row.capturedAtMs,
                contentDateMs = row.contentDateMs,
                dhash = row.dhash,
                phash = row.phash,
                isFavorite = row.isFavorite,
                isSensitive = row.isSensitive,
                mediaStatus = row.mediaStatus,
                indexingStatus = row.indexingStatus,
                entities = entitiesById[row.id].orEmpty(),
                normalizedText = textById[row.id].orEmpty(),
            )
        }
    }

    private suspend fun backfillMissingHashes() {
        val missing = duplicateDao.findRowsMissingHashes()
        missing.forEach { row ->
            val bitmap = decodeSmallBitmap(row) ?: return@forEach
            try {
                val dhash = perceptualHasher.computeDHash(bitmap)
                val phash = perceptualHasher.computePHash(bitmap)
                duplicateDao.updatePerceptualHashes(row.id, dhash, phash)
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun decodeSmallBitmap(row: CleanupHashSourceRow): Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply { inSampleSize = BACKFILL_SAMPLE_SIZE }
        val privateFile = row.privateMediaPath?.let(::File)?.takeIf { it.exists() }
        if (privateFile != null) {
            BitmapFactory.decodeFile(privateFile.absolutePath, opts)
        } else {
            val uri = row.sourceUri?.let(Uri::parse) ?: return null
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
        }
    }.getOrNull()

    private fun CleanupScreenshotRow.toSummary(): ScreenshotSummary = ScreenshotSummary(
        id = id,
        thumbnailPath = thumbnailPath,
        sourceUri = sourceUri,
        mediaStatus = runCatching { MediaStatus.valueOf(mediaStatus) }.getOrDefault(MediaStatus.AVAILABLE),
        indexingStatus = runCatching { IndexingStatus.valueOf(indexingStatus) }.getOrDefault(IndexingStatus.INDEXED),
        capturedAtMs = capturedAtMs,
        contentDateMs = contentDateMs,
        isFavorite = isFavorite,
        isSensitive = isSensitive,
        isDemo = isDemo,
        categories = emptyList(),
    )

    private companion object {
        const val TAG = "DuplicateRepo"
        const val SQLITE_BIND_CHUNK = 500
        const val BACKFILL_SAMPLE_SIZE = 4
    }
}
