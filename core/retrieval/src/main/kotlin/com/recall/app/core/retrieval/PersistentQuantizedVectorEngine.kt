package com.recall.app.core.retrieval

import android.content.Context
import com.recall.app.core.common.DefaultDispatcher
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.model.ModelProvenance
import com.recall.app.core.retrieval.VectorGenerationCodec.DELTA_PREFIX
import com.recall.app.core.retrieval.VectorGenerationCodec.GEN_PREFIX
import com.recall.app.core.retrieval.VectorGenerationCodec.HEADER_PLUS_CRC_MIN_BYTES
import com.recall.app.core.retrieval.VectorGenerationCodec.MANIFEST_FILE
import com.recall.app.core.retrieval.VectorGenerationCodec.POINTER_CURRENT
import com.recall.app.core.retrieval.VectorGenerationCodec.POINTER_PREVIOUS
import com.recall.app.core.retrieval.VectorGenerationCodec.TOMBSTONE_PREFIX
import com.recall.app.core.retrieval.VectorGenerationCodec.VECTORS_BIN
import com.recall.app.core.retrieval.VectorGenerationCodec.hasValidHeader
import com.recall.app.core.retrieval.VectorGenerationCodec.readManifest
import com.recall.app.core.retrieval.VectorGenerationCodec.readPointer
import com.recall.app.core.retrieval.VectorGenerationCodec.readSingleRecord
import com.recall.app.core.retrieval.VectorGenerationCodec.sanitizeDirName
import com.recall.app.core.retrieval.VectorGenerationCodec.writeGenerationPayload
import com.recall.app.core.retrieval.VectorGenerationCodec.writeManifest
import com.recall.app.core.retrieval.VectorGenerationCodec.writePointerAtomic
import com.recall.app.core.retrieval.VectorGenerationCodec.writeSingleRecord
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Crash-resilient persistent Int8 vector index backed by checksummed generation binaries,
 * append-only delta logs, persisted tombstones, atomic pointer swaps, and automatic rollback.
 *
 * Read queries run lock-free against an immutable [SpaceState] snapshot while mutations serialize
 * per space via a dedicated coroutine mutex and publish updated snapshots atomically.
 */
@Singleton
class PersistentQuantizedVectorEngine(
    private val rootDir: File,
    private val timeProvider: TimeProvider,
    private val logger: RecallLogger,
    private val ioDispatcher: CoroutineDispatcher,
    private val defaultDispatcher: CoroutineDispatcher,
    private val compactionThreshold: Int = DEFAULT_COMPACTION_THRESHOLD,
) : VectorIndexEngine {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        timeProvider: TimeProvider,
        logger: RecallLogger,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
        @DefaultDispatcher defaultDispatcher: CoroutineDispatcher,
    ) : this(
        rootDir = File(context.filesDir, INDEX_DIR_NAME),
        timeProvider = timeProvider,
        logger = logger,
        ioDispatcher = ioDispatcher,
        defaultDispatcher = defaultDispatcher,
        compactionThreshold = DEFAULT_COMPACTION_THRESHOLD,
    )

    private class SpaceRuntime {
        val writeMutex = Mutex()
        var byMemoryId: LinkedHashMap<String, List<VectorRecord>> = LinkedHashMap()
        var tombstones: HashSet<String> = HashSet()
        var deltaMutations: Int = 0
        var activeGeneration: Long = 0L
        var manifest: IndexGenerationManifest? = null

        @Volatile
        var snapshot: Array<VectorRecord> = emptyArray()
    }

    private val spaces = ConcurrentHashMap<String, SpaceRuntime>()

    private fun spaceRuntime(space: ModelProvenance): SpaceRuntime =
        spaces.computeIfAbsent(space.spaceKey) { SpaceRuntime() }

    private fun spaceDir(space: ModelProvenance): File = File(rootDir, sanitizeDirName(space.spaceKey))

    override suspend fun loadOrCreate(
        space: ModelProvenance,
        oracleLoader: suspend () -> List<VectorRecord>,
    ): IndexIntegrityReport = withContext(ioDispatcher) {
        val runtime = spaceRuntime(space)
        runtime.writeMutex.withLock {
            val dir = spaceDir(space).apply { mkdirs() }
            val currentGen = readPointer(File(dir, POINTER_CURRENT))
            if (currentGen != null) {
                val loaded = tryLoadGenerationLocked(dir, space, currentGen)
                if (loaded != null) {
                    applyLoadedLocked(runtime, currentGen, loaded)
                    applyDeltaAndTombstonesLocked(dir, runtime, space.dimension)
                    return@withLock IndexIntegrityReport(
                        valid = true,
                        activeGeneration = runtime.activeGeneration,
                        recordCount = runtime.snapshot.size,
                    )
                }

                // Current generation failed integrity verification; attempt rollback to previous verified gen.
                val prevGen = readPointer(File(dir, POINTER_PREVIOUS))
                if (prevGen != null && prevGen != currentGen) {
                    val prevLoaded = tryLoadGenerationLocked(dir, space, prevGen)
                    if (prevLoaded != null) {
                        writePointerAtomic(File(dir, POINTER_CURRENT), prevGen.toString())
                        applyLoadedLocked(runtime, prevGen, prevLoaded)
                        applyDeltaAndTombstonesLocked(dir, runtime, space.dimension)
                        logger.w(TAG, "Rolled back corrupt vector index gen=$currentGen -> gen=$prevGen")
                        return@withLock IndexIntegrityReport(
                            valid = true,
                            activeGeneration = runtime.activeGeneration,
                            recordCount = runtime.snapshot.size,
                            rolledBackFromCorrupt = true,
                            reason = "Recovered from corrupt generation $currentGen",
                        )
                    }
                }
            }

            // No valid persistent generation exists; deterministically rebuild from Room oracle.
            val oracleRecords = oracleLoader().filter { it.quantized.size == space.dimension }
            runtime.byMemoryId.clear()
            oracleRecords.groupBy { it.memoryId }.forEach { (mid, list) ->
                runtime.byMemoryId[mid] = list
            }
            runtime.tombstones.clear()
            runtime.deltaMutations = 0
            val nextGen = (currentGen ?: 0L).coerceAtLeast(0L) + 1L
            val manifest = writeAndActivateGenerationLocked(dir, space, nextGen, runtime)
            rebuildSnapshotLocked(runtime)
            IndexIntegrityReport(
                valid = true,
                activeGeneration = manifest.generation,
                recordCount = manifest.activeCount,
                rebuiltFromOracle = true,
                reason = if (currentGen != null) "Rebuilt from oracle after checksum mismatch" else null,
            )
        }
    }

    override suspend fun upsertBatch(space: ModelProvenance, memoryId: String, records: List<VectorRecord>): Unit =
        withContext(ioDispatcher) {
            val validRecords = records.filter { it.memoryId == memoryId && it.quantized.size == space.dimension }
            val runtime = spaceRuntime(space)
            runtime.writeMutex.withLock {
                val dir = spaceDir(space).apply { mkdirs() }
                if (validRecords.isEmpty()) {
                    runtime.byMemoryId.remove(memoryId)
                    runtime.tombstones.add(memoryId)
                    appendTombstonesFile(dir, runtime.activeGeneration, setOf(memoryId))
                } else {
                    runtime.tombstones.remove(memoryId)
                    runtime.byMemoryId[memoryId] = validRecords
                    appendDeltaRecordLocked(dir, runtime.activeGeneration, validRecords)
                }
                runtime.deltaMutations += 1
                rebuildSnapshotLocked(runtime)
                if (runtime.deltaMutations >= compactionThreshold) {
                    val nextGen = (runtime.activeGeneration + 1L).coerceAtLeast(1L)
                    writeAndActivateGenerationLocked(dir, space, nextGen, runtime)
                }
            }
        }

    override suspend fun markDeleted(space: ModelProvenance, memoryIds: Set<String>): Unit = withContext(ioDispatcher) {
        if (memoryIds.isEmpty()) return@withContext
        val runtime = spaceRuntime(space)
        runtime.writeMutex.withLock {
            val dir = spaceDir(space).apply { mkdirs() }
            var removedAny = false
            memoryIds.forEach { mid ->
                if (runtime.byMemoryId.remove(mid) != null) removedAny = true
                if (runtime.tombstones.add(mid)) removedAny = true
            }
            if (!removedAny) return@withLock

            appendTombstonesFile(dir, runtime.activeGeneration, memoryIds)
            runtime.deltaMutations += memoryIds.size
            rebuildSnapshotLocked(runtime)
            if (runtime.deltaMutations >= compactionThreshold) {
                val nextGen = (runtime.activeGeneration + 1L).coerceAtLeast(1L)
                writeAndActivateGenerationLocked(dir, space, nextGen, runtime)
            }
        }
    }

    override suspend fun searchTopK(
        space: ModelProvenance,
        queryNormalized: FloatArray,
        allowedMemoryIds: Set<String>?,
        topK: Int,
        minScore: Float,
    ): List<InMemoryVectorIndex.VectorHit> = withContext(defaultDispatcher) {
        val runtime = spaceRuntime(space)
        val snapshot = runtime.snapshot
        if (snapshot.isEmpty() || queryNormalized.size != space.dimension) return@withContext emptyList()

        val initialCap = min(topK * 4, snapshot.size).coerceAtLeast(16)
        val bestByMemory = HashMap<String, InMemoryVectorIndex.VectorHit>(initialCap)
        val queryDim = queryNormalized.size

        for (i in snapshot.indices) {
            val entry = snapshot[i]
            val allowed = allowedMemoryIds == null || entry.memoryId in allowedMemoryIds
            if (!allowed || entry.quantized.size != queryDim) continue

            val sim = VectorBlobCodec.dotProductNormalizedInt8(queryNormalized, entry.quantized, entry.scale)
            val existing = bestByMemory[entry.memoryId]
            if (sim >= minScore && (existing == null || sim > existing.score)) {
                bestByMemory[entry.memoryId] = InMemoryVectorIndex.VectorHit(
                    screenshotId = entry.memoryId,
                    score = sim,
                    bestBlockId = entry.blockId,
                )
            }
        }

        bestByMemory.values
            .sortedByDescending { it.score }
            .take(topK)
    }

    override suspend fun compactAndPublishGeneration(space: ModelProvenance): IndexGenerationManifest =
        withContext(ioDispatcher) {
            val runtime = spaceRuntime(space)
            runtime.writeMutex.withLock {
                val dir = spaceDir(space).apply { mkdirs() }
                val nextGen = (runtime.activeGeneration + 1L).coerceAtLeast(1L)
                writeAndActivateGenerationLocked(dir, space, nextGen, runtime)
            }
        }

    override suspend fun validateIntegrity(space: ModelProvenance): IndexIntegrityReport = withContext(ioDispatcher) {
        val dir = spaceDir(space)
        val currentGen = readPointer(File(dir, POINTER_CURRENT))
            ?: return@withContext IndexIntegrityReport(
                valid = false,
                activeGeneration = null,
                recordCount = 0,
                reason = "No active generation pointer",
            )
        val loaded = tryLoadGenerationLocked(dir, space, currentGen)
        if (loaded == null) {
            IndexIntegrityReport(
                valid = false,
                activeGeneration = currentGen,
                recordCount = 0,
                reason = "CRC32 checksum mismatch or truncated binary in generation $currentGen",
            )
        } else {
            IndexIntegrityReport(
                valid = true,
                activeGeneration = currentGen,
                recordCount = loaded.records.size,
            )
        }
    }

    override suspend fun rollbackToPreviousVerified(space: ModelProvenance): Boolean = withContext(ioDispatcher) {
        val runtime = spaceRuntime(space)
        runtime.writeMutex.withLock {
            val dir = spaceDir(space)
            val prevGen = readPointer(File(dir, POINTER_PREVIOUS)) ?: return@withContext false
            val loaded = tryLoadGenerationLocked(dir, space, prevGen) ?: return@withContext false
            writePointerAtomic(File(dir, POINTER_CURRENT), prevGen.toString())
            applyLoadedLocked(runtime, prevGen, loaded)
            applyDeltaAndTombstonesLocked(dir, runtime, space.dimension)
            true
        }
    }

    override suspend fun activeCount(space: ModelProvenance): Int = spaceRuntime(space).snapshot.size

    override suspend fun currentManifest(space: ModelProvenance): IndexGenerationManifest? =
        spaceRuntime(space).manifest

    override suspend fun clearSpace(space: ModelProvenance) = withContext(ioDispatcher) {
        val runtime = spaceRuntime(space)
        runtime.writeMutex.withLock {
            runtime.byMemoryId.clear()
            runtime.tombstones.clear()
            runtime.deltaMutations = 0
            runtime.activeGeneration = 0L
            runtime.manifest = null
            runtime.snapshot = emptyArray()
            spaceDir(space).deleteRecursively()
        }
        Unit
    }

    private data class LoadedGeneration(val records: List<VectorRecord>, val manifest: IndexGenerationManifest)

    private fun tryLoadGenerationLocked(dir: File, space: ModelProvenance, gen: Long): LoadedGeneration? {
        val genDir = File(dir, "$GEN_PREFIX$gen")
        val binFile = File(genDir, VECTORS_BIN)
        if (!binFile.isFile || binFile.length() < HEADER_PLUS_CRC_MIN_BYTES) return null

        return runCatching {
            val totalLen = binFile.length()
            val payloadLen = totalLen - Long.SIZE_BYTES
            val bytes = binFile.readBytes()
            val crc = CRC32().apply { update(bytes, 0, payloadLen.toInt()) }.value
            val expectedCrc = ByteBuffer.wrap(bytes, payloadLen.toInt(), Long.SIZE_BYTES).long
            if (crc != expectedCrc) return null

            val dis = DataInputStream(bytes.inputStream(0, payloadLen.toInt()))
            val magic = dis.readInt()
            val fileGen = dis.readLong()
            val dim = dis.readInt()
            val count = dis.readInt()
            if (!hasValidHeader(magic, fileGen, dim, count, gen, space.dimension)) return null

            val records = ArrayList<VectorRecord>(count)
            repeat(count) {
                records.add(readSingleRecord(dis, dim))
            }
            val manifest = readManifest(File(genDir, MANIFEST_FILE), space, gen, count, totalLen, crc)
            LoadedGeneration(records, manifest)
        }.getOrNull()
    }

    private fun applyLoadedLocked(runtime: SpaceRuntime, gen: Long, loaded: LoadedGeneration) {
        runtime.byMemoryId.clear()
        loaded.records.groupBy { it.memoryId }.forEach { (mid, list) ->
            runtime.byMemoryId[mid] = list
        }
        runtime.tombstones.clear()
        runtime.deltaMutations = 0
        runtime.activeGeneration = gen
        runtime.manifest = loaded.manifest
        rebuildSnapshotLocked(runtime)
    }

    private fun applyDeltaAndTombstonesLocked(dir: File, runtime: SpaceRuntime, dim: Int) {
        val gen = runtime.activeGeneration
        val tombFile = File(dir, "$TOMBSTONE_PREFIX$gen.txt")
        if (tombFile.isFile) {
            tombFile.readLines(StandardCharsets.UTF_8)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { mid ->
                    runtime.byMemoryId.remove(mid)
                    runtime.tombstones.add(mid)
                }
        }
        val deltaFile = File(dir, "$DELTA_PREFIX$gen.bin")
        if (deltaFile.isFile && deltaFile.length() > 0L) {
            runCatching {
                DataInputStream(BufferedInputStream(FileInputStream(deltaFile))).use { dis ->
                    val batchByMemory = LinkedHashMap<String, MutableList<VectorRecord>>()
                    while (true) {
                        val rec = try {
                            readSingleRecord(dis, dim)
                        } catch (_: EOFException) {
                            break
                        }
                        batchByMemory.getOrPut(rec.memoryId) { mutableListOf() }.add(rec)
                    }
                    batchByMemory.forEach { (mid, recs) ->
                        runtime.tombstones.remove(mid)
                        runtime.byMemoryId[mid] = recs
                    }
                }
            }
        }
        rebuildSnapshotLocked(runtime)
    }

    private fun writeAndActivateGenerationLocked(
        dir: File,
        space: ModelProvenance,
        nextGen: Long,
        runtime: SpaceRuntime,
    ): IndexGenerationManifest {
        val genDir = File(dir, "$GEN_PREFIX$nextGen")
        val tempGenDir = File(dir, "${GEN_PREFIX}$nextGen.tmp").apply {
            deleteRecursively()
            mkdirs()
        }
        val allRecords = runtime.byMemoryId.values.flatten()
        val tempBin = File(tempGenDir, VECTORS_BIN)
        val crc = writeGenerationPayload(tempBin, nextGen, space.dimension, allRecords)

        val manifest = IndexGenerationManifest(
            generation = nextGen,
            spaceKey = space.spaceKey,
            activeCount = allRecords.size,
            tombstoneCount = runtime.tombstones.size,
            binaryBytes = tempBin.length(),
            crc32 = crc,
            createdAtMs = timeProvider.nowEpochMs(),
            verified = true,
        )
        writeManifest(File(tempGenDir, MANIFEST_FILE), manifest)

        genDir.deleteRecursively()
        check(tempGenDir.renameTo(genDir)) { "Atomic generation publish failed for gen=$nextGen" }

        val prevGen = runtime.activeGeneration.takeIf { it > 0L && it != nextGen }
        if (prevGen != null) {
            writePointerAtomic(File(dir, POINTER_PREVIOUS), prevGen.toString())
        }
        writePointerAtomic(File(dir, POINTER_CURRENT), nextGen.toString())
        cleanupObsoleteArtifactsLocked(dir, nextGen, prevGen)

        runtime.tombstones.clear()
        runtime.deltaMutations = 0
        runtime.activeGeneration = nextGen
        runtime.manifest = manifest
        return manifest
    }

    private fun cleanupObsoleteArtifactsLocked(dir: File, nextGen: Long, prevGen: Long?) {
        dir.listFiles().orEmpty().forEach { entry ->
            when {
                entry.name.startsWith(DELTA_PREFIX) || entry.name.startsWith(TOMBSTONE_PREFIX) -> entry.delete()
                entry.isDirectory && entry.name.startsWith(GEN_PREFIX) -> {
                    val g = entry.name.removePrefix(GEN_PREFIX).toLongOrNull()
                    if (g != null && g != nextGen && g != prevGen) entry.deleteRecursively()
                }
            }
        }
    }

    private fun appendDeltaRecordLocked(dir: File, gen: Long, records: List<VectorRecord>) {
        val deltaFile = File(dir, "$DELTA_PREFIX$gen.bin")
        DataOutputStream(BufferedOutputStream(FileOutputStream(deltaFile, true))).use { dos ->
            records.forEach { rec -> writeSingleRecord(dos, rec) }
        }
    }

    private fun appendTombstonesFile(dir: File, gen: Long, ids: Set<String>) {
        val tombFile = File(dir, "$TOMBSTONE_PREFIX$gen.txt")
        FileOutputStream(tombFile, true).bufferedWriter(StandardCharsets.UTF_8).use { writer ->
            ids.forEach { id ->
                writer.write(id)
                writer.newLine()
            }
        }
    }

    private fun rebuildSnapshotLocked(runtime: SpaceRuntime) {
        val total = runtime.byMemoryId.values.sumOf { it.size }
        val flat = ArrayList<VectorRecord>(total)
        runtime.byMemoryId.values.forEach { flat.addAll(it) }
        runtime.snapshot = flat.toTypedArray()
    }

    companion object {
        const val INDEX_DIR_NAME = "recall_vector_indexes"
        const val DEFAULT_COMPACTION_THRESHOLD = 128
        private const val TAG = "PersistentVectorEngine"
    }
}

private object VectorGenerationCodec {
    const val MAGIC_RCV2 = 0x52435632 // "RCV2"
    const val HEADER_PLUS_CRC_MIN_BYTES = 28L
    const val GEN_PREFIX = "gen_"
    const val DELTA_PREFIX = "delta_"
    const val TOMBSTONE_PREFIX = "tombstones_"
    const val VECTORS_BIN = "vectors.bin"
    const val MANIFEST_FILE = "manifest.properties"
    const val POINTER_CURRENT = "CURRENT"
    const val POINTER_PREVIOUS = "PREVIOUS"

    fun hasValidHeader(magic: Int, fileGen: Long, dim: Int, count: Int, expectedGen: Long, expectedDim: Int): Boolean =
        magic == MAGIC_RCV2 && fileGen == expectedGen && dim == expectedDim && count >= 0

    fun writeGenerationPayload(targetBin: File, gen: Long, dimension: Int, records: List<VectorRecord>): Long {
        val binOut = ByteArrayOutputStream(records.size * (dimension + 48) + 32)
        DataOutputStream(binOut).use { dos ->
            dos.writeInt(MAGIC_RCV2)
            dos.writeLong(gen)
            dos.writeInt(dimension)
            dos.writeInt(records.size)
            records.forEach { rec -> writeSingleRecord(dos, rec) }
        }
        val payload = binOut.toByteArray()
        val crc = CRC32().apply { update(payload) }.value
        FileOutputStream(targetBin).use { fos ->
            BufferedOutputStream(fos).use { bos ->
                bos.write(payload)
                bos.write(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(crc).array())
                bos.flush()
            }
        }
        return crc
    }

    fun writeSingleRecord(dos: DataOutputStream, rec: VectorRecord) {
        dos.writeInt(rec.chunkIndex)
        dos.writeFloat(rec.scale)
        val memBytes = rec.memoryId.toByteArray(StandardCharsets.UTF_8)
        dos.writeShort(memBytes.size)
        dos.write(memBytes)
        val blkBytes = rec.blockId?.toByteArray(StandardCharsets.UTF_8)
        dos.writeShort(blkBytes?.size ?: -1)
        if (blkBytes != null) dos.write(blkBytes)
        dos.write(rec.quantized)
    }

    fun readSingleRecord(dis: DataInputStream, dim: Int): VectorRecord {
        val chunkIndex = dis.readInt()
        val scale = dis.readFloat()
        val memLen = dis.readUnsignedShort()
        val memBytes = ByteArray(memLen)
        dis.readFully(memBytes)
        val blkLen = dis.readShort().toInt()
        val blockId = if (blkLen >= 0) {
            val b = ByteArray(blkLen)
            dis.readFully(b)
            String(b, StandardCharsets.UTF_8)
        } else {
            null
        }
        val q = ByteArray(dim)
        dis.readFully(q)
        return VectorRecord(
            memoryId = String(memBytes, StandardCharsets.UTF_8),
            chunkIndex = chunkIndex,
            blockId = blockId,
            quantized = q,
            scale = scale,
        )
    }

    fun readPointer(file: File): Long? =
        if (!file.isFile) null else runCatching { file.readText(StandardCharsets.UTF_8).trim().toLong() }.getOrNull()

    fun writePointerAtomic(target: File, value: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(value, StandardCharsets.UTF_8)
        target.delete()
        tmp.renameTo(target)
    }

    fun writeManifest(file: File, m: IndexGenerationManifest) {
        val props = Properties().apply {
            setProperty("generation", m.generation.toString())
            setProperty("spaceKey", m.spaceKey)
            setProperty("activeCount", m.activeCount.toString())
            setProperty("tombstoneCount", m.tombstoneCount.toString())
            setProperty("binaryBytes", m.binaryBytes.toString())
            setProperty("crc32", m.crc32.toString())
            setProperty("createdAtMs", m.createdAtMs.toString())
            setProperty("verified", m.verified.toString())
        }
        FileOutputStream(file).use { props.store(it, "Recall Vector Generation Manifest") }
    }

    fun readManifest(
        file: File,
        space: ModelProvenance,
        gen: Long,
        count: Int,
        bytes: Long,
        crc: Long,
    ): IndexGenerationManifest {
        val props = Properties()
        if (file.isFile) {
            runCatching { FileInputStream(file).use { props.load(it) } }
        }
        return IndexGenerationManifest(
            generation = props.getProperty("generation")?.toLongOrNull() ?: gen,
            spaceKey = props.getProperty("spaceKey") ?: space.spaceKey,
            activeCount = props.getProperty("activeCount")?.toIntOrNull() ?: count,
            tombstoneCount = props.getProperty("tombstoneCount")?.toIntOrNull() ?: 0,
            binaryBytes = props.getProperty("binaryBytes")?.toLongOrNull() ?: bytes,
            crc32 = props.getProperty("crc32")?.toLongOrNull() ?: crc,
            createdAtMs = props.getProperty("createdAtMs")?.toLongOrNull() ?: 0L,
            verified = props.getProperty("verified")?.toBoolean() ?: true,
        )
    }

    fun sanitizeDirName(key: String): String = key.replace(Regex("[^A-Za-z0-9._-]"), "_")
}
