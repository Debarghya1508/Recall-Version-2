package com.recall.app.core.ai

import android.content.Context
import android.graphics.Bitmap
import com.recall.app.core.common.InferenceDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ModelLicenseStatus
import com.recall.app.core.model.ModelProvenance
import com.recall.app.core.model.MultimodalModelManifest
import com.recall.app.core.model.VectorNormalization
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter

/**
 * Joint image-text multimodal embedding contract operating in a strictly isolated vector space
 * from MiniLM OCR embeddings.
 */
interface VisionEmbeddingProvider {
    fun manifest(): MultimodalModelManifest

    fun activeProvenance(): ModelProvenance?

    fun isModelInstalled(): Boolean

    suspend fun embedImage(bitmap: Bitmap): AppResult<FloatArray>

    suspend fun embedTextQuery(query: String): AppResult<FloatArray>
}

/**
 * Audited model license and integrity registry preventing accidental bundling or execution of
 * non-commercial (`CC-BY-NC`), GPL, or unverified multimodal weights.
 */
object ModelLicenseRegistry {

    val candidateManifests: List<MultimodalModelManifest> = listOf(
        MultimodalModelManifest(
            modelId = "siglip-base-patch16-224-int8",
            modelVersion = 1,
            dimension = 768,
            licenseSpdx = "Apache-2.0",
            licenseStatus = ModelLicenseStatus.APPROVED_COMMERCIAL,
            imageInputSizePx = 224,
            maxTextTokens = 64,
            quantization = "INT8",
            visionAssetFileName = "siglip_vision_int8.tflite",
            textAssetFileName = "siglip_text_int8.tflite",
            sha256 = "",
        ),
        MultimodalModelManifest(
            modelId = "mobileclip-s0-int8",
            modelVersion = 1,
            dimension = 512,
            licenseSpdx = "Apple-AML",
            licenseStatus = ModelLicenseStatus.UNVERIFIED,
            imageInputSizePx = 256,
            maxTextTokens = 77,
            quantization = "INT8",
            visionAssetFileName = "mobileclip_s0_vision_int8.tflite",
            textAssetFileName = "mobileclip_s0_text_int8.tflite",
            sha256 = "",
        ),
    )

    val defaultApprovedManifest: MultimodalModelManifest = candidateManifests.first()

    val multilingualTextCandidates: List<MultimodalModelManifest> = listOf(
        MultimodalModelManifest(
            modelId = "paraphrase-multilingual-minilm-l12-v2-int8",
            modelVersion = 2,
            dimension = 384,
            licenseSpdx = "Apache-2.0",
            licenseStatus = ModelLicenseStatus.APPROVED_COMMERCIAL,
            imageInputSizePx = 0,
            maxTextTokens = 128,
            quantization = "INT8",
            visionAssetFileName = "",
            textAssetFileName = "paraphrase_multilingual_minilm_l12_int8.tflite",
            sha256 = "",
        ),
        MultimodalModelManifest(
            modelId = "multilingual-e5-small-int8",
            modelVersion = 2,
            dimension = 384,
            licenseSpdx = "MIT",
            licenseStatus = ModelLicenseStatus.APPROVED_COMMERCIAL,
            imageInputSizePx = 0,
            maxTextTokens = 128,
            quantization = "INT8",
            visionAssetFileName = "",
            textAssetFileName = "multilingual_e5_small_int8.tflite",
            sha256 = "",
        ),
    )

    fun validateForLoading(manifest: MultimodalModelManifest, file: File): AppError.ModelError? {
        if (!manifest.isCommercialEligible()) {
            return AppError.ModelError(
                "Blocked non-commercial or unverified vision model license: ${manifest.licenseSpdx}",
            )
        }
        if (!file.isFile || file.length() <= 0L) {
            return AppError.ModelError("Optional vision model pack not installed (${file.name})")
        }
        val expectedSha = manifest.sha256.trim().lowercase()
        if (expectedSha.isNotEmpty()) {
            val actual = computeSha256Hex(file)
            if (actual != expectedSha) {
                return AppError.ModelError("Vision model SHA-256 verification failed for ${file.name}")
            }
        }
        return null
    }

    fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(DEFAULT_BUFFER_SIZE)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * Pure Kotlin/Android image & vector preprocessing ensuring parity with SigLIP / CLIP training specs
 * (`mean = 0.5`, `std = 0.5`, RGB NHWC `[1, H, W, 3]` normalized to `[-1, 1]`).
 */
object VisionPreprocessor {

    fun rgbPixelsToNormalizedTensor(pixels: IntArray, imageSize: Int): ByteBuffer {
        val byteCount = 1 * imageSize * imageSize * 3 * Float.SIZE_BYTES
        val buffer = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
        val limit = minOf(pixels.size, imageSize * imageSize)
        for (i in 0 until limit) {
            val argb = pixels[i]
            val r = (((argb ushr 16) and 0xFF) / 255f - 0.5f) / 0.5f
            val g = (((argb ushr 8) and 0xFF) / 255f - 0.5f) / 0.5f
            val b = ((argb and 0xFF) / 255f - 0.5f) / 0.5f
            buffer.putFloat(r)
            buffer.putFloat(g)
            buffer.putFloat(b)
        }
        buffer.rewind()
        return buffer
    }

    fun bitmapToNormalizedTensor(bitmap: Bitmap, targetSizePx: Int): ByteBuffer {
        val scaled = if (bitmap.width == targetSizePx && bitmap.height == targetSizePx) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, targetSizePx, targetSizePx, true)
        }
        return try {
            val pixels = IntArray(targetSizePx * targetSizePx)
            scaled.getPixels(pixels, 0, targetSizePx, 0, 0, targetSizePx, targetSizePx)
            rgbPixelsToNormalizedTensor(pixels, targetSizePx)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    fun l2Normalize(vec: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq).toFloat()
        if (norm <= 1e-12f) return vec
        return FloatArray(vec.size) { i -> vec[i] / norm }
    }
}

/**
 * Optional LiteRT dual-encoder engine loading commercially audited `.tflite` vision-language packs
 * provisioned in app-private storage (`filesDir/models/vision/`). Keeps core AAB `< 60 MB` and
 * returns explicit `AppError.ModelError` when optional weights are not installed.
 */
@Singleton
class LiteRtClipDualEncoder(
    private val modelsDir: File,
    private val inferenceDispatcher: CoroutineDispatcher,
    private val logger: RecallLogger,
    private val modelManifest: MultimodalModelManifest = ModelLicenseRegistry.defaultApprovedManifest,
) : VisionEmbeddingProvider {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        @InferenceDispatcher inferenceDispatcher: CoroutineDispatcher,
        logger: RecallLogger,
    ) : this(
        modelsDir = File(context.filesDir, VISION_MODELS_SUBDIR),
        inferenceDispatcher = inferenceDispatcher,
        logger = logger,
    )

    private val mutex = Mutex()

    @Volatile
    private var visionInterpreter: Interpreter? = null

    @Volatile
    private var textInterpreter: Interpreter? = null

    override fun manifest(): MultimodalModelManifest = modelManifest

    override fun activeProvenance(): ModelProvenance? = if (isModelInstalled()) {
        ModelProvenance(
            modelId = modelManifest.modelId,
            modelVersion = modelManifest.modelVersion,
            dimension = modelManifest.dimension,
            normalization = VectorNormalization.L2_UNIT,
        )
    } else {
        null
    }

    override fun isModelInstalled(): Boolean {
        val visionFile = File(modelsDir, modelManifest.visionAssetFileName)
        val textFile = File(modelsDir, modelManifest.textAssetFileName)
        return ModelLicenseRegistry.validateForLoading(modelManifest, visionFile) == null &&
            ModelLicenseRegistry.validateForLoading(modelManifest, textFile) == null
    }

    override suspend fun embedImage(bitmap: Bitmap): AppResult<FloatArray> = withContext(inferenceDispatcher) {
        val visionFile = File(modelsDir, modelManifest.visionAssetFileName)
        val validationError = ModelLicenseRegistry.validateForLoading(modelManifest, visionFile)
        if (validationError != null) {
            return@withContext AppResult.Failure(validationError)
        }
        mutex.withLock {
            runCatching {
                val interp = getOrLoadVisionInterpreter(visionFile)
                val input = VisionPreprocessor.bitmapToNormalizedTensor(bitmap, modelManifest.imageInputSizePx)
                val output = Array(1) { FloatArray(modelManifest.dimension) }
                interp.run(input, output)
                VisionPreprocessor.l2Normalize(output[0])
            }.fold(
                onSuccess = { AppResult.Success(it) },
                onFailure = { err ->
                    logger.w(TAG, "Vision embedding inference failed", err)
                    AppResult.Failure(AppError.ModelError("Vision inference failed: ${err.javaClass.simpleName}"))
                },
            )
        }
    }

    override suspend fun embedTextQuery(query: String): AppResult<FloatArray> = withContext(inferenceDispatcher) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@withContext AppResult.Failure(AppError.Validation("Vision query must not be blank"))
        }
        val textFile = File(modelsDir, modelManifest.textAssetFileName)
        val validationError = ModelLicenseRegistry.validateForLoading(modelManifest, textFile)
        if (validationError != null) {
            return@withContext AppResult.Failure(validationError)
        }
        mutex.withLock {
            runCatching {
                val interp = getOrLoadTextInterpreter(textFile)
                val tokenIds = encodeSimpleAsciiBpe(trimmed, modelManifest.maxTextTokens)
                val inputBuffer = ByteBuffer
                    .allocateDirect(modelManifest.maxTextTokens * Int.SIZE_BYTES)
                    .order(ByteOrder.nativeOrder())
                tokenIds.forEach { inputBuffer.putInt(it) }
                inputBuffer.rewind()
                val output = Array(1) { FloatArray(modelManifest.dimension) }
                interp.run(inputBuffer, output)
                VisionPreprocessor.l2Normalize(output[0])
            }.fold(
                onSuccess = { AppResult.Success(it) },
                onFailure = { err ->
                    logger.w(TAG, "Vision text query inference failed", err)
                    AppResult.Failure(AppError.ModelError("Vision text encoder failed: ${err.javaClass.simpleName}"))
                },
            )
        }
    }

    private fun getOrLoadVisionInterpreter(file: File): Interpreter =
        visionInterpreter ?: Interpreter(mapFile(file), Interpreter.Options().setNumThreads(2))
            .also { visionInterpreter = it }

    private fun getOrLoadTextInterpreter(file: File): Interpreter =
        textInterpreter ?: Interpreter(mapFile(file), Interpreter.Options().setNumThreads(2))
            .also { textInterpreter = it }

    private fun mapFile(file: File): MappedByteBuffer = FileInputStream(file).use { fis ->
        fis.channel.map(FileChannel.MapMode.READ_ONLY, 0L, file.length())
    }

    private fun encodeSimpleAsciiBpe(query: String, maxLen: Int): IntArray {
        val out = IntArray(maxLen) { 0 }
        val chars = query.lowercase().take(maxLen - 2)
        out[0] = 49406 // CLIP BOS
        for (i in chars.indices) {
            out[i + 1] = (chars[i].code and 0x7FFF) + 1
        }
        out[(chars.length + 1).coerceAtMost(maxLen - 1)] = 49407 // CLIP EOS
        return out
    }

    companion object {
        const val VISION_MODELS_SUBDIR = "models/vision"
        private const val TAG = "LiteRtClipDualEnc"
    }
}
