package com.recall.app.core.media

import android.content.Context
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.database.dao.ScreenshotDao
import com.recall.app.core.database.dao.VaultAndBatchDao
import com.recall.app.core.database.entity.ScreenshotCategoryCrossRef
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.BatchActionRepository
import com.recall.app.core.model.VaultRepository
import com.recall.app.core.model.VaultTransferResult
import com.recall.app.core.security.KeystoreManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Pure binary header encoder/decoder for AES-GCM vaulted media bytes (`[1-byte ivLen][iv][ciphertext]`).
 */
object VaultFileCodec {
    fun encode(iv: ByteArray, ciphertext: ByteArray): ByteArray {
        require(iv.size in 1..255) { "Invalid IV size: ${iv.size}" }
        val out = ByteArray(1 + iv.size + ciphertext.size)
        out[0] = iv.size.toByte()
        iv.copyInto(out, destinationOffset = 1)
        ciphertext.copyInto(out, destinationOffset = 1 + iv.size)
        return out
    }

    fun decode(bytes: ByteArray): KeystoreManager.EncryptedPayload {
        require(bytes.size >= 2) { "Corrupt vault payload" }
        val ivLen = bytes[0].toInt() and 0xFF
        require(ivLen in 1 until bytes.size) { "Invalid vault IV header" }
        return KeystoreManager.EncryptedPayload(
            iv = bytes.copyOfRange(1, 1 + ivLen),
            ciphertext = bytes.copyOfRange(1 + ivLen, bytes.size),
        )
    }
}

@Singleton
class VaultRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val screenshotDao: ScreenshotDao,
    private val vaultAndBatchDao: VaultAndBatchDao,
    private val bitmapDecoder: SafeBitmapDecoder,
    private val keystoreManager: KeystoreManager,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : VaultRepository {

    override suspend fun moveToPrivateVault(screenshotId: String): AppResult<VaultTransferResult> =
        withContext(ioDispatcher) {
            runCatching {
                val row = screenshotDao.findById(screenshotId)
                    ?: return@withContext AppResult.Failure(
                        AppError.MediaUnavailable("Screenshot not found", screenshotId),
                    )
                if (row.isVaulted && !row.vaultEncryptedPath.isNullOrBlank()) {
                    return@withContext AppResult.Success(
                        VaultTransferResult(
                            screenshotId = screenshotId,
                            isVaulted = true,
                            vaultEncryptedPath = row.vaultEncryptedPath,
                            pendingGalleryUriToDelete = row.sourceUri,
                        ),
                    )
                }

                val rawBytes = bitmapDecoder.openStream(row.privateMediaPath, row.sourceUri)?.use { it.readBytes() }
                    ?: return@withContext AppResult.Failure(AppError.StorageIo("Unable to read image bytes"))

                val payload = keystoreManager.encrypt(KeystoreManager.VAULT_KEY_ALIAS, rawBytes)
                val vaultDir = File(context.filesDir, VAULT_DIR).apply { mkdirs() }
                val targetFile = File(vaultDir, "$screenshotId.enc")
                targetFile.writeBytes(VaultFileCodec.encode(payload.iv, payload.ciphertext))

                vaultAndBatchDao.markVaulted(screenshotId, targetFile.absolutePath)
                if (row.sourceUri == null) {
                    row.privateMediaPath?.let { path -> File(path).delete() }
                    vaultAndBatchDao.clearPublicSourceLinks(screenshotId)
                }

                AppResult.Success(
                    VaultTransferResult(
                        screenshotId = screenshotId,
                        isVaulted = true,
                        vaultEncryptedPath = targetFile.absolutePath,
                        pendingGalleryUriToDelete = row.sourceUri,
                    ),
                )
            }.getOrElse { error ->
                logger.e(TAG, "Moving screenshot=$screenshotId to vault failed", error)
                AppResult.Failure(AppError.SecurityLocked("Could not encrypt file into Private Vault"))
            }
        }

    override suspend fun decryptVaultedBytes(vaultEncryptedPath: String): AppResult<ByteArray> =
        withContext(ioDispatcher) {
            runCatching {
                val file = File(vaultEncryptedPath)
                if (!file.exists()) {
                    return@withContext AppResult.Failure(AppError.StorageIo("Encrypted vault file missing"))
                }
                val payload = VaultFileCodec.decode(file.readBytes())
                AppResult.Success(keystoreManager.decrypt(KeystoreManager.VAULT_KEY_ALIAS, payload))
            }.getOrElse { error ->
                logger.e(TAG, "Vault decryption failed", error)
                AppResult.Failure(AppError.SecurityLocked("Unable to decrypt vaulted image"))
            }
        }

    override suspend fun clearGalleryLinkAfterDelete(screenshotId: String): AppResult<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                val row = screenshotDao.findById(screenshotId)
                row?.privateMediaPath?.let { path -> File(path).delete() }
                vaultAndBatchDao.clearPublicSourceLinks(screenshotId)
                AppResult.Success(Unit)
            }.getOrElse { error ->
                logger.e(TAG, "Failed clearing public URI for screenshot=$screenshotId", error)
                AppResult.Failure(AppError.StorageIo("Unable to unlink gallery URI"))
            }
        }

    companion object {
        const val VAULT_DIR = "vault"
        private const val TAG = "VaultRepository"
    }
}

@Singleton
class BatchActionRepositoryImpl @Inject constructor(
    private val vaultAndBatchDao: VaultAndBatchDao,
    private val collectionDao: CollectionDao,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : BatchActionRepository {

    override suspend fun batchSetFavorite(ids: List<String>, isFavorite: Boolean): AppResult<Int> =
        withContext(ioDispatcher) {
            if (ids.isEmpty()) return@withContext AppResult.Success(0)
            runCatching {
                AppResult.Success(vaultAndBatchDao.batchSetFavorite(ids, isFavorite))
            }.getOrElse { error ->
                logger.e(TAG, "batchSetFavorite failed", error)
                AppResult.Failure(AppError.StorageIo("Failed updating favorites"))
            }
        }

    override suspend fun batchAddToCollection(ids: List<String>, collectionId: String): AppResult<Int> =
        withContext(ioDispatcher) {
            if (ids.isEmpty()) return@withContext AppResult.Success(0)
            runCatching {
                val refs = ids.map { id ->
                    ScreenshotCategoryCrossRef(
                        screenshotId = id,
                        collectionId = collectionId,
                        confidence = 1.0f,
                        isUserLocked = true,
                    )
                }
                collectionDao.insertCategoryCrossRefs(refs)
                AppResult.Success(refs.size)
            }.getOrElse { error ->
                logger.e(TAG, "batchAddToCollection failed", error)
                AppResult.Failure(AppError.StorageIo("Failed updating collection"))
            }
        }

    override suspend fun batchSetSensitive(ids: List<String>, isSensitive: Boolean): AppResult<Int> =
        withContext(ioDispatcher) {
            if (ids.isEmpty()) return@withContext AppResult.Success(0)
            runCatching {
                AppResult.Success(vaultAndBatchDao.batchSetSensitive(ids, isSensitive))
            }.getOrElse { error ->
                logger.e(TAG, "batchSetSensitive failed", error)
                AppResult.Failure(AppError.StorageIo("Failed updating sensitivity"))
            }
        }

    private companion object {
        const val TAG = "BatchActionRepo"
    }
}
