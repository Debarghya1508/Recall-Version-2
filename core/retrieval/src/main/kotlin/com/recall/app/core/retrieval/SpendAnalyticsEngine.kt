package com.recall.app.core.retrieval

import com.recall.app.core.database.dao.SpendEntityRow
import com.recall.app.core.model.CategorySpendBreakdown
import com.recall.app.core.model.CurrencyTotal
import com.recall.app.core.model.MonthSpendBucket
import com.recall.app.core.model.SpendAnalyticsSummary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pure Kotlin offline expense summarizer computed over extracted AMOUNT entities.
 * Deduplicates multiple extracted amounts inside a single receipt (selecting its largest primary total)
 * and prevents cross-receipt inflation when identical (day, currency, amount) entries share the same screenshot set.
 */
object SpendAnalyticsEngine {

    private val yearMonthFormatter = DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT)
    private val monthLabelFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ROOT)
    private const val DAY_MS = 86_400_000L

    fun compute(
        rows: List<SpendEntityRow>,
        windowDays: Int,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): SpendAnalyticsSummary {
        if (rows.isEmpty()) {
            return SpendAnalyticsSummary(
                windowDays = windowDays,
                receiptCount = 0,
                totalsByCurrency = emptyList(),
                categoryBreakdown = emptyList(),
                monthlyTrend = emptyList(),
                topReceiptIds = emptyList(),
            )
        }

        // Group per receipt -> pick the primary (largest plausible) total amount per receipt
        val primaryPerReceipt = rows
            .groupBy { it.screenshotId }
            .values
            .mapNotNull { items -> items.maxByOrNull { it.numericValue } }

        // Deduplicate near-duplicate receipt captures sharing identical (day, currency, amount)
        val seenKeys = HashSet<String>()
        val dedupedReceipts = primaryPerReceipt.filter { row ->
            val eventMs = row.epochMs ?: row.contentDateMs ?: row.capturedAtMs
            val dayBucket = eventMs / DAY_MS
            val curr = row.currency ?: "INR"
            val rounded = String.format(Locale.ROOT, "%.2f", row.numericValue)
            seenKeys.add("$dayBucket|$curr|$rounded")
        }

        val totalsByCurrency = dedupedReceipts
            .groupBy { it.currency ?: "INR" }
            .map { (currency, items) ->
                CurrencyTotal(
                    currency = currency,
                    totalAmount = items.sumOf { it.numericValue },
                    transactionCount = items.size,
                )
            }
            .sortedByDescending { it.totalAmount }

        val categoryBreakdown = dedupedReceipts
            .groupBy { (it.categoryName ?: "Uncategorized") to (it.currency ?: "INR") }
            .map { (key, items) ->
                CategorySpendBreakdown(
                    categoryName = key.first,
                    currency = key.second,
                    totalAmount = items.sumOf { it.numericValue },
                    itemCount = items.size,
                )
            }
            .sortedByDescending { it.totalAmount }
            .take(8)

        val monthlyTrend = dedupedReceipts
            .groupBy { row ->
                val eventMs = row.epochMs ?: row.contentDateMs ?: row.capturedAtMs
                val zdt = Instant.ofEpochMilli(eventMs).atZone(zoneId)
                val key = yearMonthFormatter.format(zdt)
                val label = monthLabelFormatter.format(zdt)
                Triple(key, label, row.currency ?: "INR")
            }
            .map { (key, items) ->
                MonthSpendBucket(
                    monthLabel = key.second,
                    yearMonthKey = key.first,
                    currency = key.third,
                    totalAmount = items.sumOf { it.numericValue },
                    itemCount = items.size,
                )
            }
            .sortedByDescending { it.yearMonthKey }
            .take(6)

        val topReceiptIds = dedupedReceipts
            .sortedByDescending { it.numericValue }
            .take(5)
            .map { it.screenshotId }

        return SpendAnalyticsSummary(
            windowDays = windowDays,
            receiptCount = dedupedReceipts.size,
            totalsByCurrency = totalsByCurrency,
            categoryBreakdown = categoryBreakdown,
            monthlyTrend = monthlyTrend,
            topReceiptIds = topReceiptIds,
        )
    }
}
