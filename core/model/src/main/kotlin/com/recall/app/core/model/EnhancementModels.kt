package com.recall.app.core.model

data class CurrencyTotal(val currency: String, val totalAmount: Double, val transactionCount: Int)

data class CategorySpendBreakdown(
    val categoryName: String,
    val currency: String,
    val totalAmount: Double,
    val itemCount: Int,
)

data class MonthSpendBucket(
    val monthLabel: String,
    val yearMonthKey: String,
    val currency: String,
    val totalAmount: Double,
    val itemCount: Int,
)

data class SpendAnalyticsSummary(
    val windowDays: Int,
    val receiptCount: Int,
    val totalsByCurrency: List<CurrencyTotal>,
    val categoryBreakdown: List<CategorySpendBreakdown>,
    val monthlyTrend: List<MonthSpendBucket>,
    val topReceiptIds: List<String>,
)

data class VaultTransferResult(
    val screenshotId: String,
    val isVaulted: Boolean,
    val vaultEncryptedPath: String?,
    val pendingGalleryUriToDelete: String?,
)

interface VaultRepository {
    suspend fun moveToPrivateVault(screenshotId: String): AppResult<VaultTransferResult>

    suspend fun decryptVaultedBytes(vaultEncryptedPath: String): AppResult<ByteArray>

    suspend fun clearGalleryLinkAfterDelete(screenshotId: String): AppResult<Unit>
}

interface BatchActionRepository {
    suspend fun batchSetFavorite(ids: List<String>, isFavorite: Boolean): AppResult<Int>

    suspend fun batchAddToCollection(ids: List<String>, collectionId: String): AppResult<Int>

    suspend fun batchSetSensitive(ids: List<String>, isSensitive: Boolean): AppResult<Int>
}
