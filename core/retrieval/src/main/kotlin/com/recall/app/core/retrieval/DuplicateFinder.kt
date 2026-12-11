package com.recall.app.core.retrieval

import com.recall.app.core.ai.DominantColorAnalyzer
import com.recall.app.core.ai.PerceptualHashMath
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.model.CleanupGroupType
import com.recall.app.core.model.DuplicateSensitivity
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
    val colorSignature: ByteArray? = null,
    val isVaulted: Boolean = false,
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
    val matchTags: List<String> = emptyList(),
)

internal data class DetectedClutter(val screenshotId: String, val reason: String, val ageDays: Int)

private data class SensitivityThresholds(
    val maxTightDHash: Int,
    val maxTightPHash: Int,
    val maxTightAspectDiff: Float,
    val maxCorroboratedDHash: Int,
    val maxCorroboratedPHash: Int,
    val maxCorroboratedAspectDiff: Float,
    val minColorCorroboration: Double,
    val minOcrJaccard: Double,
)

private data class NearEdgeMatch(val similarity: Float, val tags: Set<String>)

/**
 * High-precision multi-signal perceptual duplicate, clutter, and visual similarity detector
 * using 4-band 16-bit LSH candidate bucketing (O(N) average complexity) and strict
 * receipt/OTP/code guardrails to prevent false merges across distinct templates.
 */
internal object DuplicateFinder {

    const val MAX_DHASH_DISTANCE = 6
    const val MAX_PHASH_DISTANCE = 6
    const val MAX_ASPECT_DIFF = 0.06f
    private const val VISUAL_CLUSTER_MAX_SUM = 14
    private const val BAND_COUNT = 4
    private const val BAND_MASK = 0xFFFFL
    private const val MAX_BUCKET_FANOUT = 128

    fun findDuplicateGroups(
        nodes: List<DuplicateCandidateNode>,
        dismissedGroupIds: Set<String>,
        sensitivity: DuplicateSensitivity = DuplicateSensitivity.BALANCED,
    ): List<DetectedDuplicateGroup> {
        if (nodes.size < 2) return emptyList()

        val exactGroups = buildExactGroups(nodes, dismissedGroupIds)
        val exactMemberIds = exactGroups.flatMapTo(mutableSetOf()) { grp -> grp.members.map { it.screenshotId } }

        val remaining = nodes.filter { it.id !in exactMemberIds && it.dhash != null && it.phash != null }
        val nearGroups = buildNearGroups(remaining, dismissedGroupIds, sensitivity)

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
            materializeGroup(
                type = CleanupGroupType.EXACT_DUPLICATE,
                members = groupNodes,
                avgSim = 1.0f,
                matchTags = listOf("Identical SHA-256"),
                dismissedGroupIds = dismissedGroupIds,
            )
        }
    }

    private fun buildNearGroups(
        nodes: List<DuplicateCandidateNode>,
        dismissedGroupIds: Set<String>,
        sensitivity: DuplicateSensitivity,
    ): List<DetectedDuplicateGroup> {
        if (nodes.size < 2) return emptyList()
        val thresholds = LshCandidateMatcher.thresholdsFor(sensitivity)
        val adj = LshCandidateMatcher.buildAdjacency(nodes, thresholds)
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

    private fun toNearGroupOrNull(
        component: List<DuplicateCandidateNode>,
        adj: Map<String, List<Pair<String, NearEdgeMatch>>>,
        dismissedGroupIds: Set<String>,
    ): DetectedDuplicateGroup? {
        if (component.size < 2) return null
        val edgeMatches = component.flatMap { m -> adj[m.id].orEmpty().map { it.second } }
        val avgSim = edgeMatches.map { it.similarity }.ifEmpty { listOf(0.9f) }.average().toFloat()
        val tags = edgeMatches.flatMap { it.tags }.distinct().take(3)
        return materializeGroup(CleanupGroupType.NEAR_DUPLICATE, component, avgSim, tags, dismissedGroupIds)
    }

    private fun collectComponent(
        seed: DuplicateCandidateNode,
        byId: Map<String, DuplicateCandidateNode>,
        adj: Map<String, List<Pair<String, NearEdgeMatch>>>,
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
        matchTags: List<String>,
        dismissedGroupIds: Set<String>,
    ): DetectedDuplicateGroup? {
        val sortedIds = members.map { it.id }.sorted()
        val id = ReceiptTemplateGuardrail.deterministicGroupId(type, sortedIds)
        if (id in dismissedGroupIds) return null

        val ordered = members.sortedWith(
            compareByDescending<DuplicateCandidateNode> { it.isVaulted }
                .thenByDescending { it.isFavorite }
                .thenByDescending { it.entities.size }
                .thenByDescending { it.width.toLong() * it.height.toLong() }
                .thenByDescending { it.normalizedText.length }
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
        return DetectedDuplicateGroup(
            id = id,
            groupType = type,
            members = memberModels,
            matchTags = matchTags,
        )
    }
}

private object LshCandidateMatcher {
    private const val BAND_COUNT = 4
    private const val BAND_MASK = 0xFFFFL
    private const val MAX_BUCKET_FANOUT = 128

    fun thresholdsFor(sensitivity: DuplicateSensitivity): SensitivityThresholds = when (sensitivity) {
        DuplicateSensitivity.STRICT -> SensitivityThresholds(
            maxTightDHash = 4,
            maxTightPHash = 4,
            maxTightAspectDiff = 0.03f,
            maxCorroboratedDHash = 6,
            maxCorroboratedPHash = 5,
            maxCorroboratedAspectDiff = 0.06f,
            minColorCorroboration = 0.90,
            minOcrJaccard = 0.85,
        )
        DuplicateSensitivity.BALANCED -> SensitivityThresholds(
            maxTightDHash = DuplicateFinder.MAX_DHASH_DISTANCE,
            maxTightPHash = DuplicateFinder.MAX_PHASH_DISTANCE,
            maxTightAspectDiff = DuplicateFinder.MAX_ASPECT_DIFF,
            maxCorroboratedDHash = 10,
            maxCorroboratedPHash = 8,
            maxCorroboratedAspectDiff = 0.14f,
            minColorCorroboration = 0.85,
            minOcrJaccard = 0.72,
        )
        DuplicateSensitivity.BROAD -> SensitivityThresholds(
            maxTightDHash = 8,
            maxTightPHash = 8,
            maxTightAspectDiff = 0.10f,
            maxCorroboratedDHash = 12,
            maxCorroboratedPHash = 10,
            maxCorroboratedAspectDiff = 0.18f,
            minColorCorroboration = 0.80,
            minOcrJaccard = 0.60,
        )
    }

    private data class LshContext(
        val nodes: List<DuplicateCandidateNode>,
        val tokenCache: List<Set<String>>,
        val thresholds: SensitivityThresholds,
    )

    private data class PairMetrics(val dDist: Int, val pDist: Int, val aspectDelta: Float)

    fun buildAdjacency(
        nodes: List<DuplicateCandidateNode>,
        thresholds: SensitivityThresholds,
    ): Map<String, MutableList<Pair<String, NearEdgeMatch>>> {
        val buckets = HashMap<Long, MutableList<Int>>(nodes.size * 4)
        for (idx in nodes.indices) {
            nodes[idx].phash?.let { addHashBands(it, bandOffset = 0, nodeIdx = idx, buckets = buckets) }
            nodes[idx].dhash?.let { addHashBands(it, bandOffset = BAND_COUNT, nodeIdx = idx, buckets = buckets) }
        }

        val ctx = LshContext(
            nodes = nodes,
            tokenCache = nodes.map { tokenizeNormalizedText(it.normalizedText) },
            thresholds = thresholds,
        )
        val seenPairs = HashSet<Long>(nodes.size * 2)
        val adj = HashMap<String, MutableList<Pair<String, NearEdgeMatch>>>(nodes.size)
        buckets.values
            .filter { it.size >= 2 }
            .forEach { bucket -> processBucket(bucket, ctx, seenPairs, adj) }
        return adj
    }

    private fun processBucket(
        bucket: List<Int>,
        ctx: LshContext,
        seenPairs: MutableSet<Long>,
        adj: MutableMap<String, MutableList<Pair<String, NearEdgeMatch>>>,
    ) {
        val limit = minOf(bucket.size, MAX_BUCKET_FANOUT)
        for (i in 0 until limit - 1) {
            for (j in i + 1 until limit) {
                recordCandidatePair(bucket[i], bucket[j], ctx, seenPairs, adj)
            }
        }
    }

    private fun recordCandidatePair(
        aIdx: Int,
        bIdx: Int,
        ctx: LshContext,
        seenPairs: MutableSet<Long>,
        adj: MutableMap<String, MutableList<Pair<String, NearEdgeMatch>>>,
    ) {
        val minIdx = minOf(aIdx, bIdx)
        val maxIdx = maxOf(aIdx, bIdx)
        val pairKey = (minIdx.toLong() shl 32) or (maxIdx.toLong() and 0xFFFF_FFFFL)
        if (!seenPairs.add(pairKey)) return

        evaluateNearPair(minIdx, maxIdx, ctx)?.let { match ->
            adj.getOrPut(ctx.nodes[minIdx].id) { mutableListOf() }.add(ctx.nodes[maxIdx].id to match)
            adj.getOrPut(ctx.nodes[maxIdx].id) { mutableListOf() }.add(ctx.nodes[minIdx].id to match)
        }
    }

    private fun addHashBands(hash: Long, bandOffset: Int, nodeIdx: Int, buckets: MutableMap<Long, MutableList<Int>>) {
        for (band in 0 until BAND_COUNT) {
            val slice = (hash ushr (band * 16)) and BAND_MASK
            val key = ((bandOffset + band).toLong() shl 16) or slice
            buckets.getOrPut(key) { mutableListOf() }.add(nodeIdx)
        }
    }

    private fun evaluateNearPair(minIdx: Int, maxIdx: Int, ctx: LshContext): NearEdgeMatch? {
        val a = ctx.nodes[minIdx]
        val b = ctx.nodes[maxIdx]
        val hasHashes = listOf(a.dhash, a.phash, b.dhash, b.phash).all { it != null }
        if (!hasHashes) return null

        val metrics = PairMetrics(
            dDist = PerceptualHashMath.hammingDistance(a.dhash!!, b.dhash!!),
            pDist = PerceptualHashMath.hammingDistance(a.phash!!, b.phash!!),
            aspectDelta = ReceiptTemplateGuardrail.aspectDelta(a, b),
        )
        val withinLooseBounds = metrics.dDist <= ctx.thresholds.maxCorroboratedDHash &&
            metrics.pDist <= ctx.thresholds.maxCorroboratedPHash &&
            metrics.aspectDelta <= ctx.thresholds.maxCorroboratedAspectDiff
        if (!withinLooseBounds || ReceiptTemplateGuardrail.hasDistinctReceiptSignals(a, b)) return null

        return buildMatchIfQualified(minIdx, maxIdx, metrics, ctx)
    }

    private fun buildMatchIfQualified(
        minIdx: Int,
        maxIdx: Int,
        metrics: PairMetrics,
        ctx: LshContext,
    ): NearEdgeMatch? {
        val a = ctx.nodes[minIdx]
        val b = ctx.nodes[maxIdx]
        val thresholds = ctx.thresholds
        val tightMatch = metrics.dDist <= thresholds.maxTightDHash &&
            metrics.pDist <= thresholds.maxTightPHash &&
            metrics.aspectDelta <= thresholds.maxTightAspectDiff
        val colorSim = DominantColorAnalyzer.signatureSimilarity(a.colorSignature, b.colorSignature)
        val ocrJaccard = tokenJaccard(ctx.tokenCache[minIdx], ctx.tokenCache[maxIdx])
        val corroboratedMatch = (colorSim >= thresholds.minColorCorroboration) ||
            (ocrJaccard >= thresholds.minOcrJaccard)
        if (!tightMatch && !corroboratedMatch) return null

        val perceptualScore = (1f - ((metrics.dDist + metrics.pDist) / 128f)).coerceIn(0f, 1f)
        val blendedScore = if (corroboratedMatch && ocrJaccard >= thresholds.minOcrJaccard) {
            ((perceptualScore * 0.7f) + (ocrJaccard.toFloat() * 0.3f)).coerceIn(0f, 1f)
        } else {
            perceptualScore
        }
        val tags = buildSet {
            if (tightMatch) add("Perceptual hash")
            if (colorSim >= thresholds.minColorCorroboration) add("Palette match")
            if (ocrJaccard >= thresholds.minOcrJaccard) add("OCR text match")
            if (metrics.aspectDelta > thresholds.maxTightAspectDiff) add("Crop / recompress variant")
        }
        return NearEdgeMatch(similarity = blendedScore, tags = tags)
    }

    private fun tokenizeNormalizedText(text: String): Set<String> {
        if (text.isBlank()) return emptySet()
        return text.lowercase(Locale.ROOT)
            .split(Regex("""[^\p{L}\p{N}]+"""))
            .filter { it.length >= 2 }
            .toSet()
    }

    private fun tokenJaccard(a: Set<String>, b: Set<String>): Double {
        if (a.size < 3 || b.size < 3) return 0.0
        val inter = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble().coerceAtLeast(1.0)
        return inter / union
    }
}

private object ReceiptTemplateGuardrail {
    private const val OTP_AGE_MILLIS = 48L * 3_600_000L
    private const val EXPIRED_DEADLINE_AGE_MILLIS = 30L * 86_400_000L
    private const val DAY_MILLIS = 86_400_000L
    private val digitCodeRegex = Regex("""\b\d{3,}\b""")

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
        EntityType.QR_CODE.name,
        EntityType.BARCODE.name,
        EntityType.UPI_ID.name,
        EntityType.PHONE.name,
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

        val numericCodeConflict = hasDistinctNumericCodes(a.normalizedText, b.normalizedText)

        return idConflict || amountConflict || dateTextConflict || contentDateConflict || numericCodeConflict
    }

    private fun hasDistinctNumericCodes(textA: String, textB: String): Boolean {
        if (textA.length < 10 || textB.length < 10) return false
        val codesA = digitCodeRegex.findAll(textA).map { it.value }.toSet()
        val codesB = digitCodeRegex.findAll(textB).map { it.value }.toSet()
        return codesA.isNotEmpty() && codesB.isNotEmpty() && codesA != codesB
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
