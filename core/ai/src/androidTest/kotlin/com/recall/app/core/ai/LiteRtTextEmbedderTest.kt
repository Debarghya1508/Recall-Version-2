package com.recall.app.core.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.model.AppResult
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiteRtTextEmbedderTest {

    private val noOpLogger = object : RecallLogger {
        override fun d(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, throwable: Throwable?) = Unit
        override fun e(tag: String, message: String, throwable: Throwable?) = Unit
    }

    @Test
    fun bundledModelProducesSemanticVectorsWithExpectedSimilarityOrdering() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val embedder = LiteRtTextEmbedder(context, Dispatchers.Default, noOpLogger)

        val result = embedder.embedBatch(
            listOf(
                "Train ticket booking PNR from New Delhi to Mumbai",
                "Railway reservation confirmation for Mumbai train journey",
                "Python binary search algorithm recursive implementation",
            ),
        )

        assertThat(result).isInstanceOf(AppResult.Success::class.java)
        val vectors = (result as AppResult.Success).value
        assertThat(vectors).hasSize(3)
        assertThat(vectors[0]).hasLength(embedder.dimension)

        val norm0 = sqrt(vectors[0].fold(0f) { acc, v -> acc + v * v })
        assertThat(norm0).isWithin(0.05f).of(1.0f)

        val simRelated = cosine(vectors[0], vectors[1])
        val simUnrelated = cosine(vectors[0], vectors[2])
        assertThat(simRelated).isGreaterThan(simUnrelated)
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        for (i in a.indices) dot += a[i] * b[i]
        return dot
    }
}
