package com.recall.app.core.ui.components

import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock

/**
 * Pure geometry helpers keeping normalized OCR/entity boxes locked to the actual
 * rendered ContentScale.Fit image bounds inside a container.
 */
object LensCoordinateMapper {

    data class FittedRect(val left: Float, val top: Float, val width: Float, val height: Float)

    fun computeFittedImageRect(
        containerWidth: Float,
        containerHeight: Float,
        imageWidth: Int,
        imageHeight: Int,
    ): FittedRect {
        val validContainer = containerWidth > 0f && containerHeight > 0f
        val validImage = imageWidth > 0 && imageHeight > 0
        if (!validContainer || !validImage) {
            return FittedRect(0f, 0f, containerWidth.coerceAtLeast(0f), containerHeight.coerceAtLeast(0f))
        }
        val containerAspect = containerWidth / containerHeight
        val imageAspect = imageWidth.toFloat() / imageHeight.toFloat()
        return if (imageAspect > containerAspect) {
            val drawnHeight = containerWidth / imageAspect
            val top = (containerHeight - drawnHeight) / 2f
            FittedRect(left = 0f, top = top, width = containerWidth, height = drawnHeight)
        } else {
            val drawnWidth = containerHeight * imageAspect
            val left = (containerWidth - drawnWidth) / 2f
            FittedRect(left = left, top = 0f, width = drawnWidth, height = containerHeight)
        }
    }

    fun normalizedToViewportRect(bounds: NormalizedRect, fittedRect: FittedRect): FittedRect = FittedRect(
        left = fittedRect.left + bounds.left * fittedRect.width,
        top = fittedRect.top + bounds.top * fittedRect.height,
        width = (bounds.right - bounds.left) * fittedRect.width,
        height = (bounds.bottom - bounds.top) * fittedRect.height,
    )

    fun findTappedBlock(tapX: Float, tapY: Float, fittedRect: FittedRect, blocks: List<OcrBlock>): OcrBlock? {
        if (fittedRect.width <= 0f || fittedRect.height <= 0f || blocks.isEmpty()) return null
        val normX = (tapX - fittedRect.left) / fittedRect.width
        val normY = (tapY - fittedRect.top) / fittedRect.height
        if (normX !in 0f..1f || normY !in 0f..1f) return null

        return blocks
            .filter { block ->
                normX in block.bounds.left..block.bounds.right &&
                    normY in block.bounds.top..block.bounds.bottom
            }
            .minByOrNull { block ->
                (block.bounds.right - block.bounds.left) * (block.bounds.bottom - block.bounds.top)
            }
    }
}
