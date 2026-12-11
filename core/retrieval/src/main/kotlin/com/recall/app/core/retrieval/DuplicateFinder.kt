package com.recall.app.core.retrieval

import com.recall.app.core.ai.PerceptualHashMath
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.model.CleanupGroupType
import com.recall.app.core.model.EntityType
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

internal data class DuplicateCandidateNode(
    val id: String,
    val sha256: String,
    val width: Int,
    val height: Int,
    val fileSizeBytes: Long,
    val capturedAtMs: Long,
    val contentDateMs: Long?,
    val dhash: Long?,
    val phash: Long?,
    val isFavorite: Boolean,
    val isSensitive: Boolean,
    val mediaStatus: String,
    val indexingStatus: String,
    val entities: List<ExtractedEntityRow>,
    val normalizedText: String,
)

internal data class DetectedDuplicateMember(
    val screenshotId: String,
    val isRecommendedKeep: Boolean,
    val similarityScore: Float,
)

internal data class DetectedDuplicateGroup(
    val id: String,
    val groupType: CleanupGroupType,
    val members: List<DetectedDuplicateMember>,
)

internal data class DetectedClutter(val screenshotId: String, val reason: String, val ageDays: Int)

/**
 * Pure-JVM perceptual duplicate, clutter, and visual similarity detector (`Module 10A` / `Module 11`)
 * with strict receipt-template guardrails preventing false positives across distinct payment receipts.
 */
internal object DuplicateFinder {

    const val MAX_DHASH_DISTANCE = 6
    const val MAX_PHASH_DISTANCE = 6
    const val MAX_ASPECT_DIFF = 0.05f
    private const val VISUAL_CLUSTER_MAX_SUM = 14

    fun findDuplicateGroups(
        nodes: List<DuplicateCandidateNode>,
        dismissedGroupIds: Set<String>,
    ): List<DetectedDuplicateGroup> {
        if (nodes.size < 2) return emptyList()

        val exactGroups = buildExactGroups(nodes, dismissedGroupIds)
        val exactMemberIds = exactGroups.flatMapTo(mutableSetOf()) { grp -> grp.members.map { it.screenshotId } }

        val remaining = nodes.filter { it.id !in exactMemberIds && it.dhash != null && it.phash != null }
        val nearGroups = buildNearGroups(remaining, dismissedGroupIds)

        return exactGroups + nearGroups
    }

    fun findClutter(nodes: List<DuplicateCandidateNode>, nowMs: Long): List<DetectedClutter> =
        nodes.mapNotNull { node -> ReceiptTemplateGuardrail.classifyClutter(node, nowMs) }

    fun findVisuallySimilar(
        target: DuplicateCandidateNode,
        candidates: List<DuplicateCandidateNode>,
        limit: Int = 10,
    ): List<Pair<DuplicateCandidateNode, Float>> {
        val tD = target.dhash ?: return emptyList()
        val tP = target.phash ?: return emptyList()
        return candidates.asSequence()
            .filter { it.id != target.id && it.dhash != null && it.phash != null }
            .mapNotNull { other ->
                val dDist = PerceptualHashMath.hammingDistance(tD, other.dhash!!)
                val pDist = PerceptualHashMath.hammingDistance(tP, other.phash!!)
                val totalDist = dDist + pDist
                if (totalDist <= VISUAL_CLUSTER_MAX_SUM) {
                    other to (1f - (totalDist / 128f)).coerceIn(0f, 1f)
                } else {
                    null
                }
            }
            .sortedByDescending { it.second }
            .take(limit)
            .toList()
    }

    private fun buildExactGroups(
        nodes: List<DuplicateCandidateNode>,
        dismissedGroupIds: Set<String>,
    ): List<DetectedDuplicateGroup> {
        val bySha = nodes.groupBy { it.sha256 }.values.filter { it.size >= 2 }
        return bySha.mapNotNull { groupNodes ->
            materializeGroup(CleanupGroupType.EXACT_DUPLICATE, groupNodes, avgSim = 1.0f, dismissedGroupIds)
        }
    }

    private fun buildNearGroups(
        nodes: List<DuplicateCandidateNode>,
        dismissedGroupIds: Set<String>,
    ): List<DetectedDuplicateGroup> {
        if (nodes.size < 2) return emptyList()
        val adj = buildNearAdjacency(nodes)
        val byId = nodes.associateBy { it.id }
        val visited = mutableSetOf<String>()
        val groups = mutableListOf<DetectedDuplicateGroup>()

        for (node in nodes) {
            if (visited.add(node.id) && node.id in adj) {
                val component = collectComponent(node, byId, adj, visited)
                toNearGroupOrNull(component, adj, dismissedGroupIds)?.let { groups.add(it) }
            }
        }
        return groups
    }

    private fun buildNearAdjacency(
        nodes: List<DuplicateCandidateNode>,
    ): Map<String, MutableList<Pair<String, Float>>> {
        val adj = HashMap<String, MutableList<Pair<String, Float>>>(nodes.size)
        for (i in 0 until nodes.size - 1) {
            val a = nodes[i]
            for (j in i + 1 until nodes.size) {
                val b = nodes[j]
                computeNearDuplicateSimilarity(a, b)?.let { sim ->
                    adj.getOrPut(a.id) { mutableListOf() }.add(b.id to sim)
                    adj.getOrPut(b.id) { mutableListOf() }.add(a.id to sim)
                }
            }
        }
        return adj
    }

    private fun toNearGroupOrNull(
        component: List<DuplicateCandidateNode>,
        adj: Map<String, List<Pair<String, Float>>>,
        dismissedGroupIds: Set<String>,
    ): DetectedDuplicateGroup? {
        if (component.size < 2) return null
        val avgSim = component.flatMap { m ->
            adj[m.id].orEmpty().map { it.second }
        }.ifEmpty { listOf(0.9f) }.average().toFloat()
        return materializeGroup(CleanupGroupType.NEAR_DUPLICATE, component, avgSim, dismissedGroupIds)
    }

    private fun computeNearDuplicateSimilarity(a: DuplicateCandidateNode, b: DuplicateCandidateNode): Float? {
        val hashesA = if (a.dhash != null && a.phash != null) a.dhash to a.phash else null
        val hashesB = if (b.dhash != null && b.phash != null) b.dhash to b.phash else null
        if (hashesA == null || hashesB == null) return null

        val aspectOk = ReceiptTemplateGuardrail.aspectDelta(a, b) <= MAX_ASPECT_DIFF
        val dDist = PerceptualHashMath.hammingDistance(hashesA.first, hashesB.first)
        val pDist = PerceptualHashMath.hammingDistance(hashesA.second, hashesB.second)
        val hashOk = dDist <= MAX_DHASH_DISTANCE && pDist <= MAX_PHASH_DISTANCE
        val conflict = ReceiptTemplateGuardrail.hasDistinctReceiptSignals(a, b)

        return if (aspectOk && hashOk && !conflict) {
            (1f - ((dDist + pDist) / 128f)).coerceIn(0f, 1f)
        } else {
            null
        }
    }

    private fun collectComponent(
        seed: DuplicateCandidateNode,
        byId: Map<String, DuplicateCandidateNode>,
        adj: Map<String, List<Pair<String, Float>>>,
        visited: MutableSet<String>,
    ): List<DuplicateCandidateNode> {
        val group = mutableListOf(seed)
        val queue = ArrayDeque<String>().apply { add(seed.id) }
        while (queue.isNotEmpty()) {
            val curr = queue.removeFirst()
            adj[curr].orEmpty()
                .asSequence()
                .mapNotNull { byId[it.first] }
                .filter { visited.add(it.id) }
                .forEach { neighbor ->
                    group.add(neighbor)
                    queue.addLast(neighbor.id)
                }
        }
        return group
    }

    private fun materializeGroup(
        type: CleanupGroupType,
        members: List<DuplicateCandidateNode>,
        avgSim: Float,
        dismissedGroupIds: Set<String>,
    ): DetectedDuplicateGroup? {
        val sortedIds = members.map { it.id }.sorted()
        val id = ReceiptTemplateGuardrail.deterministicGroupId(type, sortedIds)
        if (id in dismissedGroupIds) return null

        val ordered = members.sortedWith(
            compareByDescending<DuplicateCandidateNode> { it.isFavorite }
                .thenByDescending { it.width.toLong() * it.height.toLong() }
                .thenByDescending { it.fileSizeBytes }
                .thenBy { it.capturedAtMs },
        )
        val keepId = ordered.first().id
        val memberModels = ordered.map { node ->
            DetectedDuplicateMember(
                screenshotId = node.id,
                isRecommendedKeep = node.id == keepId,
                similarityScore = avgSim,
            )
        }
        return DetectedDuplicateGroup(id = id, groupType = type, members = memberModels)
    }
}

private object ReceiptTemplateGuardrail {
    private const val OTP_AGE_MILLIS = 48L * 3_600_000L
    private const val EXPIRED_DEADLINE_AGE_MILLIS = 30L * 86_400_000L
    private const val DAY_MILLIS = 86_400_000L

    fun classifyClutter(node: DuplicateCandidateNode, nowMs: Long): DetectedClutter? {
        val captureAgeMs = (nowMs - node.capturedAtMs).coerceAtLeast(0L)
        val lower = node.normalizedText.lowercase(Locale.ROOT)
        val looksLikeOtp = Regex("""\botp\b|verification code|one time password""").containsMatchIn(lower)
        val expiredDeadlineEpoch = node.entities
            .filter { it.entityType == EntityType.DEADLINE.name && it.epochMs != null }
            .mapNotNull { it.epochMs }
            .maxOrNull()

        return when {
            node.mediaStatus != "AVAILABLE" -> DetectedClutter(
                screenshotId = node.id,
                reason = "Source screenshot unavailable (${node.mediaStatus.lowercase(Locale.ROOT)})",
                ageDays = (captureAgeMs / DAY_MILLIS).toInt(),
            )
            looksLikeOtp && captureAgeMs >= OTP_AGE_MILLIS -> DetectedClutter(
                screenshotId = node.id,
                reason = "Expired OTP message (> 48h old)",
                ageDays = (captureAgeMs / DAY_MILLIS).toInt(),
            )
            expiredDeadlineEpoch != null && (nowMs - expiredDeadlineEpoch) >= EXPIRED_DEADLINE_AGE_MILLIS ->
                DetectedClutter(
                    screenshotId = node.id,
                    reason = "Expired deadline (> 30 days past)",
                    ageDays = ((nowMs - expiredDeadlineEpoch) / DAY_MILLIS).toInt(),
                )
            else -> null
        }
    }
    fun aspectDelta(a: DuplicateCandidateNode, b: DuplicateCandidateNode): Float {
        val invalidA = a.width <= 0 || a.height <= 0
        val invalidB = b.width <= 0 || b.height <= 0
        if (invalidA || invalidB) return 0f
        val arA = a.width.toFloat() / a.height.toFloat()
        val arB = b.width.toFloat() / b.height.toFloat()
        return abs(arA - arB)
    }

    fun deterministicGroupId(type: CleanupGroupType, sortedIds: List<String>): String {
        val key = "${type.name}|${sortedIds.joinToString("|")}"
        val hex = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(StandardCharsets.UTF_8))
            .take(8)
            .joinToString("") { "%02x".format(it) }
        return "dup_$hex"
    }
    private val uniqueIdTypes = setOf(
        EntityType.TXN_ID.name,
        EntityType.PNR.name,
        EntityType.TRACKING_ID.name,
    )
    private const val AMOUNT_EPSILON = 0.01
    private const val TIMESTAMP_DIFF_MS = 600_000L

    fun hasDistinctReceiptSignals(a: DuplicateCandidateNode, b: DuplicateCandidateNode): Boolean {
        val idsA = uniqueEntityIds(a.entities)
        val idsB = uniqueEntityIds(b.entities)
        val idConflict = idsA.isNotEmpty() && idsB.isNotEmpty() && idsA != idsB

        val amtA = primaryAmount(a.entities)
        val amtB = primaryAmount(b.entities)
        val amountConflict = amtA != null && amtB != null && abs(amtA - amtB) > AMOUNT_EPSILON

        val datesA = entityValues(a.entities, EntityType.DATE_TIME.name)
        val datesB = entityValues(b.entities, EntityType.DATE_TIME.name)
        val dateTextConflict = datesA.isNotEmpty() && datesB.isNotEmpty() && datesA != datesB

        val contentDateConflict = a.contentDateMs != null &&
            b.contentDateMs != null &&
            abs(a.contentDateMs - b.contentDateMs) > TIMESTAMP_DIFF_MS

        return idConflict || amountConflict || dateTextConflict || contentDateConflict
    }

    private fun uniqueEntityIds(entities: List<ExtractedEntityRow>): Set<String> = entities
        .filter { it.entityType in uniqueIdTypes }
        .map { "${it.entityType}:${it.normalizedValue}" }
        .toSet()

    private fun entityValues(entities: List<ExtractedEntityRow>, type: String): Set<String> = entities
        .filter { it.entityType == type }
        .map { it.normalizedValue }
        .toSet()

    private fun primaryAmount(entities: List<ExtractedEntityRow>): Double? = entities
        .filter { it.entityType == EntityType.AMOUNT.name }
        .mapNotNull { it.numericValue }
        .maxOrNull()
}
