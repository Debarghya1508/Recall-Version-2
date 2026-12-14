package com.recall.app.core.ai

import android.content.Context
import com.recall.app.core.common.InferenceDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter

/**
 * Offline semantic text embedder backed by LiteRT (16 KB ELF aligned) running
 * quantized all-MiniLM-L6-v2-int8 (Apache 2.0, 384-dim L2-normalized vectors).
 */
@Singleton
class LiteRtTextEmbedder @Inject constructor(
    @ApplicationContext private val context: Context,
    @InferenceDispatcher private val inferenceDispatcher: CoroutineDispatcher,
    private val logger: RecallLogger,
) : TextEmbedder {

    override val modelId: String = MODEL_ID
    override val modelVersion: Int = MODEL_VERSION
    override val dimension: Int = EMBEDDING_DIM

    private val initMutex = Mutex()
    private val inferenceMutex = Mutex()

    @Volatile
    private var runtime: LoadedRuntime? = null

    private class LoadedRuntime(
        val interpreter: Interpreter,
        val tokenizer: WordPieceTokenizer,
        val batchSize: Int,
        val seqLen: Int,
        val inputIndices: InputTensorIndices,
        val idsBuffer: ByteBuffer,
        val maskBuffer: ByteBuffer,
        val typeBuffer: ByteBuffer,
    )

    private data class InputTensorIndices(
        val inputIdsIndex: Int,
        val attentionMaskIndex: Int,
        val tokenTypeIdsIndex: Int?,
    )

    override suspend fun embed(text: String): AppResult<FloatArray> = when (val batch = embedBatch(listOf(text))) {
        is AppResult.Success -> AppResult.Success(batch.value.first())
        is AppResult.Failure -> batch
    }

    override suspend fun embedBatch(texts: List<String>): AppResult<List<FloatArray>> =
        withContext(inferenceDispatcher) {
            if (texts.isEmpty()) return@withContext AppResult.Success(emptyList())

            val loaded = when (val initResult = ensureInitialized()) {
                is AppResult.Success -> initResult.value
                is AppResult.Failure -> return@withContext initResult
            }

            // LiteRT Interpreter instances are not thread-safe under concurrent invoke; serialize batch inference.
            inferenceMutex.withLock {
                runCatching {
                    val results = ArrayList<FloatArray>(texts.size)
                    val step = loaded.batchSize.coerceAtLeast(1)
                    var offset = 0
                    while (offset < texts.size) {
                        val end = (offset + step).coerceAtMost(texts.size)
                        val slice = texts.subList(offset, end)
                        results.addAll(runSingleBatch(loaded, slice))
                        offset = end
                    }
                    results
                }.fold(
                    onSuccess = { AppResult.Success(it) },
                    onFailure = { error ->
                        logger.e(TAG, "Embedding inference failed", error)
                        AppResult.Failure(
                            AppError.ModelError("Embedding inference failed: ${error.javaClass.simpleName}"),
                        )
                    },
                )
            }
        }

    private fun runSingleBatch(loaded: LoadedRuntime, texts: List<String>): List<FloatArray> {
        val batchSize = loaded.batchSize
        val seqLen = loaded.seqLen
        val sequences = texts.map { loaded.tokenizer.encode(it, maxSeqLen = seqLen) }

        val idsBuffer = loaded.idsBuffer.apply { clear() }
        val maskBuffer = loaded.maskBuffer.apply { clear() }
        val typeBuffer = loaded.typeBuffer.apply { clear() }

        for (b in 0 until batchSize) {
            val seq = sequences.getOrNull(b)
            for (s in 0 until seqLen) {
                idsBuffer.putInt(seq?.inputIds?.get(s) ?: 0)
                maskBuffer.putInt(seq?.attentionMask?.get(s) ?: 0)
                typeBuffer.putInt(seq?.tokenTypeIds?.get(s) ?: 0)
            }
        }
        idsBuffer.rewind()
        maskBuffer.rewind()
        typeBuffer.rewind()

        val inputCount = loaded.interpreter.inputTensorCount
        val inputs = Array<Any>(inputCount) { idx ->
            when (idx) {
                loaded.inputIndices.inputIdsIndex -> idsBuffer
                loaded.inputIndices.attentionMaskIndex -> maskBuffer
                else -> typeBuffer
            }
        }

        val outShape = loaded.interpreter.getOutputTensor(0).shape()
        val outputObj: Any = if (outShape.size == 2) {
            Array(batchSize) { FloatArray(outShape[1]) }
        } else {
            Array(batchSize) { Array(seqLen) { FloatArray(outShape.last()) } }
        }

        loaded.interpreter.runForMultipleInputsOutputs(inputs, mapOf(0 to outputObj))

        return texts.indices.map { idx ->
            val pooled = if (outShape.size == 2) {
                @Suppress("UNCHECKED_CAST")
                (outputObj as Array<FloatArray>)[idx]
            } else {
                @Suppress("UNCHECKED_CAST")
                val tokenEmbs = (outputObj as Array<Array<FloatArray>>)[idx]
                meanPool(tokenEmbs, sequences[idx].attentionMask)
            }
            l2Normalize(pooled)
        }
    }

    private suspend fun ensureInitialized(): AppResult<LoadedRuntime> {
        runtime?.let { return AppResult.Success(it) }
        return initMutex.withLock {
            runtime?.let { return AppResult.Success(it) }
            try {
                val modelBuffer = loadMappedModel(MODEL_ASSET_PATH)
                val options = Interpreter.Options().apply { setNumThreads(2) }
                val interpreter = Interpreter(modelBuffer, options)
                val tokenizer = context.assets.open(VOCAB_ASSET_PATH).use {
                    WordPieceTokenizer.fromVocabStream(it)
                }

                val indices = resolveInputIndices(interpreter)
                val firstShape = interpreter.getInputTensor(indices.inputIdsIndex).shape()
                val batchSize = firstShape.getOrNull(0)?.coerceAtLeast(1) ?: 1
                val seqLen = firstShape.getOrNull(1)?.coerceAtLeast(16)
                    ?: WordPieceTokenizer.DEFAULT_MAX_SEQ_LEN

                val bufferCap = batchSize * seqLen * Int.SIZE_BYTES
                val loaded = LoadedRuntime(
                    interpreter = interpreter,
                    tokenizer = tokenizer,
                    batchSize = batchSize,
                    seqLen = seqLen,
                    inputIndices = indices,
                    idsBuffer = ByteBuffer.allocateDirect(bufferCap).order(ByteOrder.nativeOrder()),
                    maskBuffer = ByteBuffer.allocateDirect(bufferCap).order(ByteOrder.nativeOrder()),
                    typeBuffer = ByteBuffer.allocateDirect(bufferCap).order(ByteOrder.nativeOrder()),
                )
                runtime = loaded
                AppResult.Success(loaded)
            } catch (io: IOException) {
                logger.e(TAG, "Missing embedding model asset", io)
                AppResult.Failure(AppError.ModelError("Embedding model assets missing"))
            } catch (arg: IllegalArgumentException) {
                logger.e(TAG, "Invalid LiteRT model configuration", arg)
                AppResult.Failure(AppError.ModelError("Invalid LiteRT model configuration"))
            }
        }
    }

    private fun resolveInputIndices(interpreter: Interpreter): InputTensorIndices {
        var idsIdx = 0
        var maskIdx = 1.coerceAtMost(interpreter.inputTensorCount - 1)
        var typeIdx: Int? = if (interpreter.inputTensorCount > 2) 2 else null

        for (i in 0 until interpreter.inputTensorCount) {
            val name = interpreter.getInputTensor(i).name().lowercase()
            when {
                name.contains("input_ids") || name.endsWith("args_0") -> idsIdx = i
                name.contains("attention_mask") || name.endsWith("args_1") -> maskIdx = i
                name.contains("token_type") || name.endsWith("args_2") -> typeIdx = i
            }
        }
        return InputTensorIndices(idsIdx, maskIdx, typeIdx)
    }

    private fun loadMappedModel(assetPath: String): MappedByteBuffer {
        context.assets.openFd(assetPath).use { afd ->
            FileInputStream(afd.fileDescriptor).use { fis ->
                return fis.channel.map(
                    FileChannel.MapMode.READ_ONLY,
                    afd.startOffset,
                    afd.declaredLength,
                )
            }
        }
    }

    private fun meanPool(tokenEmbeddings: Array<FloatArray>, mask: IntArray): FloatArray {
        val dim = tokenEmbeddings.firstOrNull()?.size ?: EMBEDDING_DIM
        val sum = FloatArray(dim)
        var count = 0f
        for (t in tokenEmbeddings.indices) {
            val m = mask.getOrElse(t) { 0 }
            if (m > 0) {
                val vec = tokenEmbeddings[t]
                for (d in 0 until dim) sum[d] += vec[d]
                count += 1f
            }
        }
        val denom = count.coerceAtLeast(1e-6f)
        for (d in 0 until dim) sum[d] /= denom
        return sum
    }

    private fun l2Normalize(vec: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vec) sumSq += v * v
        if (sumSq <= 0.0) return vec
        val inv = (1.0 / sqrt(sumSq)).toFloat()
        return FloatArray(vec.size) { i -> vec[i] * inv }
    }

    private companion object {
        const val TAG = "LiteRtTextEmbedder"
        const val MODEL_ID = "all-minilm-l6-v2-int8"
        const val MODEL_VERSION = 1
        const val EMBEDDING_DIM = 384
        const val MODEL_ASSET_PATH = "models/all-MiniLM-L6-v2-int8.tflite"
        const val VOCAB_ASSET_PATH = "models/vocab.txt"
    }
}
