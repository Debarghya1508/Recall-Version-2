package com.recall.app.core.common

import android.util.Log

/**
 * Redacts PII, OCR snippets, content URIs, and file paths from logs.
 * Release builds suppress verbose/debug/info content logs entirely.
 */
object LogRedactor {
    private val emailOrUpiRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+""")
    private val uriRegex = Regex("""(content|file)://\S+""")
    private val phoneOrIdRegex = Regex("""(?<!\w)(?:\+?\d[\d\s-]{7,}\d)(?!\w)""")
    private val quotedContentRegex = Regex(""""[^"]{6,}"""")
    private val currencyRegex = Regex("""(?:₹|rs\.?|inr|\$|usd|€)\s*\d[\d,]*(?:\.\d{1,2})?""", RegexOption.IGNORE_CASE)
    private val panRegex = Regex("""\b[A-Z]{5}\d{4}[A-Z]\b""")
    private val otpRegex = Regex("""\b(?:otp|pin|cvv)\s*[:#-]?\s*\d{4,8}\b""", RegexOption.IGNORE_CASE)

    fun redact(message: String): String = message
        .replace(uriRegex, "[REDACTED_URI]")
        .replace(emailOrUpiRegex, "[REDACTED_HANDLE]")
        .replace(panRegex, "[REDACTED_PAN]")
        .replace(otpRegex, "[REDACTED_SECRET]")
        .replace(currencyRegex, "[REDACTED_AMOUNT]")
        .replace(phoneOrIdRegex, "[REDACTED_NUM]")
        .replace(quotedContentRegex, "\"[REDACTED_TEXT]\"")
}

interface RecallLogger {
    fun d(tag: String, message: String)

    fun w(tag: String, message: String, throwable: Throwable? = null)

    fun e(tag: String, message: String, throwable: Throwable? = null)
}

class AndroidRecallLogger(private val isDebug: Boolean) : RecallLogger {
    override fun d(tag: String, message: String) {
        if (isDebug) {
            Log.d(tag, LogRedactor.redact(message))
        }
    }

    override fun w(tag: String, message: String, throwable: Throwable?) {
        Log.w(tag, LogRedactor.redact(message), if (isDebug) throwable else null)
    }

    override fun e(tag: String, message: String, throwable: Throwable?) {
        Log.e(tag, LogRedactor.redact(message), if (isDebug) throwable else null)
    }
}
