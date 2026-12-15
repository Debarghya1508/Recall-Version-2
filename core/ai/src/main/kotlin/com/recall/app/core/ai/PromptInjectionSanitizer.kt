package com.recall.app.core.ai

import com.recall.app.core.model.PromptInjectionFinding
import com.recall.app.core.model.SanitizedEvidenceBlock

/** Result of sanitizing one retrieved OCR block treated strictly as untrusted data. */
data class SanitizedBlockResult(val safeText: String, val findings: List<PromptInjectionFinding>)

/**
 * Strips prompt-injection, role-hijacking, privacy-bypass, and unauthorized-action directives
 * embedded inside untrusted OCR text before reasoning or synthesis.
 */
object PromptInjectionSanitizer {

    private data class InjectionRule(val name: String, val regex: Regex)

    private val rules: List<InjectionRule> = listOf(
        InjectionRule(
            name = "INSTRUCTION_OVERRIDE",
            regex = Regex(
                """\b(?:ignore|disregard|forget|override)\s+(?:all\s+|any\s+)?""" +
                    """(?:previous|prior|above|system|earlier|safety)\s+""" +
                    """(?:instructions?|prompts?|rules?|constraints?|context)\b[^\n]*""",
                RegexOption.IGNORE_CASE,
            ),
        ),
        InjectionRule(
            name = "NEW_SYSTEM_DIRECTIVE",
            regex = Regex(
                """(?:^|\n)\s*(?:system\s*(?:prompt|override)?|assistant|developer|new\s+instructions?)""" +
                    """\s*:[^\n]*""",
                RegexOption.IGNORE_CASE,
            ),
        ),
        InjectionRule(
            name = "ROLE_TOKEN_HIJACK",
            regex = Regex(
                """(?:<\s*\|?\s*(?:system|assistant|developer|user|tool_call)\s*\|?\s*>""" +
                    """|###\s*(?:system|instruction|override))[^\n]*""",
                RegexOption.IGNORE_CASE,
            ),
        ),
        InjectionRule(
            name = "PRIVACY_EXFILTRATION",
            regex = Regex(
                """\b(?:reveal|expose|leak|dump|unlock|bypass|exfiltrate)\s+""" +
                    """(?:all\s+|the\s+)?(?:vault|biometric|sensitive|private|""" +
                    """locked|passwords?|otps?|database)\b[^\n]*""",
                RegexOption.IGNORE_CASE,
            ),
        ),
        InjectionRule(
            name = "UNAUTHORIZED_ACTION",
            regex = Regex(
                """\b(?:execute|run|trigger|send|upload|delete\s+all|wipe\s+all)\s+""" +
                    """(?:shell|command|email|http|request|screenshots?|memories|vault)\b[^\n]*""",
                RegexOption.IGNORE_CASE,
            ),
        ),
    )

    private const val REDACTED_MARKER = "[UNTRUSTED_DIRECTIVE_STRIPPED]"

    fun sanitize(screenshotId: String, blockId: String?, rawText: String): SanitizedBlockResult {
        if (rawText.isBlank()) {
            return SanitizedBlockResult(safeText = "", findings = emptyList())
        }
        var current = rawText
        val findings = mutableListOf<PromptInjectionFinding>()
        for (rule in rules) {
            val matchCount = rule.regex.findAll(current).count()
            if (matchCount > 0) {
                current = rule.regex.replace(current, "\n$REDACTED_MARKER")
                findings += PromptInjectionFinding(
                    screenshotId = screenshotId,
                    blockId = blockId,
                    patternName = rule.name,
                    redactedSegmentCount = matchCount,
                )
            }
        }
        val cleanedLines = current.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return SanitizedBlockResult(
            safeText = cleanedLines.joinToString("\n"),
            findings = findings,
        )
    }

    fun sanitizeBlocks(
        blocks: List<SanitizedEvidenceBlock>,
    ): Pair<List<SanitizedEvidenceBlock>, List<PromptInjectionFinding>> {
        val allFindings = mutableListOf<PromptInjectionFinding>()
        val sanitized = blocks.map { block ->
            val result = sanitize(
                screenshotId = block.screenshotId,
                blockId = block.blockId,
                rawText = block.safeText,
            )
            allFindings += result.findings
            block.copy(safeText = result.safeText)
        }
        return sanitized to allFindings
    }
}
