package com.recall.app.feature.memories

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.MemoryCluster
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.ui.components.ScreenshotThumbnailBox
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

@Immutable
data class ConstellationSatellite(val screenshotId: String, val x: Float, val y: Float)

@Immutable
data class ConstellationHubNode(
    val cluster: MemoryCluster,
    val isSuggested: Boolean,
    val x: Float,
    val y: Float,
    val radiusPx: Float,
    val satellites: List<ConstellationSatellite>,
)

/**
 * Deterministic golden-angle radial layout & coordinate hit-tester for Connected Memories.
 */
object ConstellationLayoutEngine {
    private const val GOLDEN_ANGLE_RAD = 2.3999632f

    fun layoutClusters(
        clusters: List<MemoryCluster>,
        suggestedIds: Set<String>,
        width: Float,
        height: Float,
    ): List<ConstellationHubNode> {
        if (clusters.isEmpty() || width <= 0f || height <= 0f) return emptyList()
        val cx = width / 2f
        val cy = height / 2f
        val maxSpan = min(width, height) * 0.34f
        val n = clusters.size

        return clusters.mapIndexed { idx, cluster ->
            val fraction = if (n == 1) 0f else sqrt((idx + 0.5f) / n.toFloat())
            val theta = idx * GOLDEN_ANGLE_RAD
            val hubX = cx + maxSpan * fraction * cos(theta)
            val hubY = cy + maxSpan * fraction * sin(theta)
            val baseRadius = (22f + cluster.screenshotIds.size.coerceAtMost(8) * 2.2f)
            val orbitRadius = baseRadius + 30f
            val satCount = cluster.screenshotIds.size.coerceAtMost(8)
            val satellites = cluster.screenshotIds.take(8).mapIndexed { sIdx, sid ->
                val satAngle = theta + (2f * PI.toFloat() * sIdx / satCount.coerceAtLeast(1))
                ConstellationSatellite(
                    screenshotId = sid,
                    x = hubX + orbitRadius * cos(satAngle),
                    y = hubY + orbitRadius * sin(satAngle),
                )
            }
            ConstellationHubNode(
                cluster = cluster,
                isSuggested = cluster.id in suggestedIds,
                x = hubX,
                y = hubY,
                radiusPx = baseRadius,
                satellites = satellites,
            )
        }
    }

    fun findTappedHub(
        tapX: Float,
        tapY: Float,
        nodes: List<ConstellationHubNode>,
        panX: Float,
        panY: Float,
        zoom: Float,
        viewportSize: IntSize,
    ): ConstellationHubNode? {
        if (nodes.isEmpty() || zoom <= 0f) return null
        val cx = viewportSize.width / 2f
        val cy = viewportSize.height / 2f
        val canvasX = ((tapX - cx - panX) / zoom) + cx
        val canvasY = ((tapY - cy - panY) / zoom) + cy
        return nodes.firstOrNull { node ->
            hypot(canvasX - node.x, canvasY - node.y) <= (node.radiusPx + 24f / zoom)
        }
    }
}

@Composable
fun MemoryConstellationView(
    clusters: List<MemoryCluster>,
    suggestedIds: Set<String>,
    onOpenScreenshot: (String) -> Unit,
    onAccept: (String) -> Unit,
    onReject: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val reducedMotion = RecallThemeTokens.isReducedMotion
    val textMeasurer = rememberTextMeasurer()

    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var selectedClusterId by rememberSaveable { mutableStateOf(clusters.firstOrNull()?.id) }

    val activeCluster = clusters.firstOrNull { it.id == selectedClusterId } ?: clusters.firstOrNull()
    val hubs = remember(clusters, suggestedIds, viewport) {
        ConstellationLayoutEngine.layoutClusters(
            clusters = clusters.take(24),
            suggestedIds = suggestedIds,
            width = viewport.width.toFloat(),
            height = viewport.height.toFloat(),
        )
    }

    val pulseRadius = if (reducedMotion) {
        1.15f
    } else {
        val transition = rememberInfiniteTransition(label = "constellationPulse")
        val value by transition.animateFloat(
            initialValue = 1.05f,
            targetValue = 1.32f,
            animationSpec = infiniteRepeatable(
                animation = tween(1400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "constellationScale",
        )
        value
    }

    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val hairline = RecallThemeTokens.extendedColors.hairlineBorder
    val onSurface = MaterialTheme.colorScheme.onSurface
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = onSurface,
    )

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, hairline),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                primary.copy(alpha = 0.14f),
                                surfaceColor,
                            ),
                        ),
                    )
                    .onSizeChanged { viewport = it }
                    .pointerInput(hubs, viewport) {
                        detectTransformGestures { _, pan, z, _ ->
                            zoom = (zoom * z).coerceIn(0.75f, 3.0f)
                            panX += pan.x
                            panY += pan.y
                        }
                    }
                    .pointerInput(hubs, zoom, panX, panY, viewport) {
                        detectTapGestures(
                            onDoubleTap = {
                                zoom = 1f
                                panX = 0f
                                panY = 0f
                            },
                            onTap = { tap ->
                                val hit = ConstellationLayoutEngine.findTappedHub(
                                    tapX = tap.x,
                                    tapY = tap.y,
                                    nodes = hubs,
                                    panX = panX,
                                    panY = panY,
                                    zoom = zoom,
                                    viewportSize = viewport,
                                )
                                if (hit != null) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedClusterId = hit.cluster.id
                                }
                            },
                        )
                    }
                    .semantics {
                        contentDescription =
                            "Interactive Connected Memories Constellation showing ${hubs.size} clusters. " +
                            "Use Cards view for individual screen-reader navigation."
                    },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawConstellationGraph(
                        hubs = hubs,
                        selectedId = activeCluster?.id,
                        viewport = ConstellationGraphViewport(
                            pulseScale = pulseRadius,
                            zoom = zoom,
                            panX = panX,
                            panY = panY,
                        ),
                        style = ConstellationGraphStyle(
                            primary = primary,
                            tertiary = tertiary,
                            hairline = hairline,
                            surfaceColor = surfaceColor,
                            textMeasurer = textMeasurer,
                            labelStyle = labelStyle,
                        ),
                    )
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(RecallSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = surfaceColor.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, hairline),
                    ) {
                        Text(
                            text = "${hubs.size} clusters • pinch / tap node",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(RecallSpacing.xs))
                    IconButton(
                        onClick = {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.CenterFocusStrong,
                            contentDescription = "Reset graph view",
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = activeCluster != null,
            enter = fadeIn(tween(200)) + expandVertically(),
            exit = fadeOut(tween(150)) + shrinkVertically(),
        ) {
            activeCluster?.let { cluster ->
                SelectedConstellationInspector(
                    cluster = cluster,
                    isSuggested = cluster.id in suggestedIds,
                    onOpenScreenshot = onOpenScreenshot,
                    onAccept = { onAccept(cluster.id) },
                    onReject = { onReject(cluster.id) },
                )
            }
        }
    }
}

private data class ConstellationGraphViewport(val pulseScale: Float, val zoom: Float, val panX: Float, val panY: Float)

private data class ConstellationGraphStyle(
    val primary: Color,
    val tertiary: Color,
    val hairline: Color,
    val surfaceColor: Color,
    val textMeasurer: TextMeasurer,
    val labelStyle: TextStyle,
)

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawConstellationGraph(
    hubs: List<ConstellationHubNode>,
    selectedId: String?,
    viewport: ConstellationGraphViewport,
    style: ConstellationGraphStyle,
) {
    val zoom = viewport.zoom
    val panX = viewport.panX
    val panY = viewport.panY
    val cx = size.width / 2f
    val cy = size.height / 2f
    fun map(x: Float, y: Float): Offset = Offset(
        x = (x - cx) * zoom + cx + panX,
        y = (y - cy) * zoom + cy + panY,
    )

    listOf(0.22f, 0.42f).forEach { factor ->
        drawCircle(
            color = style.hairline.copy(alpha = 0.45f),
            radius = min(size.width, size.height) * factor * zoom,
            center = Offset(cx + panX, cy + panY),
            style = Stroke(width = 1.dp.toPx()),
        )
    }

    hubs.forEach { hub ->
        val hubPos = map(hub.x, hub.y)
        val isSelected = hub.cluster.id == selectedId
        val accent = if (hub.isSuggested) style.tertiary else style.primary
        val strokeAlpha = (0.35f + hub.cluster.confidence * 0.55f).coerceIn(0.35f, 0.9f)

        hub.satellites.forEach { sat ->
            val satPos = map(sat.x, sat.y)
            drawLine(
                color = accent.copy(alpha = if (isSelected) strokeAlpha else 0.25f),
                start = hubPos,
                end = satPos,
                strokeWidth = if (isSelected) 1.8.dp.toPx() else 1.dp.toPx(),
                pathEffect = if (hub.isSuggested) PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) else null,
            )
            drawCircle(
                color = style.surfaceColor,
                radius = 5.5.dp.toPx(),
                center = satPos,
            )
            drawCircle(
                color = accent.copy(alpha = if (isSelected) 0.95f else 0.55f),
                radius = 4.dp.toPx(),
                center = satPos,
            )
        }

        val scaledRadius = (hub.radiusPx * zoom).coerceIn(18f, 54f)
        if (isSelected) {
            drawCircle(
                color = accent.copy(alpha = 0.20f),
                radius = scaledRadius * viewport.pulseScale,
                center = hubPos,
            )
        }
        drawCircle(
            color = style.surfaceColor,
            radius = scaledRadius,
            center = hubPos,
        )
        drawCircle(
            color = accent.copy(alpha = if (isSelected) 1f else 0.6f),
            radius = scaledRadius,
            center = hubPos,
            style = Stroke(width = if (isSelected) 2.5.dp.toPx() else 1.5.dp.toPx()),
        )

        val label = hub.cluster.title.take(18)
        val measured = style.textMeasurer.measure(text = label, style = style.labelStyle)
        val textTopLeft = Offset(
            x = (hubPos.x - measured.size.width / 2f).coerceIn(
                8f,
                (size.width - measured.size.width - 8f).coerceAtLeast(8f),
            ),
            y = (hubPos.y + scaledRadius + 6.dp.toPx()).coerceIn(
                8f,
                (size.height - measured.size.height - 8f).coerceAtLeast(8f),
            ),
        )
        drawText(measured, topLeft = textTopLeft)
    }
}

@Composable
private fun SelectedConstellationInspector(
    cluster: MemoryCluster,
    isSuggested: Boolean,
    onOpenScreenshot: (String) -> Unit,
    onAccept: () -> Unit,
    onReject: () -> Unit,
) {
    val pct = (cluster.confidence * 100f).toInt().coerceIn(0, 100)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(RecallSpacing.md),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = cluster.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${cluster.clusterType} • ${cluster.screenshotIds.size} captures • " +
                            "$pct% link strength",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isSuggested) {
                    Row(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.xs)) {
                        Button(
                            onClick = onAccept,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save")
                        }
                        OutlinedButton(
                            onClick = onReject,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Reject memory",
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                items(cluster.screenshotIds, key = { it }) { sid ->
                    val previewSummary = ScreenshotSummary(
                        id = sid,
                        thumbnailPath = cluster.memberThumbnails[sid],
                        sourceUri = null,
                        mediaStatus = MediaStatus.AVAILABLE,
                        indexingStatus = IndexingStatus.INDEXED,
                        capturedAtMs = cluster.endMs,
                        contentDateMs = null,
                        isFavorite = false,
                        isSensitive = false,
                        isDemo = false,
                        categories = emptyList(),
                    )
                    ScreenshotThumbnailBox(
                        screenshot = previewSummary,
                        modifier = Modifier
                            .size(width = 64.dp, height = 82.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable(role = Role.Button) { onOpenScreenshot(sid) },
                    )
                }
            }
        }
    }
}
