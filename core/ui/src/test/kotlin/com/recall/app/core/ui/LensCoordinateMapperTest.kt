package com.recall.app.core.ui

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrScript
import com.recall.app.core.ui.components.LensCoordinateMapper
import org.junit.Test

class LensCoordinateMapperTest {

    @Test
    fun `portrait screenshot fitted inside wide container aligns horizontally centered without drift`() {
        val fitted = LensCoordinateMapper.computeFittedImageRect(
            containerWidth = 1000f,
            containerHeight = 800f,
            imageWidth = 1080,
            imageHeight = 1920,
        )

        // Height fits 800; width = 800 * (1080/1920) = 450; left letterbox = (1000 - 450)/2 = 275
        assertThat(fitted.height).isWithin(0.01f).of(800f)
        assertThat(fitted.width).isWithin(0.01f).of(450f)
        assertThat(fitted.left).isWithin(0.01f).of(275f)
        assertThat(fitted.top).isWithin(0.01f).of(0f)

        val viewport = LensCoordinateMapper.normalizedToViewportRect(
            bounds = NormalizedRect(0f, 0.5f, 1f, 0.75f),
            fittedRect = fitted,
        )
        assertThat(viewport.left).isWithin(0.01f).of(275f)
        assertThat(viewport.width).isWithin(0.01f).of(450f)
        assertThat(viewport.top).isWithin(0.01f).of(400f)
        assertThat(viewport.height).isWithin(0.01f).of(200f)
    }

    @Test
    fun `findTappedBlock ignores letterbox clicks and selects smallest matching nested block`() {
        val fitted = LensCoordinateMapper.computeFittedImageRect(1000f, 800f, 1080, 1920)
        val outer =
            OcrBlock("outer", "s1", 0, "Header section", NormalizedRect(0.1f, 0.1f, 0.9f, 0.5f), OcrScript.LATIN)
        val inner = OcrBlock("inner", "s1", 1, "₹500", NormalizedRect(0.4f, 0.2f, 0.6f, 0.3f), OcrScript.LATIN)

        // Tap inside left letterbox (x = 100 < fitted.left 275) -> null
        assertThat(LensCoordinateMapper.findTappedBlock(100f, 200f, fitted, listOf(outer, inner))).isNull()

        // Tap inside inner block (normX=0.5 -> 275 + 225 = 500, normY=0.25 -> 200)
        val hit = LensCoordinateMapper.findTappedBlock(500f, 200f, fitted, listOf(outer, inner))
        assertThat(hit?.id).isEqualTo("inner")
    }
}
