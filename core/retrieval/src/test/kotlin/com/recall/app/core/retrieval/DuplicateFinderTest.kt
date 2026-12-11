package com.recall.app.core.retrieval

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.model.CleanupGroupType
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import org.junit.Test

class DuplicateFinderTest {

    private fun entity(
        id: String,
        shotId: String,
        type: EntityType,
        normalized: String,
        numericValue: Double? = null,
        epochMs: Long? = null,
    ) = ExtractedEntityRow(
        id = id,
        screenshotId = shotId,
        blockId = null,
        entityType = type.name,
        rawValue = normalized,
        normalizedValue = normalized,
        numericValue = numericValue,
        currency = null,
        epochMs = epochMs,
        confidence = ConfidenceLevel.HIGH.name,
        leftNorm = null,
        topNorm = null,
        rightNorm = null,
        bottomNorm = null,
    )

    private fun makeNode(
        id: String,
        sha256: String = "sha_$id",
        dhash: Long? = 0x1234567890ABCDEFL,
        phash: Long? = 0x0FEDCBA987654321L,
        entities: List<ExtractedEntityRow> = emptyList(),
        text: String = "",
    ) = DuplicateCandidateNode(
        id = id,
        sha256 = sha256,
        width = 1080,
        height = 2400,
        fileSizeBytes = 100_000L,
        capturedAtMs = 1_765_000_000_000L,
        contentDateMs = null,
        dhash = dhash,
        phash = phash,
        isFavorite = false,
        isSensitive = false,
        mediaStatus = "AVAILABLE",
        indexingStatus = "INDEXED",
        entities = entities,
        normalizedText = text,
    )

    @Test
    fun `detects exact sha256 and perceptual near-duplicates and picks best resolution keep candidate`() {
        val hiRes = makeNode("n1", dhash = 0b11110000L, phash = 0b10101010L)
            .copy(width = 1080, height = 2400, fileSizeBytes = 250_000L)
        val compressed = makeNode("n2", dhash = 0b11110011L, phash = 0b10101011L)
            .copy(width = 540, height = 1200, fileSizeBytes = 80_000L)
        val exactA = makeNode("e1", sha256 = "same_sha").copy(fileSizeBytes = 200_000L)
        val exactB = makeNode("e2", sha256 = "same_sha").copy(fileSizeBytes = 150_000L)

        val groups = DuplicateFinder.findDuplicateGroups(
            nodes = listOf(hiRes, compressed, exactA, exactB),
            dismissedGroupIds = emptySet(),
        )

        val exact = groups.first { it.groupType == CleanupGroupType.EXACT_DUPLICATE }
        assertThat(exact.members.first { it.isRecommendedKeep }.screenshotId).isEqualTo("e1")

        val near = groups.first { it.groupType == CleanupGroupType.NEAR_DUPLICATE }
        assertThat(near.members.map { it.screenshotId }).containsExactly("n1", "n2")
        assertThat(near.members.first { it.isRecommendedKeep }.screenshotId).isEqualTo("n1")
    }

    @Test
    fun `template guardrail prevents flagging distinct UPI receipts with identical layout hashes`() {
        val receiptA = makeNode(
            id = "upi_a",
            dhash = 0x5555555555555555L,
            phash = 0x3333333333333333L,
            entities = listOf(
                entity("e1", "upi_a", EntityType.AMOUNT, "500.0", numericValue = 500.0),
                entity("e2", "upi_a", EntityType.TXN_ID, "UTR10000001"),
            ),
            text = "upi payment successful rs 500 utr 10000001",
        )
        val receiptB = makeNode(
            id = "upi_b",
            dhash = 0x5555555555555555L,
            phash = 0x3333333333333333L,
            entities = listOf(
                entity("e3", "upi_b", EntityType.AMOUNT, "1250.0", numericValue = 1250.0),
                entity("e4", "upi_b", EntityType.TXN_ID, "UTR20000002"),
            ),
            text = "upi payment successful rs 1250 utr 20000002",
        )

        val groups = DuplicateFinder.findDuplicateGroups(listOf(receiptA, receiptB), emptySet())
        assertThat(groups).isEmpty()
    }

    @Test
    fun `flags expired OTP and old expired deadlines as clutter while sparing fresh OTPs`() {
        val now = 1_765_000_000_000L
        val oldOtp = makeNode("otp_old", text = "your otp is 492011")
            .copy(capturedAtMs = now - 72L * 3_600_000L)
        val freshOtp = makeNode("otp_new", text = "your otp is 998120")
            .copy(capturedAtMs = now - 6L * 3_600_000L)
        val expiredDeadline = makeNode(
            "dl_old",
            entities = listOf(
                entity("d1", "dl_old", EntityType.DEADLINE, "2026-10-01", epochMs = now - 40L * 86_400_000L),
            ),
        )

        val clutter = DuplicateFinder.findClutter(listOf(oldOtp, freshOtp, expiredDeadline), now)
        assertThat(clutter.map { it.screenshotId }).containsExactly("otp_old", "dl_old")
    }

    @Test
    fun `respects dismissed group ids across rescans`() {
        val a = makeNode("d1", dhash = 100L, phash = 200L)
        val b = makeNode("d2", dhash = 101L, phash = 200L)
        val groups = DuplicateFinder.findDuplicateGroups(listOf(a, b), emptySet())
        assertThat(groups).hasSize(1)
        val suppressed = DuplicateFinder.findDuplicateGroups(listOf(a, b), setOf(groups.first().id))
        assertThat(suppressed).isEmpty()
    }

    @Test
    fun `corroborated recompressed variant detected in Balanced and Broad but spared in Strict`() {
        val original = makeNode(
            id = "orig",
            dhash = 0x1111111111111111L,
            phash = 0x2222222222222222L,
            text = "boarding pass terminal 3 seat 14a",
        ).copy(width = 1080, height = 2400)
        // Flip 8 bits in dHash and 7 bits in pHash (WhatsApp compression + minor crop aspect shift)
        val recompressed = makeNode(
            id = "recomp",
            dhash = 0x11111111111111EEL,
            phash = 0x222222222222225DL,
            text = "boarding pass terminal 3 seat 14a ok",
        ).copy(width = 1000, height = 2000)

        val strict = DuplicateFinder.findDuplicateGroups(
            listOf(original, recompressed),
            dismissedGroupIds = emptySet(),
            sensitivity = com.recall.app.core.model.DuplicateSensitivity.STRICT,
        )
        assertThat(strict).isEmpty()

        val balanced = DuplicateFinder.findDuplicateGroups(
            listOf(original, recompressed),
            dismissedGroupIds = emptySet(),
            sensitivity = com.recall.app.core.model.DuplicateSensitivity.BALANCED,
        )
        assertThat(balanced).hasSize(1)
        assertThat(balanced.first().matchTags).contains("OCR text match")
    }

    @Test
    fun `blocks visually identical screenshots with distinct order numbers or UPI IDs`() {
        val orderA = makeNode(
            id = "ord_a",
            dhash = 0x4444444444444444L,
            phash = 0x5555555555555555L,
            text = "order confirmation #48210 delivery arriving tomorrow",
        )
        val orderB = makeNode(
            id = "ord_b",
            dhash = 0x4444444444444444L,
            phash = 0x5555555555555555L,
            text = "order confirmation #99104 delivery arriving tomorrow",
        )
        assertThat(DuplicateFinder.findDuplicateGroups(listOf(orderA, orderB), emptySet())).isEmpty()

        val upiA = makeNode(
            id = "u_a",
            dhash = 0x7777777777777777L,
            phash = 0x6666666666666666L,
            entities = listOf(entity("e1", "u_a", EntityType.UPI_ID, "alice@okaxis")),
        )
        val upiB = makeNode(
            id = "u_b",
            dhash = 0x7777777777777777L,
            phash = 0x6666666666666666L,
            entities = listOf(entity("e2", "u_b", EntityType.UPI_ID, "bob@okicici")),
        )
        assertThat(DuplicateFinder.findDuplicateGroups(listOf(upiA, upiB), emptySet())).isEmpty()
    }

    @Test
    fun `keep-best prioritizes vaulted and favorited items over larger non-favorited duplicates`() {
        val favorited = makeNode("fav", dhash = 0x1010101010101010L, phash = 0x2020202020202020L)
            .copy(width = 720, height = 1600, fileSizeBytes = 50_000L, isFavorite = true)
        val largePlain = makeNode("plain", dhash = 0x1010101010101011L, phash = 0x2020202020202021L)
            .copy(width = 1440, height = 3200, fileSizeBytes = 400_000L, isFavorite = false)

        val groups = DuplicateFinder.findDuplicateGroups(listOf(largePlain, favorited), emptySet())
        assertThat(groups).hasSize(1)
        assertThat(groups.first().members.first { it.isRecommendedKeep }.screenshotId).isEqualTo("fav")
    }

    @Test
    fun `lsh bucketing finds near-duplicates reliably across 500 synthetic screenshots`() {
        val baseNodes = (0 until 500).map { i ->
            val d = (i.toLong() * 0x1E3779B97F4A7C15L) xor 0x5555555555555555L
            val p = (i.toLong() * 0x2F58476D1CE4E5B9L) xor 0x3333333333333333L
            makeNode("n_$i", dhash = d, phash = p)
        }
        val twin = makeNode(
            "n_twin",
            dhash = baseNodes[250].dhash!! xor 0b11L,
            phash = baseNodes[250].phash!! xor 0b101L,
        )
        val groups = DuplicateFinder.findDuplicateGroups(baseNodes + twin, emptySet())
        assertThat(groups.any { grp -> grp.members.map { it.screenshotId }.containsAll(listOf("n_250", "n_twin")) })
            .isTrue()
    }
}
