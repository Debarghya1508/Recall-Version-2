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

    fun redact(message: String): String = message
        .replace(uriRegex, "[REDACTED_URI]")
        .replace(emailOrUpiRegex, "[REDACTED_HANDLE]")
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
