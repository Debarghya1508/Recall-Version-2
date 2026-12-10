package com.recall.app.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class CoreModelsTest {
    @Test
    fun `appResult map transforms success and preserves failure`() {
        val success: AppResult<Int> = AppResult.Success(21)
        assertThat(success.map { it * 2 }).isEqualTo(AppResult.Success(42))

        val failure: AppResult<Int> = AppResult.Failure(AppError.Validation("bad input"))
        assertThat(failure.map { it * 2 }).isEqualTo(failure)
        assertThat(failure.getOrNull()).isNull()
    }

    @Test
    fun `smartCategory defines all 12 built-in collections with unique ids`() {
        val entries = SmartCategory.entries
        assertThat(entries).hasSize(12)
        assertThat(entries.map { it.collectionId }.distinct()).hasSize(12)
        assertThat(SmartCategory.SENSITIVE_INFO.isSensitiveByDefault).isTrue()
        assertThat(SmartCategory.PAYMENTS_FINANCE.isSensitiveByDefault).isFalse()
    }

    @Test
    fun `normalizedRect validates 0 to 1 bounds and ordering`() {
        val rect = NormalizedRect(0.1f, 0.2f, 0.8f, 0.9f)
        assertThat(rect.left).isEqualTo(0.1f)

        assertThrows(IllegalArgumentException::class.java) {
            NormalizedRect(-0.1f, 0f, 0.5f, 0.5f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NormalizedRect(0.8f, 0.2f, 0.4f, 0.9f)
        }
    }
}
