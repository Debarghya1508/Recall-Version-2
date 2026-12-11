package com.recall.app.core.retrieval

import com.recall.app.core.ai.DominantColorAnalyzer
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.SmartCategory
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

internal data class MemoryGraphNode(
    val id: String,
    val eventTimeMs: Long,
    val categoryIds: Set<String>,
    val uniqueIdentifiers: Set<String>,
    val organizations: Set<String>,
    val topicTokens: Set<String>,
    val normalizedEmbedding: FloatArray?,
    val visualTags: Set<String> = emptySet(),
    val colorSignature: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MemoryGraphNode) return false
        return id == other.id && eventTimeMs == other.eventTimeMs
    }

    override fun hashCode(): Int = id.hashCode() * 31 + eventTimeMs.hashCode()
}

internal data class SuggestedMemoryCluster(
    val id: String,
    val title: String,
    val clusterType: String,
    val startMs: Long,
    val endMs: Long,
    val confidence: Float,
    val memberIds: List<String>,
)

/**
 * Weighted pairwise similarity graph & connected-component clustering for Connected Memories (`Module 9`).
 * Enforces anti-merge guardrails and persists rejected pair suppression cleanly.
 */
internal object MemoryGraphEngine {

    const val EDGE_THRESHOLD = 0.65f
    private const val SHARED_ID_WEIGHT = 0.70f
    private const val SHARED_ORG_TIME_WEIGHT = 0.45f
    private const val COMPATIBLE_CATEGORY_WEIGHT = 0.35f
    private const val SHARED_TOPIC_TIME_WEIGHT = 0.32f
    private const val SEMANTIC_TIME_WEIGHT = 0.30f
    private const val VISUAL_STORY_WEIGHT = 0.68f
    private const val ORG_OR_CAT_HOURS_LIMIT = 72.0
    private const val TOPIC_HOURS_LIMIT = 96.0
    private const val SEMANTIC_HOURS_LIMIT = 168.0
    private const val VISUAL_STORY_HOURS_LIMIT = 24.0
    private const val MIN_SEMANTIC_COSINE = 0.72f
    private const val MIN_VISUAL_PALETTE_SIM = 0.85
    private const val HOURS_PER_MILLI = 3_600_000.0

    private val genericTopicStopwords = setOf(
        "payment", "paid", "receipt", "screenshot", "order", "booking", "invoice", "total",
        "amount", "date", "time", "success", "successful", "completed", "india", "rupees",
        "transaction", "reference", "confirm", "confirmed", "account", "number", "email",
        "phone", "document", "details", "bank", "upi", "paytm", "phonepe", "gpay", "google",
    )

    private val uniqueIdTypes = setOf(
        EntityType.PNR.name,
        EntityType.TXN_ID.name,
        EntityType.TRACKING_ID.name,
        EntityType.UPI_ID.name,
        EntityType.QR_CODE.name,
        EntityType.BARCODE.name,
    )

    fun extractTopicTokens(normalizedText: String): Set<String> = normalizedText
        .lowercase(Locale.ROOT)
        .split(Regex("""[^a-z0-9]+"""))
        .asSequence()
        .filter { it.length >= 4 && !it.all(Char::isDigit) && it !in genericTopicStopwords }
        .take(24)
        .toSet()

    fun canonicalPair(idA: String, idB: String): Pair<String, String> = if (idA <= idB) idA to idB else idB to idA

    fun buildSuggestedClusters(
        nodes: List<MemoryGraphNode>,
        rejectedPairs: Set<Pair<String, String>>,
        acceptedMemberSets: List<Set<String>>,
    ): List<SuggestedMemoryCluster> {
        if (nodes.size < 2) return emptyList()
        val adjacency = buildAdjacency(nodes, rejectedPairs)
        val components = extractComponents(nodes, adjacency, rejectedPairs)

        return components
            .filter { comp -> comp.size >= 2 && !MemoryClusterMetadata.overlapsAccepted(comp, acceptedMemberSets) }
            .map { comp -> materializeCluster(comp, adjacency) }
            .sortedByDescending { it.endMs }
    }

    private fun buildAdjacency(
        nodes: List<MemoryGraphNode>,
        rejectedPairs: Set<Pair<String, String>>,
    ): Map<String, MutableList<Pair<String, Float>>> {
        val adj = HashMap<String, MutableList<Pair<String, Float>>>(nodes.size)
        for (i in 0 until nodes.size - 1) {
            val a = nodes[i]
            for (j in i + 1 until nodes.size) {
                val b = nodes[j]
                if (canonicalPair(a.id, b.id) in rejectedPairs) continue
                val weight = computePairWeight(a, b)
                if (weight >= EDGE_THRESHOLD) {
                    adj.getOrPut(a.id) { mutableListOf() }.add(b.id to weight)
                    adj.getOrPut(b.id) { mutableListOf() }.add(a.id to weight)
                }
            }
        }
        return adj
    }

    internal fun computePairWeight(a: MemoryGraphNode, b: MemoryGraphNode): Float {
        val dtHours = abs(a.eventTimeMs - b.eventTimeMs) / HOURS_PER_MILLI
        var weight = 0f

        if (a.uniqueIdentifiers.any { it.length >= 5 && it in b.uniqueIdentifiers }) {
            weight += SHARED_ID_WEIGHT
        }
        if (dtHours <= ORG_OR_CAT_HOURS_LIMIT && a.organizations.any { it in b.organizations }) {
            weight += SHARED_ORG_TIME_WEIGHT
        }
        if (dtHours <= ORG_OR_CAT_HOURS_LIMIT &&
            MemoryClusterMetadata.hasCompatibleActivity(a.categoryIds, b.categoryIds)
        ) {
            weight += COMPATIBLE_CATEGORY_WEIGHT
        }
        if (dtHours <= TOPIC_HOURS_LIMIT && a.topicTokens.any { it in b.topicTokens }) {
            weight += SHARED_TOPIC_TIME_WEIGHT
        }
        val cos = MemoryClusterMetadata.cosineSimilarity(a.normalizedEmbedding, b.normalizedEmbedding)
        if (dtHours <= SEMANTIC_HOURS_LIMIT && cos >= MIN_SEMANTIC_COSINE) {
            weight += SEMANTIC_TIME_WEIGHT
        }
        val colorSim = DominantColorAnalyzer.signatureSimilarity(a.colorSignature, b.colorSignature)
        val sharedVisualCount = a.visualTags.count { it in b.visualTags }
        if (dtHours <= VISUAL_STORY_HOURS_LIMIT && (colorSim >= MIN_VISUAL_PALETTE_SIM || sharedVisualCount >= 2)) {
            weight += VISUAL_STORY_WEIGHT
        }
        return weight.coerceAtMost(1.0f)
    }

    private fun extractComponents(
        nodes: List<MemoryGraphNode>,
        adjacency: Map<String, List<Pair<String, Float>>>,
        rejectedPairs: Set<Pair<String, String>>,
    ): List<List<MemoryGraphNode>> {
        val nodesById = nodes.associateBy { it.id }
        val visited = mutableSetOf<String>()
        val result = mutableListOf<List<MemoryGraphNode>>()

        for (node in nodes) {
            if (visited.add(node.id)) {
                result.add(expandComponent(node, nodesById, adjacency, rejectedPairs, visited))
            }
        }
        return result
    }

    private fun expandComponent(
        seed: MemoryGraphNode,
        nodesById: Map<String, MemoryGraphNode>,
        adjacency: Map<String, List<Pair<String, Float>>>,
        rejectedPairs: Set<Pair<String, String>>,
        visited: MutableSet<String>,
    ): List<MemoryGraphNode> {
        val group = mutableListOf(seed)
        val queue = ArrayDeque<String>().apply { add(seed.id) }

        while (queue.isNotEmpty()) {
            val curr = queue.removeFirst()
            adjacency[curr].orEmpty()
                .sortedByDescending { it.second }
                .asSequence()
                .mapNotNull { nodesById[it.first] }
                .filter { candidate ->
                    candidate.id !in visited &&
                        group.none { canonicalPair(it.id, candidate.id) in rejectedPairs }
                }
                .forEach { candidate ->
                    visited.add(candidate.id)
                    group.add(candidate)
                    queue.addLast(candidate.id)
                }
        }
        return group
    }

    private fun materializeCluster(
        members: List<MemoryGraphNode>,
        adjacency: Map<String, List<Pair<String, Float>>>,
    ): SuggestedMemoryCluster {
        val memberIds = members.map { it.id }.sorted()
        val id = MemoryClusterMetadata.deterministicClusterId(memberIds)
        val startMs = members.minOf { it.eventTimeMs }
        val endMs = members.maxOf { it.eventTimeMs }
        val clusterType = MemoryClusterMetadata.inferClusterType(members)
        val title = MemoryClusterMetadata.inferClusterTitle(members, clusterType)
        val edgeWeights = members.flatMap { m ->
            adjacency[m.id].orEmpty().filter { (otherId, _) -> otherId in memberIds }.map { it.second }
        }
        val confidence = if (edgeWeights.isEmpty()) EDGE_THRESHOLD else edgeWeights.average().toFloat()

        return SuggestedMemoryCluster(
            id = id,
            title = title,
            clusterType = clusterType,
            startMs = startMs,
            endMs = endMs,
            confidence = confidence.coerceIn(0f, 1f),
            memberIds = memberIds,
        )
    }

    internal fun isUniqueClusterEntity(entityType: String): Boolean = entityType in uniqueIdTypes
}

private object MemoryClusterMetadata {
    private val compatibleActivityPairs = listOf(
        SmartCategory.TRAVEL.collectionId to SmartCategory.TRAVEL.collectionId,
        SmartCategory.TRAVEL.collectionId to SmartCategory.PAYMENTS_FINANCE.collectionId,
        SmartCategory.TRAVEL.collectionId to SmartCategory.DOCUMENTS.collectionId,
        SmartCategory.SHOPPING.collectionId to SmartCategory.PAYMENTS_FINANCE.collectionId,
        SmartCategory.CAREER_INTERNSHIPS.collectionId to SmartCategory.EDUCATION.collectionId,
        SmartCategory.CAREER_INTERNSHIPS.collectionId to SmartCategory.DOCUMENTS.collectionId,
        SmartCategory.FOOD_RECIPES.collectionId to SmartCategory.PAYMENTS_FINANCE.collectionId,
    )

    fun hasCompatibleActivity(catsA: Set<String>, catsB: Set<String>): Boolean {
        if (catsA.isEmpty() || catsB.isEmpty()) return false
        return compatibleActivityPairs.any { (left, right) ->
            (left in catsA && right in catsB) || (right in catsA && left in catsB)
        }
    }

    fun overlapsAccepted(comp: List<MemoryGraphNode>, acceptedSets: List<Set<String>>): Boolean {
        val ids = comp.map { it.id }.toSet()
        return acceptedSets.any { accepted -> ids.count { it in accepted } >= 2 || accepted.containsAll(ids) }
    }

    fun cosineSimilarity(a: FloatArray?, b: FloatArray?): Float {
        if (a == null || b == null || a.size != b.size) return 0f
        var dot = 0f
        for (i in a.indices) dot += a[i] * b[i]
        return dot
    }
    fun inferClusterType(members: List<MemoryGraphNode>): String {
        val allCats = members.flatMap { it.categoryIds }.toSet()
        val hasVisualAnchor = members.any { it.visualTags.isNotEmpty() && it.topicTokens.isEmpty() }
        return when {
            SmartCategory.TRAVEL.collectionId in allCats -> "TRIP"
            SmartCategory.SHOPPING.collectionId in allCats -> "SHOPPING"
            SmartCategory.CAREER_INTERNSHIPS.collectionId in allCats ||
                SmartCategory.EDUCATION.collectionId in allCats -> "CAREER"
            hasVisualAnchor -> "VISUAL_STORY"
            else -> "ACTIVITY"
        }
    }

    fun inferClusterTitle(members: List<MemoryGraphNode>, clusterType: String): String {
        val topOrg = members.flatMap { it.organizations }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?.replaceFirstChar { it.titlecase(Locale.ROOT) }
        val topTopic = members.flatMap { it.topicTokens }
            .groupingBy { it }
            .eachCount()
            .filterKeys { it.length >= 4 }
            .maxByOrNull { it.value }
            ?.key
            ?.replaceFirstChar { it.titlecase(Locale.ROOT) }
        val topVisual = members.flatMap { it.visualTags }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?.replaceFirstChar { it.titlecase(Locale.ROOT) }

        val suffix = when (clusterType) {
            "TRIP" -> "Trip"
            "SHOPPING" -> "Shopping"
            "CAREER" -> "Opportunities"
            "VISUAL_STORY" -> "Moments"
            else -> "Memory"
        }
        val anchor = topTopic ?: topOrg ?: topVisual
        return if (anchor != null) "$anchor $suffix" else "$suffix Bundle (${members.size})"
    }

    fun deterministicClusterId(sortedMemberIds: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(sortedMemberIds.joinToString("|").toByteArray(StandardCharsets.UTF_8))
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        return "mem_$hex"
    }
}
