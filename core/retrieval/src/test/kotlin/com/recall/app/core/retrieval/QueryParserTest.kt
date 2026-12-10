package com.recall.app.core.retrieval

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.SmartCategory
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Test

class QueryParserTest {

    // Fixed reference timestamp: 2026-12-11T10:00:00Z
    private val refNowMs = ZonedDateTime.of(2026, 12, 11, 10, 0, 0, 0, ZoneOffset.UTC)
        .toInstant()
        .toEpochMilli()

    @Test
    fun `parses exact amount in rupees and sanitized FTS query`() {
        val facets = QueryParser.parse("UPI payment of 500 rupees", refNowMs, ZoneOffset.UTC)

        assertThat(facets.amountConstraint).isNotNull()
        assertThat(facets.amountConstraint?.exact).isEqualTo(500.0)
        assertThat(facets.amountConstraint?.currency).isEqualTo("INR")
        assertThat(facets.categoryHints).contains(SmartCategory.PAYMENTS_FINANCE)
        assertThat(facets.lexicalTerms).containsAtLeast("upi", "payment", "500")
        assertThat(facets.ftsMatchQuery).contains("500")
    }

    @Test
    fun `parses range and comparison amounts accurately`() {
        val under = QueryParser.parse("shoes under ₹1,500", refNowMs, ZoneOffset.UTC)
        assertThat(under.amountConstraint?.max).isEqualTo(1500.0)
        assertThat(under.amountConstraint?.currency).isEqualTo("INR")

        val between = QueryParser.parse("receipts between 400 and 600", refNowMs, ZoneOffset.UTC)
        assertThat(between.amountConstraint?.min).isEqualTo(400.0)
        assertThat(between.amountConstraint?.max).isEqualTo(600.0)
    }

    @Test
    fun `parses UPI handles, PNR numbers, and alphanumeric tracking IDs without breaking FTS syntax`() {
        val upi = QueryParser.parse("Payment to rahul@okaxis UTR12345678", refNowMs, ZoneOffset.UTC)
        assertThat(upi.exactIdentifiers).containsAtLeast("rahul@okaxis", "UTR12345678")
        assertThat(upi.ftsMatchQuery).doesNotContain("@")

        val pnr = QueryParser.parse("IRCTC PNR 4829104512", refNowMs, ZoneOffset.UTC)
        assertThat(pnr.exactIdentifiers).contains("4829104512")
        assertThat(pnr.categoryHints).contains(SmartCategory.TRAVEL)
    }

    @Test
    fun `distinguishes content date deadlines from capture date phrasing`() {
        val deadline = QueryParser.parse("AI internship December deadline", refNowMs, ZoneOffset.UTC)
        assertThat(deadline.temporalConstraint).isNotNull()
        assertThat(deadline.temporalConstraint?.target).isEqualTo(DateTarget.CONTENT_DATE)
        assertThat(deadline.temporalConstraint?.monthNumber).isEqualTo(12)
        assertThat(deadline.categoryHints).contains(SmartCategory.CAREER_INTERNSHIPS)

        val captured = QueryParser.parse("Train ticket captured last week", refNowMs, ZoneOffset.UTC)
        assertThat(captured.temporalConstraint?.target).isEqualTo(DateTarget.CAPTURE_DATE)
        assertThat(captured.categoryHints).contains(SmartCategory.TRAVEL)
    }

    @Test
    fun `detects visual attribute hints cleanly`() {
        val visual = QueryParser.parse("that blue shirt I saved", refNowMs, ZoneOffset.UTC)
        assertThat(visual.isVisualAppearanceHint).isTrue()
        assertThat(visual.categoryHints).contains(SmartCategory.SHOPPING)
    }
}
