package com.recall.app.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class UnifiedMemoryModelsTest {

    @Test
    fun `toMemoryItem maps screenshot summary and model space provenance deterministically`() {
        val summary = ScreenshotSummary(
            id = "m-1",
            thumbnailPath = "/tmp/m-1.webp",
            sourceUri = null,
            mediaStatus = MediaStatus.AVAILABLE,
            indexingStatus = IndexingStatus.INDEXED,
            capturedAtMs = 10_000L,
            contentDateMs = 9_500L,
            isFavorite = true,
            isSensitive = true,
            isDemo = false,
            categories = listOf(SmartCategory.PAYMENTS_FINANCE),
            isVaulted = true,
        )
        val prov = ModelProvenance(
            modelId = "all-minilm-l6-v2-int8",
            modelVersion = 1,
            dimension = 384,
        )

        val memory = summary.toMemoryItem(memoryType = MemoryType.PHOTO, modelProvenance = prov)

        assertThat(memory.memoryType).isEqualTo(MemoryType.PHOTO)
        assertThat(memory.stage).isEqualTo(IngestionStage.GRAPH_UPDATED)
        assertThat(memory.permissionState).isEqualTo(MemoryPermissionState.PRIVATE_OWNED)
        assertThat(memory.modelProvenance?.spaceKey).isEqualTo("all-minilm-l6-v2-int8_v1_d384_l2_unit")
    }

    @Test
    fun `ingestion stages form strict linear progression from DISCOVERED to GRAPH_UPDATED`() {
        val orders = IngestionStage.entries.map { it.orderIndex }
        assertThat(orders).containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8).inOrder()
        assertThat(IngestionStage.GRAPH_UPDATED.isTerminal()).isTrue()
        assertThat(IngestionStage.PUBLISHED.isTerminal()).isFalse()
    }
}
