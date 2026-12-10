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
    fun classify(
        ocrDocument: OcrDocument,
        entities: List<ExtractedEntity>,
    ): Map<SmartCategory, Float>
}

interface PerceptualHasher {
    fun computeDHash(bitmap: Bitmap): Long

    fun computePHash(bitmap: Bitmap): Long
}
