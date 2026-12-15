package com.recall.app.core.ai

import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrScript

/**
 * Capability declaration for each script supported or explicitly excluded by Recall's offline OCR router.
 */
enum class ScriptRecognizerStatus {
    BUNDLED,
    PROVISIONABLE_PACK,
    UNSUPPORTED_BY_DEFAULT,
}

data class ScriptCapability(
    val script: OcrScript,
    val status: ScriptRecognizerStatus,
    val engineName: String,
    val notes: String,
)

/**
 * SPI for optional commercially-licensed script recognizers (e.g., an Apache-2.0 Bengali OCR pack).
 */
interface OptionalScriptRecognizer {
    val targetScript: OcrScript

    fun isInstalled(): Boolean

    suspend fun recognizeBlocks(screenshotId: String): AppResult<List<OcrBlock>>
}

object NoOpBengaliOcrFallback : OptionalScriptRecognizer {
    override val targetScript: OcrScript = OcrScript.BENGALI

    override fun isInstalled(): Boolean = false

    override suspend fun recognizeBlocks(screenshotId: String): AppResult<List<OcrBlock>> = AppResult.Failure(
        AppError.ModelError("Bengali bitmap OCR pack not installed; ML Kit v2 covers Latin & Devanagari only"),
    )
}

/**
 * Explicit capability table documenting bundled vs provisionable OCR script coverage without
 * silently claiming unsupported pixel recognition.
 */
object ScriptOcrRouter {
    val capabilities: List<ScriptCapability> = listOf(
        ScriptCapability(
            script = OcrScript.LATIN,
            status = ScriptRecognizerStatus.BUNDLED,
            engineName = "Google ML Kit Text Recognition v2 (Latin)",
            notes = "Bundled offline",
        ),
        ScriptCapability(
            script = OcrScript.DEVANAGARI,
            status = ScriptRecognizerStatus.BUNDLED,
            engineName = "Google ML Kit Text Recognition v2 (Devanagari)",
            notes = "Bundled offline alongside Latin with box-IoU mixed-script merging",
        ),
        ScriptCapability(
            script = OcrScript.BENGALI,
            status = ScriptRecognizerStatus.UNSUPPORTED_BY_DEFAULT,
            engineName = "Provisionable Optional Pack Required",
            notes = "Unsupported by bundled ML Kit v2 bitmaps; Bengali digital text, transliteration, " +
                "and numerals remain fully searchable via IndianMultilingualNormalizer",
        ),
    )

    fun capabilityFor(script: OcrScript): ScriptCapability? = capabilities.firstOrNull { it.script == script }

    fun classifyBlockScript(text: String, fallback: OcrScript): OcrScript {
        val detected = IndianMultilingualNormalizer.detectScripts(text)
        return when {
            OcrScript.BENGALI in detected -> OcrScript.BENGALI
            OcrScript.DEVANAGARI in detected -> OcrScript.DEVANAGARI
            OcrScript.LATIN in detected -> OcrScript.LATIN
            else -> fallback
        }
    }
}
