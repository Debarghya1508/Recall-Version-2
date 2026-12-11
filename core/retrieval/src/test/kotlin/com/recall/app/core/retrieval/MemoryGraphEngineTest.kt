package com.recall.app.core.retrieval

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.SmartCategory
import org.junit.Test

class MemoryGraphEngineTest {

    private fun node(
        id: String,
        hoursOffset: Long,
        categories: Set<String> = emptySet(),
        uniqueIds: Set<String> = emptySet(),
        orgs: Set<String> = emptySet(),
        topics: Set<String> = emptySet(),
        embedding: FloatArray? = null,
    ) = MemoryGraphNode(
        id = id,
        eventTimeMs = 1_765_000_000_000L + hoursOffset * 3_600_000L,
        categoryIds = categories,
        uniqueIdentifiers = uniqueIds,
        organizations = orgs,
        topicTokens = topics,
        normalizedEmbedding = embedding,
    )

    @Test
    fun `clusters trip tickets and hotel bookings via activity and topic signals`() {
        val flight = node(
            id = "flight_1",
            hoursOffset = 0,
            categories = setOf(SmartCategory.TRAVEL.collectionId),
            orgs = setOf("indigo"),
            topics = setOf("shimla", "flight", "boarding"),
            embedding = floatArrayOf(1f, 0f),
        )
        val hotel = node(
            id = "hotel_1",
            hoursOffset = 6,
            categories = setOf(SmartCategory.PAYMENTS_FINANCE.collectionId, SmartCategory.DOCUMENTS.collectionId),
            topics = setOf("shimla", "hotel", "residency"),
            embedding = floatArrayOf(0.8f, 0.6f),
        )
        val unrelated = node(
            id = "grocery_1",
            hoursOffset = 10,
            categories = setOf(SmartCategory.PAYMENTS_FINANCE.collectionId),
            topics = setOf("milk", "vegetables"),
            embedding = floatArrayOf(0f, 1f),
        )

        val clusters = MemoryGraphEngine.buildSuggestedClusters(
            nodes = listOf(flight, hotel, unrelated),
            rejectedPairs = emptySet(),
            acceptedMemberSets = emptyList(),
        )

        assertThat(clusters).hasSize(1)
        assertThat(clusters.first().memberIds).containsExactly("flight_1", "hotel_1")
        assertThat(clusters.first().clusterType).isEqualTo("TRIP")
        assertThat(clusters.first().title).contains("Shimla")
    }

    @Test
    fun `anti-merge guardrail prevents clustering two unrelated payments without shared entities`() {
        val pay1 = node(
            id = "upi_1",
            hoursOffset = 1,
            categories = setOf(SmartCategory.PAYMENTS_FINANCE.collectionId),
            orgs = setOf("swiggy"),
            topics = setOf("biryani", "dinner"),
            embedding = floatArrayOf(1f, 0f),
        )
        val pay2 = node(
            id = "upi_2",
            hoursOffset = 2,
            categories = setOf(SmartCategory.PAYMENTS_FINANCE.collectionId),
            orgs = setOf("bescom"),
            topics = setOf("electricity", "meter"),
            embedding = floatArrayOf(0f, 1f),
        )

        val clusters = MemoryGraphEngine.buildSuggestedClusters(
            nodes = listOf(pay1, pay2),
            rejectedPairs = emptySet(),
            acceptedMemberSets = emptyList(),
        )

        assertThat(clusters).isEmpty()
    }

    @Test
    fun `rejected pairs permanently suppress cluster regeneration even with matching pnr`() {
        val a = node(
            id = "a",
            hoursOffset = 0,
            uniqueIds = setOf("4829104821"),
            categories = setOf(SmartCategory.TRAVEL.collectionId),
        )
        val b = node(
            id = "b",
            hoursOffset = 1,
            uniqueIds = setOf("4829104821"),
            categories = setOf(SmartCategory.PAYMENTS_FINANCE.collectionId),
        )

        val suppressed = MemoryGraphEngine.buildSuggestedClusters(
            nodes = listOf(a, b),
            rejectedPairs = setOf(MemoryGraphEngine.canonicalPair("a", "b")),
            acceptedMemberSets = emptyList(),
        )
        assertThat(suppressed).isEmpty()
    }

    @Test
    fun `clusters textless same-day photo moments via shared visual object tags`() {
        val sunset1 = node("p1", hoursOffset = 1).copy(visualTags = setOf("sky", "sunset", "beach"))
        val sunset2 = node("p2", hoursOffset = 3).copy(visualTags = setOf("sunset", "beach", "water"))
        val isolated = node("p3", hoursOffset = 48).copy(visualTags = setOf("food", "plate"))

        val clusters = MemoryGraphEngine.buildSuggestedClusters(
            nodes = listOf(sunset1, sunset2, isolated),
            rejectedPairs = emptySet(),
            acceptedMemberSets = emptyList(),
        )

        assertThat(clusters).hasSize(1)
        assertThat(clusters.first().clusterType).isEqualTo("VISUAL_STORY")
        assertThat(clusters.first().memberIds).containsExactly("p1", "p2")
        assertThat(clusters.first().title).contains("Moments")
    }
}
