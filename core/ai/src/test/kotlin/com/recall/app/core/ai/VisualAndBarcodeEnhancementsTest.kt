package com.recall.app.core.ai

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.NormalizedRect
import org.junit.Test

class VisualAndBarcodeEnhancementsTest {

    @Test
    fun `dominant color analyzer identifies primary center subject color and layout similarity`() {
        val w = 24
        val h = 24
        val bluePixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (x in 5..18 && y in 5..18) 0xFF1D4ED8.toInt() else 0xFFF8FAFC.toInt()
        }
        val similarBluePixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (x in 6..19 && y in 5..18) 0xFF2563EB.toInt() else 0xFFFFFFFF.toInt()
        }
        val redPixels = IntArray(w * h) { 0xFFDC2626.toInt() }

        val blueRes = DominantColorAnalyzer.analyzePixels(bluePixels, w, h)
        val blue2Res = DominantColorAnalyzer.analyzePixels(similarBluePixels, w, h)
        val redRes = DominantColorAnalyzer.analyzePixels(redPixels, w, h)

        assertThat(blueRes.dominantColors).contains("Blue")
        assertThat(redRes.dominantColors).contains("Red")

        val simBlueBlue = DominantColorAnalyzer.signatureSimilarity(blueRes.colorSignature, blue2Res.colorSignature)
        val simBlueRed = DominantColorAnalyzer.signatureSimilarity(blueRes.colorSignature, redRes.colorSignature)
        assertThat(simBlueBlue).isGreaterThan(0.90)
        assertThat(simBlueBlue).isGreaterThan(simBlueRed + 0.30)
    }

    @Test
    fun `barcode entity mapper handles wifi qr, upi qr, urls, and product barcodes`() {
        val box = NormalizedRect(0.1f, 0.1f, 0.4f, 0.4f)

        val wifi = BarcodeEntityMapper.mapBarcodePayload(
            rawValue = "WIFI:T:WPA;S:ChiSquareX-Lab;P:Recall2026;;",
            isQrFormat = true,
            isWifiType = true,
            bounds = box,
            screenshotId = "s1",
        )
        assertThat(wifi).hasSize(1)
        assertThat(wifi.first().type).isEqualTo(EntityType.WIFI_CONFIG)
        assertThat(wifi.first().rawValue).contains("ChiSquareX-Lab")

        val upi = BarcodeEntityMapper.mapBarcodePayload(
            rawValue = "upi://pay?pa=merchant@okaxis&pn=Metro&am=500",
            isQrFormat = true,
            isWifiType = false,
            bounds = box,
            screenshotId = "s1",
        )
        assertThat(upi.map { it.type }).containsExactly(EntityType.QR_CODE, EntityType.UPI_ID)

        val product = BarcodeEntityMapper.mapBarcodePayload(
            rawValue = "8901234567890",
            isQrFormat = false,
            isWifiType = false,
            bounds = box,
            screenshotId = "s1",
        )
        assertThat(product.single().type).isEqualTo(EntityType.BARCODE)
    }
}
