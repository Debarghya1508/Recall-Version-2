package com.recall.app.core.ai

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import com.recall.app.core.model.SmartCategory
import org.junit.Test

class RuleHybridCategoryClassifierTest {

    private val classifier = RuleHybridCategoryClassifier()

    @Test
    fun `legitimate UPI payment receipts are not false-flagged as sensitive`() {
        val doc = docOf("Paid ₹500 to Cafe Roastery via GPay UPI rahul@okaxis UTR 918273645512 Account XXXX1234")
        val predicted = classifier.classify(doc, emptyList())

        assertThat(predicted).containsKey(SmartCategory.PAYMENTS_FINANCE)
        assertThat(predicted).doesNotContainKey(SmartCategory.SENSITIVE_INFO)
    }

    @Test
    fun `multi-label flight payment receipt predicts both Travel and Payments`() {
        val doc = docOf("IndiGo Boarding Pass Flight 6E-204 PNR AB12CD Seat 14A Paid ₹4,850 via PhonePe UPI")
        val predicted = classifier.classify(doc, emptyList())

        assertThat(predicted.keys).containsAtLeast(
            SmartCategory.TRAVEL,
            SmartCategory.PAYMENTS_FINANCE,
        )
    }

    @Test
    fun `explicit OTP, Wi-Fi password, and PAN are flagged as Sensitive`() {
        val otp = classifier.classify(docOf("Your OTP is 849201. Do not share this verification code."), emptyList())
        assertThat(otp).containsKey(SmartCategory.SENSITIVE_INFO)

        val wifi = classifier.classify(docOf("Office Wi-Fi SSID: ChiSquareX Password: MySecretKey123"), emptyList())
        assertThat(wifi).containsKey(SmartCategory.SENSITIVE_INFO)

        val pan = classifier.classify(docOf("Income Tax Department PAN Card ABCDE1234F"), emptyList())
        assertThat(pan).containsKey(SmartCategory.SENSITIVE_INFO)
    }

    @Test
    fun `empty OCR text falls back to Miscellaneous cleanly`() {
        val predicted = classifier.classify(docOf("   "), emptyList())
        assertThat(predicted.keys).containsExactly(SmartCategory.MISCELLANEOUS)
    }

    @Test
    fun `labeled 24-sample validation split achieves strong Macro-F1 across all 12 categories`() {
        val samples = listOf(
            docOf("Paid ₹1,200 via PhonePe UPI UTR 334455667788") to setOf(SmartCategory.PAYMENTS_FINANCE),
            docOf("GPay Transaction ID TXN998877 Amount INR 450") to setOf(SmartCategory.PAYMENTS_FINANCE),
            docOf("IRCTC Train Ticket PNR 4829104512 Delhi to Shimla") to setOf(SmartCategory.TRAVEL),
            docOf("MakeMyTrip Hotel Reservation check-in Dec 20") to setOf(SmartCategory.TRAVEL),
            docOf("CSE 301 Lecture Notes Binomial Theorem Assignment") to setOf(SmartCategory.EDUCATION),
            docOf("Coursera Quiz marks Semester 5 University Syllabus") to setOf(SmartCategory.EDUCATION),
            docOf(
                "Google SWE Internship apply before Dec 15 stipend resume",
            ) to setOf(SmartCategory.CAREER_INTERNSHIPS),
            docOf("Internshala Software Engineer Intern Interview shortlisted") to
                setOf(SmartCategory.CAREER_INTERNSHIPS),
            docOf("Amazon Order ID 402-112 out for delivery tracking") to setOf(SmartCategory.SHOPPING),
            docOf("Myntra Buy Now MRP ₹1,999 Blue Shirt 40% discount") to setOf(SmartCategory.SHOPPING),
            docOf("Butter Chicken Recipe: 2 tablespoon masala, preheat oven") to setOf(SmartCategory.FOOD_RECIPES),
            docOf("Zomato Restaurant Menu Biryani Cafe order dinner") to setOf(SmartCategory.FOOD_RECIPES),
            docOf("def binary_search(arr, x): return -1 // Python algorithm") to setOf(SmartCategory.PROGRAMMING_CODE),
            docOf("Kotlin compile error NullPointerException git commit") to setOf(SmartCategory.PROGRAMMING_CODE),
            docOf("Official Certificate issued by Board Policy Agreement") to setOf(SmartCategory.DOCUMENTS),
            docOf("Bank Statement Application No verified Terms and Conditions") to setOf(SmartCategory.DOCUMENTS),
            docOf("WhatsApp Chat 10:42 am Hey! 10:45 am delivered replied") to setOf(SmartCategory.CONVERSATIONS),
            docOf("Telegram unread messages last seen 9:15 pm forwarded") to setOf(SmartCategory.CONVERSATIONS),
            docOf("BookMyShow PVR IMAX Movie Showtime Seat F12") to setOf(SmartCategory.ENTERTAINMENT),
            docOf("Netflix Season 2 Episode 4 Spotify Concert Ticket") to setOf(SmartCategory.ENTERTAINMENT),
            docOf("HDFC Bank OTP 918273 One-Time Password for login") to setOf(SmartCategory.SENSITIVE_INFO),
            docOf("Wi-Fi SSID Studio5G Password=StrongPass99") to setOf(SmartCategory.SENSITIVE_INFO),
            docOf("Sunrise mountain skyline photograph gallery") to setOf(SmartCategory.MISCELLANEOUS),
            docOf("Random quick sketch reminder dot") to setOf(SmartCategory.MISCELLANEOUS),
        )

        val macroF1 = computeMacroF1(samples)
        assertThat(macroF1).isAtLeast(0.85)
    }

    private fun computeMacroF1(dataset: List<Pair<OcrDocument, Set<SmartCategory>>>): Double {
        val f1Scores = SmartCategory.entries.map { category ->
            var tp = 0
            var fp = 0
            var fn = 0
            for ((doc, gold) in dataset) {
                val pred = classifier.classify(doc, emptyList()).keys
                val inGold = category in gold
                val inPred = category in pred
                when {
                    inGold && inPred -> tp++
                    !inGold && inPred -> fp++
                    inGold && !inPred -> fn++
                }
            }
            if (tp == 0) 0.0 else (2.0 * tp) / (2.0 * tp + fp + fn)
        }
        return f1Scores.average()
    }

    private fun docOf(text: String) = OcrDocument(
        screenshotId = "test_doc",
        rawText = text,
        normalizedText = text,
        detectedScripts = setOf(OcrScript.LATIN),
        blocks = emptyList(),
        engineVersion = 1,
        processedAtMs = 0L,
    )
}
