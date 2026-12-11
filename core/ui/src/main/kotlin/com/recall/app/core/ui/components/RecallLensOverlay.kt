package com.recall.app.core.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.ui.theme.RecallThemeTokens

@Composable
fun RecallLensOverlay(
    imageModel: Any?,
    imageWidth: Int,
    imageHeight: Int,
    blocks: List<OcrBlock>,
    entities: List<ExtractedEntity>,
    selectedBlockId: String?,
    overlayEnabled: Boolean,
    onSelectBlock: (OcrBlock?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val haptics = LocalHapticFeedback.current
    val reducedMotion = RecallThemeTokens.isReducedMotion
    val pulseAlpha = if (reducedMotion) {
        0.34f
    } else {
        val transition = rememberInfiniteTransition(label = "lensPulse")
        val anim by transition.animateFloat(
            initialValue = 0.16f,
            targetValue = 0.36f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "lensPulseAlpha",
        )
        anim
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.tertiary

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 4f)
                    scale = nextScale
                    if (nextScale <= 1.01f) {
                        offsetX = 0f
                        offsetY = 0f
                    } else {
                        val maxPanX = (size.width * (nextScale - 1f)) / 2f
                        val maxPanY = (size.height * (nextScale - 1f)) / 2f
                        offsetX = (offsetX + pan.x).coerceIn(-maxPanX, maxPanX)
                        offsetY = (offsetY + pan.y).coerceIn(-maxPanY, maxPanY)
                    }
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offsetX
                translationY = offsetY
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(blocks, imageWidth, imageHeight) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.05f) {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            } else {
                                scale = 2.15f
                            }
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                        onTap = { tapOffset ->
                            val fitted = LensCoordinateMapper.computeFittedImageRect(
                                containerWidth = size.width.toFloat(),
                                containerHeight = size.height.toFloat(),
                                imageWidth = imageWidth,
                                imageHeight = imageHeight,
                            )
                            val hit = LensCoordinateMapper.findTappedBlock(tapOffset.x, tapOffset.y, fitted, blocks)
                            if (hit != null) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onSelectBlock(hit)
                        },
                    )
                }
                .semantics {
                    contentDescription = "Interactive Recall Lens viewer with ${blocks.size} text blocks"
                    customActions = blocks.take(25).map { block ->
                        CustomAccessibilityAction(label = "Select block: ${block.text.take(40)}") {
                            onSelectBlock(block)
                            true
                        }
                    }
                },
        ) {
            AsyncImage(
                model = imageModel,
                contentDescription = "Screenshot preview",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )

            if (overlayEnabled) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val fitted = LensCoordinateMapper.computeFittedImageRect(
                        containerWidth = size.width,
                        containerHeight = size.height,
                        imageWidth = imageWidth,
                        imageHeight = imageHeight,
                    )
                    val radius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    blocks.forEach { block ->
                        val rect = LensCoordinateMapper.normalizedToViewportRect(block.bounds, fitted)
                        val isSelected = block.id == selectedBlockId
                        if (isSelected) {
                            drawRoundRect(
                                color = primaryColor.copy(alpha = pulseAlpha),
                                topLeft = Offset(rect.left, rect.top),
                                size = Size(rect.width, rect.height),
                                cornerRadius = radius,
                            )
                        }
                        drawRoundRect(
                            color = if (isSelected) primaryColor else primaryColor.copy(alpha = 0.42f),
                            topLeft = Offset(rect.left, rect.top),
                            size = Size(rect.width, rect.height),
                            cornerRadius = radius,
                            style = Stroke(width = if (isSelected) 2.5.dp.toPx() else 1.25.dp.toPx()),
                        )
                    }
                    entities.forEach { entity ->
                        val bounds = entity.bounds ?: return@forEach
                        val rect = LensCoordinateMapper.normalizedToViewportRect(bounds, fitted)
                        drawRoundRect(
                            color = secondaryColor.copy(alpha = 0.85f),
                            topLeft = Offset(rect.left, rect.top),
                            size = Size(rect.width, rect.height),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                            style = Stroke(width = 1.25.dp.toPx()),
                        )
                    }
                }
            }
        }
    }
}
