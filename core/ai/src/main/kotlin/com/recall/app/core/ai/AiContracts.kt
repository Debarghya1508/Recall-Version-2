package com.recall.app.core.ai

import android.graphics.Bitmap
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import com.recall.app.core.model.SmartCategory

interface OcrEngine {
    val engineVersion: Int
    val supportedScripts: Set<OcrScript>

    suspend fun recognize(bitmap: Bitmap, screenshotId: String): AppResult<OcrDocument>
}

interface TextEmbedder {
    val modelId: String
    val modelVersion: Int
    val dimension: Int

    suspend fun embed(text: String): AppResult<FloatArray>

    suspend fun embedBatch(texts: List<String>): AppResult<List<FloatArray>>
}

interface EntityExtractor {
    fun extract(ocrDocument: OcrDocument): List<ExtractedEntity>
}

interface CategoryClassifier {
    fun classify(ocrDocument: OcrDocument, entities: List<ExtractedEntity>): Map<SmartCategory, Float>
}

interface PerceptualHasher {
    fun computeDHash(bitmap: Bitmap): Long

    fun computePHash(bitmap: Bitmap): Long
}

data class VisualAnalysisResult(
    val visualLabels: List<String> = emptyList(),
    val dominantColors: List<String> = emptyList(),
    val colorSignature: ByteArray? = null,
    val barcodeEntities: List<ExtractedEntity> = emptyList(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VisualAnalysisResult) return false
        return visualLabels == other.visualLabels &&
            dominantColors == other.dominantColors &&
            barcodeEntities == other.barcodeEntities &&
            (
                (colorSignature == null && other.colorSignature == null) ||
                    (
                        colorSignature != null &&
                            other.colorSignature != null &&
                            colorSignature.contentEquals(other.colorSignature)
                        )
                )
    }

    override fun hashCode(): Int {
        var result = visualLabels.hashCode()
        result = 31 * result + dominantColors.hashCode()
        result = 31 * result + barcodeEntities.hashCode()
        result = 31 * result + (colorSignature?.contentHashCode() ?: 0)
        return result
    }
}

interface VisualAnalyzer {
    suspend fun analyze(bitmap: Bitmap, screenshotId: String): VisualAnalysisResult
}
