package com.recall.app.core.model

enum class EntityType {
    PHONE,
    EMAIL,
    URL,
    DATE_TIME,
    AMOUNT,
    UPI_ID,
    TXN_ID,
    PNR,
    TRACKING_ID,
    ORG,
    DEADLINE,
    QR_CODE,
    BARCODE,
    WIFI_CONFIG,
}

enum class ConfidenceLevel {
    HIGH,
    MEDIUM,
    LOW,
}

data class ExtractedEntity(
    val id: String,
    val screenshotId: String,
    val blockId: String?,
    val type: EntityType,
    val rawValue: String,
    val normalizedValue: String,
    val numericValue: Double? = null,
    val currency: String? = null,
    val epochMs: Long? = null,
    val confidence: ConfidenceLevel,
    val bounds: NormalizedRect? = null,
)

/**
 * The 12 built-in Smart Collection categories defined in PRD Module 5.
 */
enum class SmartCategory(
    val collectionId: String,
    val displayName: String,
    val isSensitiveByDefault: Boolean = false,
) {
    PAYMENTS_FINANCE("sys_payments_finance", "Payments & Finance"),
    TRAVEL("sys_travel", "Travel"),
    EDUCATION("sys_education", "Education"),
    CAREER_INTERNSHIPS("sys_career_internships", "Career & Internships"),
    SHOPPING("sys_shopping", "Shopping"),
    FOOD_RECIPES("sys_food_recipes", "Food & Recipes"),
    PROGRAMMING_CODE("sys_programming_code", "Programming & Code"),
    DOCUMENTS("sys_documents", "Documents"),
    CONVERSATIONS("sys_conversations", "Conversations"),
    ENTERTAINMENT("sys_entertainment", "Entertainment"),
    SENSITIVE_INFO("sys_sensitive_info", "Sensitive Information", isSensitiveByDefault = true),
    MISCELLANEOUS("sys_miscellaneous", "Miscellaneous"),
}
