package com.recall.app.core.retrieval

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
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
import com.recall.app.core.model.DuplicateSensitivity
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
        duplicateDao.observeDismissedGroupCount(),
    ) { groups, members, rows, dismissedCount ->
        OverviewInput(groups, members, rows, dismissedCount)
    }.mapLatest { input ->
        withContext(ioDispatcher) {
            buildOverview(
                groups = input.groups,
                members = input.members,
                rows = input.rows,
                dismissedCount = input.dismissedCount,
                includeSensitive = includeSensitive,
            )
        }
    }

    override suspend fun scanDuplicatesAndClutter(includeSensitive: Boolean): AppResult<Int> =
        scanDuplicatesAndClutter(includeSensitive, DuplicateSensitivity.BALANCED)

    override suspend fun scanDuplicatesAndClutter(
        includeSensitive: Boolean,
        sensitivity: DuplicateSensitivity,
    ): AppResult<Int> = withContext(ioDispatcher) {
        runCatching {
            backfillMissingHashes()
            val rows = duplicateDao.loadCleanupRows(includeSensitive)
            val nodes = hydrateNodes(rows, includeSensitive)
            val dismissedIds = duplicateDao.findDismissedGroupIds().toSet()

            val detected = withContext(defaultDispatcher) {
                DuplicateFinder.findDuplicateGroups(nodes, dismissedIds, sensitivity)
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

    override suspend fun restoreDismissedGroups(): AppResult<Int> = withContext(ioDispatcher) {
        runCatching {
            val restored = duplicateDao.restoreDismissedGroups()
            AppResult.Success(restored)
        }.getOrElse { error ->
            logger.e(TAG, "Failed restoring dismissed duplicate groups", error)
            AppResult.Failure(AppError.StorageIo("Unable to restore dismissed groups"))
        }
    }

    override suspend fun markDeleteCandidates(ids: List<String>, deleteSystemMedia: Boolean): AppResult<CleanupResult> =
        screenshotRepository.deleteScreenshots(ids, deleteSystemMedia)

    private data class OverviewInput(
        val groups: List<DuplicateGroupEntity>,
        val members: List<DuplicateGroupMemberCrossRef>,
        val rows: List<CleanupScreenshotRow>,
        val dismissedCount: Int,
    )

    private suspend fun buildOverview(
        groups: List<DuplicateGroupEntity>,
        members: List<DuplicateGroupMemberCrossRef>,
        rows: List<CleanupScreenshotRow>,
        dismissedCount: Int,
        includeSensitive: Boolean,
    ): CleanupOverview {
        val rowById = rows.associateBy { it.id }
        val membersByGroup = members.groupBy { it.groupId }
        val nodes = hydrateNodes(rows, includeSensitive)
        val excerptById = nodes.associate { node ->
            node.id to node.normalizedText.take(160).takeIf { it.isNotBlank() && !node.isSensitive }
        }

        val mappedGroups = groups.mapNotNull { group ->
            mapDuplicateGroup(group, membersByGroup[group.id].orEmpty(), rowById, excerptById)
        }
        val exactGroups = mappedGroups.filter { it.groupType == CleanupGroupType.EXACT_DUPLICATE }
        val nearGroups = mappedGroups.filter { it.groupType == CleanupGroupType.NEAR_DUPLICATE }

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
            dismissedGroupCount = dismissedCount,
        )
    }

    private fun mapDuplicateGroup(
        group: DuplicateGroupEntity,
        refs: List<DuplicateGroupMemberCrossRef>,
        rowById: Map<String, CleanupScreenshotRow>,
        excerptById: Map<String, String?>,
    ): DuplicateCluster? {
        val items = refs.mapNotNull { ref ->
            val row = rowById[ref.screenshotId] ?: return@mapNotNull null
            val tags = buildList {
                if (row.isVaulted) add("Vaulted")
                if (row.isFavorite) add("Favorite")
            }
            CleanupCandidateItem(
                screenshot = row.toSummary(),
                fileSizeBytes = row.fileSizeBytes,
                width = row.width,
                height = row.height,
                resolutionLabel = if (row.width > 0 && row.height > 0) "${row.width}×${row.height}" else "Unknown",
                isRecommendedKeep = ref.isRecommendedKeep,
                similarityScore = ref.similarityScore,
                matchTags = tags,
                ocrExcerpt = excerptById[row.id],
            )
        }
        if (items.size < 2) return null

        val type = runCatching { CleanupGroupType.valueOf(group.groupType) }
            .getOrDefault(CleanupGroupType.NEAR_DUPLICATE)
        val reason = if (type == CleanupGroupType.EXACT_DUPLICATE) {
            "Identical SHA-256 file fingerprint"
        } else {
            val pct = (items.first().similarityScore * 100).toInt().coerceIn(0, 100)
            "Multi-signal perceptual match (~$pct%)"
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
                colorSignature = row.colorSignature,
                isVaulted = row.isVaulted,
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
        val thumbFile = row.thumbnailPath?.let(::File)?.takeIf { it.exists() }
        if (thumbFile != null) {
            return@runCatching BitmapFactory.decodeFile(thumbFile.absolutePath)
        }
        val privateFile = row.privateMediaPath?.let(::File)?.takeIf { it.exists() }
        if (privateFile != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(privateFile)
                ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetSampleSize(BACKFILL_SAMPLE_SIZE)
                }
            } else {
                val opts = BitmapFactory.Options().apply { inSampleSize = BACKFILL_SAMPLE_SIZE }
                BitmapFactory.decodeFile(privateFile.absolutePath, opts)
            }
        } else {
            val uri = row.sourceUri?.let(Uri::parse) ?: return null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetSampleSize(BACKFILL_SAMPLE_SIZE)
                }
            } else {
                val opts = BitmapFactory.Options().apply { inSampleSize = BACKFILL_SAMPLE_SIZE }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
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
