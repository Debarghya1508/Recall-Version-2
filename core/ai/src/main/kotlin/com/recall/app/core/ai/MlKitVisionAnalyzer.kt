package com.recall.app.core.ai

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.recall.app.core.common.InferenceDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.NormalizedRect
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Pure parser converting decoded QR / Barcode metadata into Recall [ExtractedEntity] items.
 */
object BarcodeEntityMapper {

    fun mapBarcodePayload(
        rawValue: String,
        isQrFormat: Boolean,
        isWifiType: Boolean,
        bounds: NormalizedRect?,
        screenshotId: String,
    ): List<ExtractedEntity> {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return emptyList()

        val lower = trimmed.lowercase(Locale.ROOT)
        val results = mutableListOf<ExtractedEntity>()

        when {
            isWifiType || lower.startsWith("wifi:") -> {
                val parsed = parseWifiQr(trimmed)
                val display = if (parsed.password.isNullOrBlank()) {
                    "Wi-Fi: ${parsed.ssid ?: trimmed}"
                } else {
                    "Wi-Fi: ${parsed.ssid.orEmpty()} (${parsed.password})"
                }
                results += ExtractedEntity(
                    id = EntityIdFactory.make(screenshotId, EntityType.WIFI_CONFIG, display, null),
                    screenshotId = screenshotId,
                    blockId = null,
                    type = EntityType.WIFI_CONFIG,
                    rawValue = display,
                    normalizedValue = trimmed,
                    confidence = ConfidenceLevel.HIGH,
                    bounds = bounds,
                )
            }
            lower.startsWith("upi://") -> {
                results += ExtractedEntity(
                    id = EntityIdFactory.make(screenshotId, EntityType.QR_CODE, trimmed, null),
                    screenshotId = screenshotId,
                    blockId = null,
                    type = EntityType.QR_CODE,
                    rawValue = trimmed,
                    normalizedValue = trimmed,
                    confidence = ConfidenceLevel.HIGH,
                    bounds = bounds,
                )
                extractUpiPayee(trimmed)?.let { payee ->
                    results += ExtractedEntity(
                        id = EntityIdFactory.make(screenshotId, EntityType.UPI_ID, payee, null),
                        screenshotId = screenshotId,
                        blockId = null,
                        type = EntityType.UPI_ID,
                        rawValue = payee,
                        normalizedValue = payee.lowercase(Locale.ROOT),
                        confidence = ConfidenceLevel.HIGH,
                        bounds = bounds,
                    )
                }
            }
            lower.startsWith("http://") || lower.startsWith("https://") -> {
                results += ExtractedEntity(
                    id = EntityIdFactory.make(screenshotId, EntityType.QR_CODE, trimmed, null),
                    screenshotId = screenshotId,
                    blockId = null,
                    type = EntityType.QR_CODE,
                    rawValue = trimmed,
                    normalizedValue = trimmed,
                    confidence = ConfidenceLevel.HIGH,
                    bounds = bounds,
                )
            }
            else -> {
                val type = if (isQrFormat) EntityType.QR_CODE else EntityType.BARCODE
                results += ExtractedEntity(
                    id = EntityIdFactory.make(screenshotId, type, trimmed, null),
                    screenshotId = screenshotId,
                    blockId = null,
                    type = type,
                    rawValue = trimmed,
                    normalizedValue = trimmed,
                    confidence = ConfidenceLevel.HIGH,
                    bounds = bounds,
                )
            }
        }
        return results
    }

    internal data class WifiFields(val ssid: String?, val password: String?)

    internal fun parseWifiQr(raw: String): WifiFields {
        val ssid = Regex("""S:([^;]+)""", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
        val pass = Regex("""P:([^;]+)""", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
        return WifiFields(ssid = ssid, password = pass)
    }

    private fun extractUpiPayee(uri: String): String? {
        val pa = Regex("""[?&]pa=([^&]+)""", RegexOption.IGNORE_CASE).find(uri)?.groupValues?.get(1)
        return pa?.takeIf { '@' in it }
    }
}

/**
 * Offline bundled visual feature extractor combining ML Kit Image Labeling,
 * ML Kit Barcode / QR Scanning, and HSV dominant color + spatial signature analysis.
 */
@Singleton
class MlKitVisionAnalyzer @Inject constructor(
    @InferenceDispatcher private val inferenceDispatcher: CoroutineDispatcher,
    private val logger: RecallLogger,
) : VisualAnalyzer {

    private val imageLabeler: ImageLabeler by lazy {
        ImageLabeling.getClient(
            ImageLabelerOptions.Builder()
                .setConfidenceThreshold(LABEL_CONFIDENCE_THRESHOLD)
                .build(),
        )
    }

    private val barcodeScanner: BarcodeScanner by lazy {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
                .build(),
        )
    }

    override suspend fun analyze(bitmap: Bitmap, screenshotId: String): VisualAnalysisResult =
        withContext(inferenceDispatcher) {
            val colors = runCatching { DominantColorAnalyzer.analyzeBitmap(bitmap) }
                .getOrElse { DominantColorAnalyzer.ColorFeatures(emptyList(), ByteArray(0)) }

            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val labels = runCatching {
                imageLabeler.process(inputImage).awaitResult()
                    .sortedByDescending { it.confidence }
                    .mapNotNull { label -> label.text.trim().takeIf { it.isNotBlank() } }
                    .distinct()
                    .take(MAX_LABELS)
            }.onFailure { err ->
                logger.w(TAG, "Image labeling failed for screenshot=$screenshotId: ${err.javaClass.simpleName}")
            }.getOrDefault(emptyList())

            val width = bitmap.width.coerceAtLeast(1)
            val height = bitmap.height.coerceAtLeast(1)
            val barcodes = runCatching {
                barcodeScanner.process(inputImage).awaitResult().flatMap { barcode ->
                    val raw = barcode.rawValue ?: barcode.displayValue.orEmpty()
                    val bounds = normalizeRect(barcode.boundingBox, width, height)
                    BarcodeEntityMapper.mapBarcodePayload(
                        rawValue = raw,
                        isQrFormat = barcode.format == Barcode.FORMAT_QR_CODE ||
                            barcode.format == Barcode.FORMAT_AZTEC,
                        isWifiType = barcode.valueType == Barcode.TYPE_WIFI,
                        bounds = bounds,
                        screenshotId = screenshotId,
                    )
                }.distinctBy { it.id }
            }.onFailure { err ->
                logger.w(TAG, "Barcode scan failed for screenshot=$screenshotId: ${err.javaClass.simpleName}")
            }.getOrDefault(emptyList())

            VisualAnalysisResult(
                visualLabels = labels,
                dominantColors = colors.dominantColors,
                colorSignature = colors.colorSignature.takeIf { it.isNotEmpty() },
                barcodeEntities = barcodes,
            )
        }

    private fun normalizeRect(rect: Rect?, imgWidth: Int, imgHeight: Int): NormalizedRect? {
        rect ?: return null
        val left = (rect.left.toFloat() / imgWidth).coerceIn(0f, 1f)
        val top = (rect.top.toFloat() / imgHeight).coerceIn(0f, 1f)
        val right = (rect.right.toFloat() / imgWidth).coerceIn(left, 1f)
        val bottom = (rect.bottom.toFloat() / imgHeight).coerceIn(top, 1f)
        return NormalizedRect(left, top, right, bottom)
    }

    private companion object {
        const val LABEL_CONFIDENCE_THRESHOLD = 0.62f
        const val MAX_LABELS = 6
        const val TAG = "MlKitVisionAnalyzer"
    }
}
