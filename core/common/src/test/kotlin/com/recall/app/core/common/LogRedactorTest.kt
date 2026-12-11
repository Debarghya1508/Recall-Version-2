package com.recall.app.core.common

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LogRedactorTest {
    @Test
    fun `redact strips uris, upi handles, emails, phone numbers, amounts, pan, otp, and quoted text`() {
        val raw =
            "Processing content://media/external/images/media/42 " +
                "from user@okicici phone +91 9876543210 amount ₹1,485 PAN ABCDE1234F " +
                "OTP 842910 text \"Paid Rs 1485 to IRCTC\""

        val redacted = LogRedactor.redact(raw)

        assertThat(redacted).doesNotContain("content://")
        assertThat(redacted).doesNotContain("user@okicici")
        assertThat(redacted).doesNotContain("9876543210")
        assertThat(redacted).doesNotContain("1,485")
        assertThat(redacted).doesNotContain("ABCDE1234F")
        assertThat(redacted).doesNotContain("842910")
        assertThat(redacted).doesNotContain("IRCTC")
        assertThat(redacted).contains("[REDACTED_URI]")
        assertThat(redacted).contains("[REDACTED_HANDLE]")
        assertThat(redacted).contains("[REDACTED_PAN]")
        assertThat(redacted).contains("[REDACTED_SECRET]")
        assertThat(redacted).contains("[REDACTED_AMOUNT]")
        assertThat(redacted).contains("[REDACTED_NUM]")
        assertThat(redacted).contains("\"[REDACTED_TEXT]\"")
    }
}
