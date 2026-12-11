package com.recall.app.feature.lens

import com.recall.app.core.model.ScreenshotDetail
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Formats an indexed screenshot and its extracted structured intelligence into clean offline
 * Markdown suitable for clipboard copy or export into external note-taking apps.
 */
internal object LensNoteDigestFormatter {

    fun toMarkdown(detail: ScreenshotDetail, locale: Locale = Locale.getDefault()): String {
        val formatter = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
        val captureDate = formatter.format(Date(detail.summary.contentDateMs ?: detail.summary.capturedAtMs))

        return buildString {
            appendLine("# Recall Memory Note")
            appendLine("- **Date:** $captureDate")
            appendLine("- **Resolution:** ${detail.width}×${detail.height} (${detail.fileSizeBytes / 1024} KB)")
            if (detail.summary.categories.isNotEmpty()) {
                appendLine("- **Collections:** ${detail.summary.categories.joinToString(", ") { it.displayName }}")
            }
            if (detail.summary.visualTags.isNotEmpty()) {
                appendLine("- **Visual Objects:** ${detail.summary.visualTags.joinToString(", ")}")
            }
            if (detail.summary.dominantColors.isNotEmpty()) {
                appendLine("- **Colors:** ${detail.summary.dominantColors.joinToString(", ")}")
            }
            if (detail.entities.isNotEmpty()) {
                appendLine()
                appendLine("## Extracted Facts")
                detail.entities.forEach { entity ->
                    appendLine("- **${entity.type.name}:** ${entity.rawValue}")
                }
            }
            val ocr = detail.ocrDocument?.rawText?.trim().orEmpty()
            if (ocr.isNotBlank()) {
                appendLine()
                appendLine("## Recognized Text")
                appendLine(ocr)
            }
        }.trim()
    }
}
