package com.recall.app.core.model

/**
 * Semantic layout classifications derived deterministically from spatial block geometry and text structure.
 */
enum class DocumentLayoutType {
    UNKNOWN,
    RECEIPT_INVOICE,
    TICKET_BOARDING_PASS,
    ACADEMIC_DOCUMENT,
    EXAM_NOTICE,
    PRODUCT_INFO,
    CONVERSATION,
    STRUCTURED_TABLE,
}

/**
 * Spatial/semantic role of a single OCR or PDF text block within a page.
 */
enum class BlockRegionRole {
    UNKNOWN,
    HEADER,
    BODY,
    FOOTER,
    TABLE_ROW,
    KEY_VALUE,
    CHAT_BUBBLE,
    TOTAL_SUMMARY,
    CAPTION,
}

/**
 * Supply-chain licensing classification enforced before loading any optional vision/language weights.
 */
enum class ModelLicenseStatus {
    APPROVED_COMMERCIAL,
    NON_COMMERCIAL_PROHIBITED,
    UNVERIFIED,
}

/**
 * Audited model descriptor recording commercial license, resolution, preprocessing parity, and SHA-256.
 */
data class MultimodalModelManifest(
    val modelId: String,
    val modelVersion: Int,
    val dimension: Int,
    val licenseSpdx: String,
    val licenseStatus: ModelLicenseStatus,
    val imageInputSizePx: Int,
    val maxTextTokens: Int,
    val quantization: String,
    val visionAssetFileName: String,
    val textAssetFileName: String,
    val sha256: String,
) {
    fun isCommercialEligible(): Boolean = licenseStatus == ModelLicenseStatus.APPROVED_COMMERCIAL &&
        licenseSpdx in ALLOWED_COMMERCIAL_SPDX

    companion object {
        val ALLOWED_COMMERCIAL_SPDX = setOf("Apache-2.0", "MIT", "BSD-3-Clause", "BSD-2-Clause")
    }
}

/**
 * Extracted key-value structured pair bound directly to block/page provenance.
 */
data class DocumentFieldPair(val label: String, val value: String, val provenance: MemoryArtifactProvenance)
