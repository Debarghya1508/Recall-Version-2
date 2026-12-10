package com.recall.app.core.common

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LogRedactorTest {
    @Test
    fun `redact strips uris, upi handles, emails, phone numbers, and quoted text`() {
        val raw =
            "Processing content://media/external/images/media/42 " +
                "from user@okicici phone +91 9876543210 text \"Paid Rs 1485 to IRCTC\""

        val redacted = LogRedactor.redact(raw)

        assertThat(redacted).doesNotContain("content://")
        assertThat(redacted).doesNotContain("user@okicici")
        assertThat(redacted).doesNotContain("9876543210")
        assertThat(redacted).doesNotContain("IRCTC")
        assertThat(redacted).contains("[REDACTED_URI]")
        assertThat(redacted).contains("[REDACTED_HANDLE]")
        assertThat(redacted).contains("[REDACTED_NUM]")
        assertThat(redacted).contains("\"[REDACTED_TEXT]\"")
    }
}
