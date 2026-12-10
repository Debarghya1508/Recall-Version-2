package com.recall.app.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.recall.app.core.common.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Generates clean, non-copyrighted synthetic demonstration screenshots for first-time users
 * covering payments, travel, internships, code, hotel bookings, and Hindi+English notices.
 */
@Singleton
class DemoDatasetSeeder @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    private data class DemoTemplate(
        val fileName: String,
        val headerBg: Int,
        val title: String,
        val body: String,
        val monospace: Boolean = false,
    )

    private val templates = listOf(
        DemoTemplate(
            fileName = "demo_upi_receipt.png",
            headerBg = Color.rgb(20, 83, 45),
            title = "UPI Payment Successful",
            body = "Paid to: IRCTC Rail Connect\n" +
                "Amount: ₹1,485.00\n" +
                "UPI ID: irctc@okicici\n" +
                "UTR / Ref No: 432981054712\n" +
                "Date: 04 Dec 2026, 09:42 AM\n" +
                "Status: Debited from Savings A/C **4821",
        ),
        DemoTemplate(
            fileName = "demo_train_ticket.png",
            headerBg = Color.rgb(30, 58, 138),
            title = "E-Ticket Confirmation",
            body = "Indian Railways Booking\n" +
                "PNR: 4829104756\n" +
                "Train: 12005 Kalka Shatabdi\n" +
                "Route: New Delhi (NDLS) -> Shimla\n" +
                "Departure: 18 Dec 2026 at 06:30 AM\n" +
                "Total Fare: ₹1,485.00",
        ),
        DemoTemplate(
            fileName = "demo_ai_internship.png",
            headerBg = Color.rgb(76, 29, 149),
            title = "ChiSquareX AI Internship 2026",
            body = "Role: Applied AI & Android Research Intern\n" +
                "Location: Bengaluru / Hybrid\n" +
                "Stipend: ₹35,000 / month\n" +
                "Apply before: 22 Dec 2026\n" +
                "Contact: careers@chisquarex.example\n" +
                "Portal: https://chisquarex.example/internships",
        ),
        DemoTemplate(
            fileName = "demo_python_code.png",
            headerBg = Color.rgb(30, 41, 59),
            title = "binary_search.py",
            body = "def binary_search(nums: list[int], target: int) -> int:\n" +
                "    low, high = 0, len(nums) - 1\n" +
                "    while low <= high:\n" +
                "        mid = (low + high) // 2\n" +
                "        if nums[mid] == target:\n" +
                "            return mid\n" +
                "        elif nums[mid] < target:\n" +
                "            low = mid + 1\n" +
                "        else:\n" +
                "            high = mid - 1\n" +
                "    return -1",
            monospace = true,
        ),
        DemoTemplate(
            fileName = "demo_hotel_shimla.png",
            headerBg = Color.rgb(15, 118, 110),
            title = "Hotel Reservation Confirmed",
            body = "Pine View Heritage Stay, Shimla\n" +
                "Booking ID: PVH-994210\n" +
                "Check-in: 18 Dec 2026 (12:00 PM)\n" +
                "Check-out: 21 Dec 2026 (11:00 AM)\n" +
                "Amount Paid: ₹4,200.00\n" +
                "Helpdesk: +91 9876543210",
        ),
        DemoTemplate(
            fileName = "demo_hindi_notice.png",
            headerBg = Color.rgb(154, 52, 18),
            title = "यात्रा सूचना / Travel Alert",
            body = "शिमला यात्रा: कृपया प्रस्थान से 30 मिनट पहले\n" +
                "प्लेटफॉर्म संख्या 4 पर पहुँचें।\n" +
                "Platform 4 • Departure 06:30 AM\n" +
                "Helpline: 139",
        ),
    )

    suspend fun generateDemoFiles(): List<File> = withContext(ioDispatcher) {
        val demoDir = File(context.filesDir, "demo_src").apply { mkdirs() }
        templates.map { template ->
            val outFile = File(demoDir, template.fileName)
            if (!outFile.exists() || outFile.length() == 0L) {
                renderTemplateToPng(template, outFile)
            }
            outFile
        }
    }

    private fun renderTemplateToPng(template: DemoTemplate, outFile: File) {
        val width = 1080
        val height = 1440
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = template.headerBg }
        canvas.drawRect(0f, 0f, width.toFloat(), 240f, headerPaint)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 54f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(template.title, 64f, 145f, titlePaint)

        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(24, 24, 27)
            textSize = if (template.monospace) 34f else 42f
            typeface = if (template.monospace) Typeface.MONOSPACE else Typeface.SANS_SERIF
        }
        val layout = StaticLayout.Builder
            .obtain(template.body, 0, template.body.length, bodyPaint, width - 128)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(16f, 1.15f)
            .build()

        canvas.save()
        canvas.translate(64f, 320f)
        layout.draw(canvas)
        canvas.restore()

        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        bitmap.recycle()
    }
}
