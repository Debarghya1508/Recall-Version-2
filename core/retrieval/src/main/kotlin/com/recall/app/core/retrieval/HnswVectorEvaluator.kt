package com.recall.app.core.retrieval

import com.recall.app.core.database.VectorBlobCodec
import java.util.PriorityQueue
import kotlin.math.ln
import kotlin.random.Random

/**
 * Pure-Kotlin HNSW evaluator over Int8 quantized cosine vectors used in Phase 16 comparative
 * benchmarking against [PersistentQuantizedVectorEngine] exact quantized scan.
 */
class HnswVectorEvaluator(private val maxConnections: Int = 16, private val efConstruction: Int = 64, seed: Int = 42) {
    private class Node(val idx: Int, val record: VectorRecord, val level: Int, val layers: Array<IntArray>)

    private val rng = Random(seed)
    private val nodes = ArrayList<Node>()
    private var enterPointIdx: Int = -1
    private var maxLevel: Int = 0
    private val levelMult = 1.0 / ln(maxConnections.toDouble())

    fun build(records: List<VectorRecord>) {
        nodes.clear()
        enterPointIdx = -1
        maxLevel = 0
        records.forEach(::insert)
    }

    private fun insert(record: VectorRecord) {
        val idx = nodes.size
        val level = randomLevel()
        val node = Node(
            idx = idx,
            record = record,
            level = level,
            layers = Array(level + 1) { IntArray(0) },
        )
        nodes.add(node)
        if (enterPointIdx == -1) {
            enterPointIdx = 0
            maxLevel = level
            return
        }

        val queryFloat = VectorBlobCodec.dequantizeInt8(record.quantized, record.scale)
        var curr = enterPointIdx
        for (lc in maxLevel downTo level + 1) {
            curr = greedyClosest(queryFloat, curr, lc)
        }
        for (lc in minOf(level, maxLevel) downTo 0) {
            val candidates = searchLayer(queryFloat, curr, efConstruction, lc)
            val neighbors = candidates.take(maxConnections).map { it.first }
            node.layers[lc] = neighbors.toIntArray()
            for (nIdx in neighbors) {
                val neighborNode = nodes[nIdx]
                val existing = neighborNode.layers[lc]
                val merged = (existing.toList() + idx).distinct()
                neighborNode.layers[lc] = if (merged.size <= maxConnections) {
                    merged.toIntArray()
                } else {
                    val nFloat = VectorBlobCodec.dequantizeInt8(
                        neighborNode.record.quantized,
                        neighborNode.record.scale,
                    )
                    merged.sortedByDescending { mIdx ->
                        similarityFloatToInt8(nFloat, nodes[mIdx].record)
                    }.take(maxConnections).toIntArray()
                }
            }
            if (candidates.isNotEmpty()) curr = candidates.first().first
        }
        if (level > maxLevel) {
            maxLevel = level
            enterPointIdx = idx
        }
    }

    fun searchTopK(queryNormalized: FloatArray, topK: Int, efSearch: Int = 64): List<InMemoryVectorIndex.VectorHit> {
        if (enterPointIdx == -1) return emptyList()
        var curr = enterPointIdx
        for (lc in maxLevel downTo 1) {
            curr = greedyClosest(queryNormalized, curr, lc)
        }
        val candidates = searchLayer(queryNormalized, curr, maxOf(efSearch, topK), 0)
        val bestByMem = LinkedHashMap<String, InMemoryVectorIndex.VectorHit>(topK * 2)
        for ((idx, sim) in candidates) {
            val rec = nodes[idx].record
            val existing = bestByMem[rec.memoryId]
            if (existing == null || sim > existing.score) {
                bestByMem[rec.memoryId] = InMemoryVectorIndex.VectorHit(rec.memoryId, sim, rec.blockId)
            }
            if (bestByMem.size >= topK) break
        }
        return bestByMem.values.sortedByDescending { it.score }.take(topK)
    }

    private fun greedyClosest(query: FloatArray, entry: Int, level: Int): Int {
        var curr = entry
        var bestSim = similarityFloatToInt8(query, nodes[curr].record)
        var improved = true
        while (improved) {
            improved = false
            for (nIdx in nodes[curr].layers[level]) {
                val s = similarityFloatToInt8(query, nodes[nIdx].record)
                if (s > bestSim) {
                    bestSim = s
                    curr = nIdx
                    improved = true
                }
            }
        }
        return curr
    }

    private fun searchLayer(query: FloatArray, entry: Int, ef: Int, level: Int): List<Pair<Int, Float>> {
        val visited = HashSet<Int>(ef * 2)
        val candidates = PriorityQueue<Pair<Int, Float>> { a, b -> b.second.compareTo(a.second) }
        val results = PriorityQueue<Pair<Int, Float>> { a, b -> a.second.compareTo(b.second) }

        val entrySim = similarityFloatToInt8(query, nodes[entry].record)
        visited.add(entry)
        candidates.add(entry to entrySim)
        results.add(entry to entrySim)

        var canExpand = candidates.isNotEmpty()
        while (canExpand) {
            val top = candidates.poll()
            val worstRes = results.peek()?.second ?: -1f
            if (top == null || (top.second < worstRes && results.size >= ef)) {
                canExpand = false
            } else {
                expandNeighbors(query, nodes[top.first].layers[level], ef, visited, candidates, results)
                canExpand = candidates.isNotEmpty()
            }
        }
        return results.sortedByDescending { it.second }
    }

    private fun expandNeighbors(
        query: FloatArray,
        neighbors: IntArray,
        ef: Int,
        visited: HashSet<Int>,
        candidates: PriorityQueue<Pair<Int, Float>>,
        results: PriorityQueue<Pair<Int, Float>>,
    ) {
        for (nIdx in neighbors) {
            if (!visited.add(nIdx)) continue
            val sim = similarityFloatToInt8(query, nodes[nIdx].record)
            if (results.size < ef || sim > (results.peek()?.second ?: -1f)) {
                candidates.add(nIdx to sim)
                results.add(nIdx to sim)
                if (results.size > ef) results.poll()
            }
        }
    }

    private fun similarityFloatToInt8(query: FloatArray, rec: VectorRecord): Float =
        VectorBlobCodec.dotProductNormalizedInt8(query, rec.quantized, rec.scale)

    private fun randomLevel(): Int {
        val r = rng.nextDouble().coerceAtLeast(1e-9)
        return (-ln(r) * levelMult).toInt().coerceIn(0, 8)
    }
}
