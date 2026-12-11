package com.recall.app.core.media

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.database.dao.MediaStoreUriRow
import com.recall.app.core.model.AutoImportScope
import org.junit.Test

class MediaStorePhotoFilterTest {

    private fun candidate(
        displayName: String? = "IMG_20261211_120000.jpg",
        relativePath: String? = "DCIM/Camera/",
        bucket: String? = "Camera",
        mimeType: String? = "image/jpeg",
        dateTakenMs: Long? = 1_765_000_000_000L,
        isPending: Boolean = false,
        isTrashed: Boolean = false,
    ) = MediaStoreCandidate(
        mediaId = 42L,
        displayName = displayName,
        relativePath = relativePath,
        bucketDisplayName = bucket,
        mimeType = mimeType,
        dateTakenMs = dateTakenMs,
        dateAddedSeconds = 1_765_000_100L,
        sizeBytes = 128_000L,
        isPending = isPending,
        isTrashed = isTrashed,
    )

    @Test
    fun `ALL_PHOTOS accepts camera, downloads, WhatsApp, and screenshots while excluding pending and trashed`() {
        assertThat(MediaStorePhotoFilter.shouldImport(candidate(), AutoImportScope.ALL_PHOTOS)).isTrue()
        assertThat(
            MediaStorePhotoFilter.shouldImport(
                candidate(
                    relativePath = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/",
                    bucket = "WhatsApp Images",
                ),
                AutoImportScope.ALL_PHOTOS,
            ),
        ).isTrue()
        assertThat(
            MediaStorePhotoFilter.shouldImport(candidate(isPending = true), AutoImportScope.ALL_PHOTOS),
        ).isFalse()
        assertThat(
            MediaStorePhotoFilter.shouldImport(candidate(isTrashed = true), AutoImportScope.ALL_PHOTOS),
        ).isFalse()
        assertThat(
            MediaStorePhotoFilter.shouldImport(
                candidate(relativePath = "DCIM/.thumbnails/"),
                AutoImportScope.ALL_PHOTOS,
            ),
        ).isFalse()
        assertThat(
            MediaStorePhotoFilter.shouldImport(candidate(mimeType = "video/mp4"), AutoImportScope.ALL_PHOTOS),
        ).isFalse()
    }

    @Test
    fun `SCREENSHOTS_ONLY matches OEM screenshot paths and names and excludes camera photos`() {
        assertThat(MediaStorePhotoFilter.shouldImport(candidate(), AutoImportScope.SCREENSHOTS_ONLY)).isFalse()

        assertThat(
            MediaStorePhotoFilter.shouldImport(
                candidate(
                    displayName = "Screenshot_2026-12-11-15-00-00.png",
                    relativePath = "Pictures/Screenshots/",
                    bucket = "Screenshots",
                    mimeType = "image/png",
                ),
                AutoImportScope.SCREENSHOTS_ONLY,
            ),
        ).isTrue()

        assertThat(
            MediaStorePhotoFilter.shouldImport(
                candidate(
                    displayName = "capture.png",
                    relativePath = "DCIM/ScreenCapture/",
                    bucket = "ScreenCapture",
                    mimeType = "image/png",
                ),
                AutoImportScope.SCREENSHOTS_ONLY,
            ),
        ).isTrue()
    }

    @Test
    fun `resolveCapturedAtMs prefers dateTakenMs and falls back to dateAdded seconds`() {
        assertThat(
            MediaStorePhotoFilter.resolveCapturedAtMs(candidate(dateTakenMs = 99_000L)),
        ).isEqualTo(99_000L)

        assertThat(
            MediaStorePhotoFilter.resolveCapturedAtMs(candidate(dateTakenMs = null)),
        ).isEqualTo(1_765_000_100_000L)
    }

    @Test
    fun `reconcileStatusDiffs updates deleted and restored entries only on full scan`() {
        val rows = listOf(
            MediaStoreUriRow("id_keep", "content://media/external/images/media/1", "AVAILABLE"),
            MediaStoreUriRow("id_deleted", "content://media/external/images/media/2", "AVAILABLE"),
            MediaStoreUriRow("id_restored", "content://media/external/images/media/3", "MEDIA_UNAVAILABLE"),
        )
        val liveUris = setOf(
            "content://media/external/images/media/1",
            "content://media/external/images/media/3",
        )

        val partial = MediaStorePhotoFilter.reconcileStatusDiffs(rows, liveUris, fullScanCompleted = false)
        assertThat(partial.first).isEmpty()
        assertThat(partial.second).isEmpty()

        val full = MediaStorePhotoFilter.reconcileStatusDiffs(rows, liveUris, fullScanCompleted = true)
        assertThat(full.first).containsExactly("id_deleted")
        assertThat(full.second).containsExactly("id_restored")
    }
}
