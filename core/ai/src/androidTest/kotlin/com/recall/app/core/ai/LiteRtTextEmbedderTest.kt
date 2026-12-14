package com.recall.app.core.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.model.AppResult
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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

    @Test
    fun concurrentEmbedCallsAreSerializedWithoutCorruptingVectors() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val embedder = LiteRtTextEmbedder(context, Dispatchers.Default, noOpLogger)
        val prompts = listOf(
            "UPI payment receipt 500 rupees Swiggy food order",
            "IndiGo flight boarding pass DEL to BLR gate 12",
            "Kotlin coroutine Mutex thread safety synchronized interpreter",
            "Academic transcript Computer Science semester grades",
        )

        val baseline = prompts.map { prompt ->
            (embedder.embed(prompt) as AppResult.Success).value
        }

        val concurrent = (0 until 8).map { idx ->
            async(Dispatchers.Default) {
                idx % prompts.size to (embedder.embed(prompts[idx % prompts.size]) as AppResult.Success).value
            }
        }.awaitAll()

        concurrent.forEach { (promptIndex, vector) ->
            val expected = baseline[promptIndex]
            assertThat(vector).hasLength(expected.size)
            for (d in expected.indices) {
                assertThat(abs(vector[d] - expected[d])).isLessThan(1e-4f)
            }
        }
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        for (i in a.indices) dot += a[i] * b[i]
        return dot
    }
}
