package com.recall.app.core.retrieval

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.model.ModelProvenance
import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test

class VectorIndexEngineTest {

    private val tempDirs = mutableListOf<File>()

    @After
    fun cleanUp() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    private fun newTempDir(): File = Files.createTempDirectory("recall_vec_test_").toFile().also(tempDirs::add)

    private fun noOpLogger() = object : RecallLogger {
        override fun d(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, throwable: Throwable?) = Unit
        override fun e(tag: String, message: String, throwable: Throwable?) = Unit
    }

    private fun fakeClock(start: Long = 10_000L) = object : TimeProvider {
        var now = start
        override fun nowEpochMs(): Long = ++now
    }

    private fun makeRandomUnitVector(seed: Int, dim: Int = 384): FloatArray {
        val rng = Random(seed)
        val raw = FloatArray(dim) { (rng.nextFloat() * 2f) - 1f }
        return VectorBlobCodec.l2Normalize(raw)
    }

    private fun makeRecord(id: String, seed: Int, dim: Int = 384): VectorRecord {
        val q = VectorBlobCodec.quantizeInt8(makeRandomUnitVector(seed, dim))
        return VectorRecord(memoryId = id, chunkIndex = 0, blockId = "${id}_b0", quantized = q.bytes, scale = q.scale)
    }

    @Test
    fun `persists across process restarts, supports incremental upsert delete, compaction, and rollback`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val root = newTempDir()
        val space = ModelProvenance("all-minilm-l6-v2-int8", 1, 384)

        val engine1 = PersistentQuantizedVectorEngine(root, fakeClock(), noOpLogger(), dispatcher, dispatcher)
        val initialReport = engine1.loadOrCreate(space) {
            listOf(makeRecord("m1", 1), makeRecord("m2", 2))
        }
        assertThat(initialReport.valid).isTrue()
        assertThat(initialReport.activeGeneration).isEqualTo(1L)
        assertThat(initialReport.rebuiltFromOracle).isTrue()

        // Incremental upsert + tombstone delete
        engine1.upsertBatch(space, "m3", listOf(makeRecord("m3", 3)))
        engine1.markDeleted(space, setOf("m1"))
        assertThat(engine1.activeCount(space)).isEqualTo(2)

        // Restart in fresh instance -> must reload gen 1 + delta + tombstone without calling oracle!
        val engine2 = PersistentQuantizedVectorEngine(root, fakeClock(), noOpLogger(), dispatcher, dispatcher)
        var oracleCalled = false
        val reloadReport = engine2.loadOrCreate(space) {
            oracleCalled = true
            emptyList()
        }
        assertThat(oracleCalled).isFalse()
        assertThat(reloadReport.valid).isTrue()
        assertThat(reloadReport.recordCount).isEqualTo(2)

        val hits = engine2.searchTopK(space, makeRandomUnitVector(3), topK = 5, minScore = 0.1f)
        assertThat(hits.map { it.screenshotId }).contains("m3")
        assertThat(hits.map { it.screenshotId }).doesNotContain("m1")

        // Compact & publish gen 2
        val gen2 = engine2.compactAndPublishGeneration(space)
        assertThat(gen2.generation).isEqualTo(2L)
        assertThat(gen2.activeCount).isEqualTo(2)
        assertThat(engine2.validateIntegrity(space).valid).isTrue()

        // Corrupt gen 2 binary -> verify validateIntegrity fails AND loadOrCreate rolls back cleanly to gen 1!
        val gen2Bin = File(root, "${space.spaceKey}/gen_2/vectors.bin")
        val corrupted = gen2Bin.readBytes().apply { this[10] = (this[10].toInt() xor 0xFF).toByte() }
        gen2Bin.writeBytes(corrupted)
        assertThat(engine2.validateIntegrity(space).valid).isFalse()

        val engine3 = PersistentQuantizedVectorEngine(root, fakeClock(), noOpLogger(), dispatcher, dispatcher)
        val recovered = engine3.loadOrCreate(space) { emptyList() }
        assertThat(recovered.valid).isTrue()
        assertThat(recovered.rolledBackFromCorrupt).isTrue()
        assertThat(recovered.activeGeneration).isEqualTo(1L)
    }

    @Test
    fun `isolates incompatible model spaces and handles concurrent searches during background writes`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val root = newTempDir()
        val engine = PersistentQuantizedVectorEngine(root, fakeClock(), noOpLogger(), dispatcher, dispatcher)

        val minilm = ModelProvenance("all-minilm", 1, 384)
        val multi = ModelProvenance("multilingual-e5", 2, 512)

        engine.loadOrCreate(minilm) { listOf(makeRecord("a1", 10, 384)) }
        engine.loadOrCreate(multi) { listOf(makeRecord("b1", 10, 512)) }

        assertThat(engine.activeCount(minilm)).isEqualTo(1)
        assertThat(engine.activeCount(multi)).isEqualTo(1)
        // Searching with 384-d query on 512-d space safely returns empty rather than mixing spaces
        assertThat(engine.searchTopK(multi, makeRandomUnitVector(10, 384), minScore = 0.0f)).isEmpty()

        coroutineScope {
            val writer = async {
                for (i in 1..40) {
                    engine.upsertBatch(minilm, "batch-$i", listOf(makeRecord("batch-$i", 100 + i, 384)))
                }
            }
            val reader = async {
                repeat(20) {
                    val res = engine.searchTopK(minilm, makeRandomUnitVector(10, 384), minScore = 0.0f)
                    assertThat(res).isNotEmpty()
                }
            }
            writer.await()
            reader.await()
        }
        assertThat(engine.activeCount(minilm)).isEqualTo(41)
    }

    @Test
    fun `comparative evaluation of quantized persistent exact scan vs pure-Kotlin HNSW on 1000 vectors`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val root = newTempDir()
        val space = ModelProvenance("eval-space", 1, 384)
        val engine = PersistentQuantizedVectorEngine(root, fakeClock(), noOpLogger(), dispatcher, dispatcher)

        val records = (0 until 1_000).map { i -> makeRecord("doc_$i", seed = i + 1, dim = 384) }
        val exactStart = System.nanoTime()
        engine.loadOrCreate(space) { records }
        val exactBuildMs = (System.nanoTime() - exactStart) / 1_000_000.0

        val hnsw = HnswVectorEvaluator(maxConnections = 16, efConstruction = 64)
        val hnswStart = System.nanoTime()
        hnsw.build(records)
        val hnswBuildMs = (System.nanoTime() - hnswStart) / 1_000_000.0

        val queries = (0 until 20).map { q -> makeRandomUnitVector(seed = q * 37 + 1, dim = 384) }
        var recallSum = 0.0
        for (q in queries) {
            val oracle = engine.searchTopK(space, q, topK = 10, minScore = -1f).map { it.screenshotId }.toSet()
            val approx = hnsw.searchTopK(q, topK = 10, efSearch = 64).map { it.screenshotId }.toSet()
            recallSum += oracle.intersect(approx).size / 10.0
        }
        val annRecall10 = recallSum / queries.size
        println(
            "PHASE16_VEC_EVAL exactBuildMs=%.2f hnswBuildMs=%.2f hnswRecallAt10=%.3f".format(
                exactBuildMs,
                hnswBuildMs,
                annRecall10,
            ),
        )
        assertThat(annRecall10).isAtLeast(0.75)
        assertThat(engine.validateIntegrity(space).valid).isTrue()
        assertThat(engine.currentManifest(space)?.binaryBytes ?: 0L).isLessThan(600_000L)
    }
}
