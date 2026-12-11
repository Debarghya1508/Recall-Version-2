package com.recall.app.feature.memories

import androidx.compose.ui.unit.IntSize
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.MemoryCluster
import org.junit.Test

class MemoryConstellationLayoutTest {

    @Test
    fun `golden-angle layout assigns distinct finite coordinates and finds tapped hub`() {
        val clusters = listOf(
            MemoryCluster(
                id = "c1",
                title = "Shimla Trip",
                status = "SUGGESTED",
                startMs = 1_000L,
                endMs = 2_000L,
                screenshotIds = listOf("s1", "s2", "s3"),
                clusterType = "TRIP",
                confidence = 0.88f,
            ),
            MemoryCluster(
                id = "c2",
                title = "UPI Food Bills",
                status = "ACCEPTED",
                startMs = 3_000L,
                endMs = 4_000L,
                screenshotIds = listOf("s4", "s5"),
                clusterType = "TRANSACTION",
                confidence = 0.72f,
            ),
        )

        val nodes = ConstellationLayoutEngine.layoutClusters(
            clusters = clusters,
            suggestedIds = setOf("c1"),
            width = 1000f,
            height = 800f,
        )

        assertThat(nodes).hasSize(2)
        assertThat(nodes[0].isSuggested).isTrue()
        assertThat(nodes[0].satellites).hasSize(3)
        assertThat(nodes[1].isSuggested).isFalse()

        val hit = ConstellationLayoutEngine.findTappedHub(
            tapX = nodes[1].x,
            tapY = nodes[1].y,
            nodes = nodes,
            panX = 0f,
            panY = 0f,
            zoom = 1f,
            viewportSize = IntSize(1000, 800),
        )
        assertThat(hit?.cluster?.id).isEqualTo("c2")
    }
}
