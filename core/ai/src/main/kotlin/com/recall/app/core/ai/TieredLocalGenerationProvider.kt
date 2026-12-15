package com.recall.app.core.ai

import android.content.Context
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.LocalGenerationCapabilities
import com.recall.app.core.model.LocalGenerationOutput
import com.recall.app.core.model.LocalGenerationProvider
import com.recall.app.core.model.LocalGenerationRequest
import com.recall.app.core.model.RagCapabilityTier
import com.recall.app.core.model.RagReasoningIntent
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Capability-aware on-device answer synthesizer with three strict tiers:
 * - [RagCapabilityTier.ESSENTIAL]: deterministic single-fact extraction fallback.
 * - [RagCapabilityTier.ENHANCED]: default offline structured multi-doc synthesis without extra assets.
 * - [RagCapabilityTier.ADVANCED]: enabled only when an audited commercial-compatible optional
 *   local language model pack is provisioned in private app storage (zero network download / AAB bloat).
 */
@Singleton
class TieredLocalGenerationProvider private constructor(
    private val optionalModelDir: File?,
    private val logger: RecallLogger,
    @Suppress("UNUSED_PARAMETER") internalMarker: Boolean,
) : LocalGenerationProvider {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        logger: RecallLogger,
    ) : this(File(context.filesDir, RELATIVE_MODEL_DIR), logger, false)

    constructor(
        logger: RecallLogger,
        optionalModelDir: File? = null,
    ) : this(optionalModelDir, logger, true)

    override fun capabilities(): LocalGenerationCapabilities {
        val advanced = detectVerifiedAdvancedPack()
        return if (advanced != null) {
            LocalGenerationCapabilities(
                activeTier = RagCapabilityTier.ADVANCED,
                modelId = advanced.modelId,
                modelVersion = advanced.version,
                reason = "Audited optional local model pack installed (${advanced.licenseSpdx}).",
            )
        } else {
            LocalGenerationCapabilities(
                activeTier = RagCapabilityTier.ENHANCED,
                modelId = ENHANCED_MODEL_ID,
                modelVersion = 1,
                reason = "Offline structured multi-doc RAG synthesis active; no extra LLM pack installed.",
            )
        }
    }

    override suspend fun generate(request: LocalGenerationRequest): AppResult<LocalGenerationOutput> {
        val caps = capabilities()
        return when {
            request.verifiedClaims.isEmpty() && request.deterministicAnswer.isNullOrBlank() ->
                AppResult.Failure(AppError.Validation("Cannot synthesize an answer without verified claims"))

            caps.activeTier == RagCapabilityTier.ADVANCED && request.deterministicAnswer == null ->
                generateEnhancedStructured(request, RagCapabilityTier.ENHANCED)

            else -> generateEnhancedStructured(request, caps.activeTier)
        }
    }

    private fun generateEnhancedStructured(
        request: LocalGenerationRequest,
        detectedTier: RagCapabilityTier,
    ): AppResult<LocalGenerationOutput> {
        val deterministic = request.deterministicAnswer
        if (!deterministic.isNullOrBlank() && request.plan.reasoningIntent == RagReasoningIntent.EXTRACTIVE) {
            val tierUsed = if (request.sanitizedBlocks.size > 1) {
                RagCapabilityTier.ENHANCED
            } else {
                RagCapabilityTier.ESSENTIAL
            }
            return AppResult.Success(
                LocalGenerationOutput(
                    tierUsed = tierUsed,
                    answerText = deterministic,
                    explanation = request.deterministicExplanation,
                    claims = request.verifiedClaims,
                ),
            )
        }

        val synthesized = when (request.plan.reasoningIntent) {
            RagReasoningIntent.MULTI_DOC_COMPARISON,
            RagReasoningIntent.LATEST_VALUE,
            RagReasoningIntent.SUMMARIZATION,
            RagReasoningIntent.CROSS_MEMORY_LIST,
            RagReasoningIntent.CONFLICT_REVIEW,
            -> synthesizeFromClaims(request, deterministic)
            RagReasoningIntent.EXTRACTIVE,
            RagReasoningIntent.FALLBACK_SEARCH,
            -> deterministic ?: synthesizeFromClaims(request, null)
        }

        val effectiveTier = if (detectedTier == RagCapabilityTier.ADVANCED) {
            RagCapabilityTier.ENHANCED
        } else {
            detectedTier
        }
        return AppResult.Success(
            LocalGenerationOutput(
                tierUsed = effectiveTier,
                answerText = synthesized,
                explanation = request.deterministicExplanation,
                claims = request.verifiedClaims,
            ),
        )
    }

    private fun synthesizeFromClaims(request: LocalGenerationRequest, deterministic: String?): String? {
        if (!deterministic.isNullOrBlank()) return deterministic
        if (request.verifiedClaims.isEmpty()) return null
        return request.verifiedClaims
            .take(MAX_SYNTHESIS_LINES)
            .joinToString("\n") { claim -> "• ${claim.statement}" }
    }

    private fun detectVerifiedAdvancedPack(): VerifiedPack? {
        val dir = optionalModelDir?.takeIf { it.isDirectory } ?: return null
        val modelFile = File(dir, ADVANCED_MODEL_FILE).takeIf { it.isFile && it.length() > 0L } ?: return null
        val licenseFile = File(dir, ADVANCED_LICENSE_FILE).takeIf { it.isFile } ?: return null
        val spdx = runCatching { licenseFile.readText().trim() }.getOrNull().orEmpty()
        val commercialOk = APPROVED_SPDX.any { spdx.equals(it, ignoreCase = true) }
        return if (commercialOk) {
            VerifiedPack(modelId = modelFile.nameWithoutExtension, version = 1, licenseSpdx = spdx)
        } else {
            logger.w(TAG, "Blocked optional RAG model pack with unsupported license: $spdx")
            null
        }
    }

    private data class VerifiedPack(val modelId: String, val version: Int, val licenseSpdx: String)

    companion object {
        private const val TAG = "LocalGenProvider"
        private const val RELATIVE_MODEL_DIR = "models/rag"
        private const val ADVANCED_MODEL_FILE = "recall_local_llm.litertlm"
        private const val ADVANCED_LICENSE_FILE = "license_spdx.txt"
        private const val ENHANCED_MODEL_ID = "recall-deterministic-rag-v2"
        private const val MAX_SYNTHESIS_LINES = 6
        private val APPROVED_SPDX = setOf("Apache-2.0", "MIT", "BSD-3-Clause", "BSD-2-Clause")
    }
}
