package com.recall.app.core.retrieval

import com.recall.app.core.common.DefaultDispatcher
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.database.dao.MemoryClusterDao
import com.recall.app.core.database.dao.MemoryNodeRow
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.dao.VaultAndBatchDao
import com.recall.app.core.database.entity.MemoryClusterEntity
import com.recall.app.core.database.entity.MemoryClusterMemberCrossRef
import com.recall.app.core.database.entity.RejectedMemoryPairEntity
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.MemoryCluster
import com.recall.app.core.model.MemoryGraphRepository
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext

/**
 * Manages persisted Connected Memories clusters, graph recomputation with anti-merge guardrails,
 * and user-confirmed accept/rename/edit/reject workflows (`Module 9`).
 */
@Singleton
class MemoryGraphRepositoryImpl @Inject constructor(
    private val memoryClusterDao: MemoryClusterDao,
    private val searchDao: SearchDao,
    private val vaultAndBatchDao: VaultAndBatchDao,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
) : MemoryGraphRepository {

    override fun observeClusters(): Flow<List<MemoryCluster>> = combine(
        memoryClusterDao.observeClusters(),
        memoryClusterDao.observeAllClusterMembers(),
    ) { clusters, allMembers ->
        clusters to allMembers.groupBy { it.clusterId }
    }.mapLatest { (clusters, membersByCluster) ->
        withContext(ioDispatcher) {
            val allIds = membersByCluster.values.flatten().map { it.screenshotId }.distinct()
            val thumbsById = if (allIds.isEmpty()) {
                emptyMap()
            } else {
                memoryClusterDao.loadNonSensitiveThumbnails(allIds)
                    .associate { it.id to it.thumbnailPath }
            }
            clusters.map { entity ->
                val memberIds = membersByCluster[entity.id]
                    .orEmpty()
                    .map { it.screenshotId }
                    .filter { it in thumbsById }
                MemoryCluster(
                    id = entity.id,
                    title = entity.title,
                    status = entity.status,
                    startMs = entity.startMs,
                    endMs = entity.endMs,
                    screenshotIds = memberIds,
                    clusterType = entity.clusterType,
                    confidence = entity.confidence,
                    memberThumbnails = memberIds.associateWith { thumbsById[it] },
                )
            }.filter { it.screenshotIds.size >= 2 || it.status == STATUS_ACCEPTED }
        }
    }

    override suspend fun recomputeClusters(): AppResult<Int> = withContext(ioDispatcher) {
        runCatching {
            val nodes = memoryClusterDao.loadNonSensitiveIndexedNodes()
            if (nodes.size < 2) {
                memoryClusterDao.deleteSuggestedClusters()
                return@withContext AppResult.Success(0)
            }

            val graphNodes = buildGraphNodes(nodes)
            val rejected = memoryClusterDao.findAllRejectedPairs()
                .map { MemoryGraphEngine.canonicalPair(it.screenshotAId, it.screenshotBId) }
                .toSet()

            val acceptedIds = memoryClusterDao.findAcceptedClusters().map { it.id }.toSet()
            val acceptedMemberSets = memoryClusterDao.findAllClusterMembers()
                .filter { it.clusterId in acceptedIds }
                .groupBy { it.clusterId }
                .values
                .map { refs -> refs.map { it.screenshotId }.toSet() }

            val suggested = withContext(defaultDispatcher) {
                MemoryGraphEngine.buildSuggestedClusters(graphNodes, rejected, acceptedMemberSets)
            }
            val clusterEntities = suggested.map { cluster ->
                MemoryClusterEntity(
                    id = cluster.id,
                    title = cluster.title,
                    clusterType = cluster.clusterType,
                    status = STATUS_SUGGESTED,
                    startMs = cluster.startMs,
                    endMs = cluster.endMs,
                    confidence = cluster.confidence,
                )
            }
            val memberRefs = suggested.flatMap { cluster ->
                cluster.memberIds.map { sid ->
                    MemoryClusterMemberCrossRef(clusterId = cluster.id, screenshotId = sid)
                }
            }
            memoryClusterDao.replaceSuggestedClusters(clusterEntities, memberRefs)
            AppResult.Success(clusterEntities.size)
        }.getOrElse { error ->
            logger.e(TAG, "Failed recomputing memory clusters", error)
            AppResult.Failure(AppError.Unexpected("Unable to compute connected memories"))
        }
    }

    override suspend fun acceptCluster(clusterId: String, title: String?): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            val cleanedTitle = title?.trim()?.takeIf { it.isNotEmpty() }
            memoryClusterDao.updateClusterStatusAndTitle(
                clusterId = clusterId,
                status = STATUS_ACCEPTED,
                title = cleanedTitle,
            )
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "Failed accepting memory cluster $clusterId", error)
            AppResult.Failure(AppError.StorageIo("Unable to accept memory bundle"))
        }
    }

    override suspend fun rejectCluster(clusterId: String): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            val members = memoryClusterDao.findMembersForCluster(clusterId)
            val pairs = mutableListOf<RejectedMemoryPairEntity>()
            for (i in 0 until members.size - 1) {
                for (j in i + 1 until members.size) {
                    val (a, b) = MemoryGraphEngine.canonicalPair(members[i], members[j])
                    pairs.add(RejectedMemoryPairEntity(a, b))
                }
            }
            if (pairs.isNotEmpty()) {
                memoryClusterDao.insertRejectedPairs(pairs)
            }
            memoryClusterDao.deleteCluster(clusterId)
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "Failed rejecting memory cluster $clusterId", error)
            AppResult.Failure(AppError.StorageIo("Unable to reject memory bundle"))
        }
    }

    override suspend fun renameCluster(clusterId: String, title: String): AppResult<Unit> = withContext(ioDispatcher) {
        val cleaned = title.trim()
        if (cleaned.isEmpty()) {
            return@withContext AppResult.Failure(AppError.Validation("Title cannot be empty"))
        }
        runCatching {
            val current = memoryClusterDao.findClusterById(clusterId)
                ?: return@withContext AppResult.Failure(AppError.Unexpected("Memory cluster not found"))
            memoryClusterDao.updateClusterStatusAndTitle(clusterId, current.status, cleaned)
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "Failed renaming memory cluster $clusterId", error)
            AppResult.Failure(AppError.StorageIo("Unable to rename memory bundle"))
        }
    }

    override suspend fun addScreenshotToCluster(clusterId: String, screenshotId: String): AppResult<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                val cluster = memoryClusterDao.findClusterById(clusterId)
                    ?: return@withContext AppResult.Failure(AppError.Unexpected("Memory cluster not found"))
                memoryClusterDao.insertMembers(
                    listOf(MemoryClusterMemberCrossRef(clusterId = clusterId, screenshotId = screenshotId)),
                )
                if (cluster.status == STATUS_SUGGESTED) {
                    memoryClusterDao.updateClusterStatusAndTitle(clusterId, STATUS_ACCEPTED, null)
                }
                AppResult.Success(Unit)
            }.getOrElse { error ->
                logger.e(TAG, "Failed adding screenshot to cluster $clusterId", error)
                AppResult.Failure(AppError.StorageIo("Unable to add screenshot"))
            }
        }

    override suspend fun removeScreenshotFromCluster(clusterId: String, screenshotId: String): AppResult<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                val existing = memoryClusterDao.findMembersForCluster(clusterId)
                val remaining = existing.filter { it != screenshotId }
                val pairs = remaining.map { other ->
                    val (a, b) = MemoryGraphEngine.canonicalPair(screenshotId, other)
                    RejectedMemoryPairEntity(a, b)
                }
                if (pairs.isNotEmpty()) {
                    memoryClusterDao.insertRejectedPairs(pairs)
                }
                memoryClusterDao.removeMember(clusterId, screenshotId)
                if (remaining.size < 2) {
                    memoryClusterDao.deleteCluster(clusterId)
                }
                AppResult.Success(Unit)
            }.getOrElse { error ->
                logger.e(TAG, "Failed removing screenshot from cluster $clusterId", error)
                AppResult.Failure(AppError.StorageIo("Unable to remove screenshot"))
            }
        }

    private suspend fun buildGraphNodes(nodes: List<MemoryNodeRow>): List<MemoryGraphNode> {
        val ids = nodes.map { it.id }
        val docsById = mutableMapOf<String, String>()
        val visualTagsByShot = mutableMapOf<String, Set<String>>()
        val entitiesByShot = mutableMapOf<String, List<com.recall.app.core.database.entity.ExtractedEntityRow>>()
        val catsByShot = mutableMapOf<String, Set<String>>()
        val colorSigByShot = vaultAndBatchDao.findVisualSignatures(includeSensitive = false)
            .associate { it.id to it.colorSignature }

        ids.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
            searchDao.loadSearchCandidates(chunk, includeSensitive = false)
                .forEach { row ->
                    docsById[row.id] = row.normalizedText
                    visualTagsByShot[row.id] = row.visualTags
                        .split(',')
                        .mapNotNull { it.trim().lowercase(Locale.ROOT).takeIf(String::isNotEmpty) }
                        .toSet()
                }
            searchDao.loadEntitiesForScreenshots(chunk)
                .groupBy { it.screenshotId }
                .forEach { (k, v) -> entitiesByShot[k] = v }
            searchDao.loadCategoryRefsForScreenshots(chunk)
                .groupBy { it.screenshotId }
                .forEach { (k, v) -> catsByShot[k] = v.map { it.collectionId }.toSet() }
        }

        val docLevelEmbeddings = InMemoryVectorIndex.loadAllEmbeddingsPaged(searchDao)
            .groupBy { it.screenshotId }
            .mapValues { (_, rows) ->
                val fullDoc = rows.firstOrNull { it.chunkIndex == 0 } ?: rows.first()
                VectorBlobCodec.l2Normalize(VectorBlobCodec.dequantizeInt8(fullDoc.vectorBlob, fullDoc.scale))
            }

        return nodes.map { row ->
            val entities = entitiesByShot[row.id].orEmpty()
            val uniqueIds = entities
                .filter { MemoryGraphEngine.isUniqueClusterEntity(it.entityType) }
                .map { it.normalizedValue }
                .toSet()
            val orgs = entities
                .filter { it.entityType == EntityType.ORG.name }
                .map { it.normalizedValue.lowercase(Locale.ROOT) }
                .filter { it.length >= 3 }
                .toSet()
            val text = docsById[row.id].orEmpty()
            MemoryGraphNode(
                id = row.id,
                eventTimeMs = row.contentDateMs ?: row.capturedAtMs,
                categoryIds = catsByShot[row.id].orEmpty(),
                uniqueIdentifiers = uniqueIds,
                organizations = orgs,
                topicTokens = MemoryGraphEngine.extractTopicTokens(text),
                normalizedEmbedding = docLevelEmbeddings[row.id],
                visualTags = visualTagsByShot[row.id].orEmpty(),
                colorSignature = colorSigByShot[row.id],
            )
        }
    }

    private companion object {
        const val TAG = "MemoryGraphRepo"
        const val STATUS_SUGGESTED = "SUGGESTED"
        const val STATUS_ACCEPTED = "ACCEPTED"
        const val SQLITE_BIND_CHUNK = 500
    }
}
