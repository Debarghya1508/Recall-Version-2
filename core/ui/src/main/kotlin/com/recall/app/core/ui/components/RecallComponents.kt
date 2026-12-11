package com.recall.app.core.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecallTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onNavigateBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    CenterAlignedTopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = {
            if (onNavigateBack != null) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Navigate back",
                    )
                }
            }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
        ),
        modifier = modifier,
    )
}

private val animatedSearchHints = listOf(
    "UPI payment of 500 rupees",
    "Flight PNR or train ticket",
    "Wi-Fi password or QR code",
    "AI internship deadline",
    "Blue jacket saved photo",
)

@Composable
fun RecallSearchPill(placeholder: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val reducedMotion = RecallThemeTokens.isReducedMotion
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) 0.985f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "searchPillScale",
    )
    var hintIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(reducedMotion) {
        if (!reducedMotion) {
            while (true) {
                delay(3_200L)
                hintIndex = (hintIndex + 1) % (animatedSearchHints.size + 1)
            }
        }
    }
    val shownText = if (hintIndex == 0 || reducedMotion) {
        placeholder
    } else {
        "Try \"${animatedSearchHints[hintIndex - 1]}\""
    }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.horizontalGradient(
                colors = listOf(
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                    RecallThemeTokens.extendedColors.hairlineBorder,
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.40f),
                ),
            ),
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(26.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = placeholder },
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = RecallSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(RecallSpacing.md))
            AnimatedContent(
                targetState = shownText,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    } else {
                        (fadeIn(tween(260)) + slideInVertically { it / 2 })
                            .togetherWith(fadeOut(tween(180)) + slideOutVertically { -it / 2 })
                    }
                },
                label = "searchHintMarquee",
                modifier = Modifier.weight(1f),
            ) { labelText ->
                Text(
                    text = labelText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(RecallSpacing.sm))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            ) {
                Text(
                    text = "AI",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

/**
 * Animated circular Canvas ring displaying offline indexing or memory readiness coverage.
 */
@Composable
fun MemoryCoverageRing(
    progress: Float,
    centerLabel: String,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    strokeWidth: Dp = 6.dp,
) {
    val reducedMotion = RecallThemeTokens.isReducedMotion
    val clamped = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = if (reducedMotion) tween(0) else tween(700, easing = FastOutSlowInEasing),
        label = "memoryCoverageArc",
    )
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val trackColor = RecallThemeTokens.extendedColors.hairlineBorder

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            if (animatedProgress > 0f) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(primary, tertiary, primary)),
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
        Text(
            text = centerLabel,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Animated ambient status dot honoring reduced-motion accessibility settings.
 */
@Composable
fun PulseDotIndicator(color: Color, modifier: Modifier = Modifier, dotSize: Dp = 8.dp) {
    val reducedMotion = RecallThemeTokens.isReducedMotion
    val scale = if (reducedMotion) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "pulseDot")
        val animated by transition.animateFloat(
            initialValue = 0.85f,
            targetValue = 1.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "pulseDotScale",
        )
        animated
    }
    Box(
        modifier = modifier
            .size(dotSize)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
fun RecallEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(RecallSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(64.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(RecallSpacing.lg))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(RecallSpacing.sm))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (primaryActionLabel != null && onPrimaryAction != null) {
            Spacer(modifier = Modifier.height(RecallSpacing.xl))
            Button(
                onClick = onPrimaryAction,
                modifier = Modifier.height(48.dp),
            ) {
                Text(primaryActionLabel)
            }
        }
        if (secondaryActionLabel != null && onSecondaryAction != null) {
            Spacer(modifier = Modifier.height(RecallSpacing.sm))
            OutlinedButton(
                onClick = onSecondaryAction,
                modifier = Modifier.height(48.dp),
            ) {
                Text(secondaryActionLabel)
            }
        }
    }
}

@Composable
fun ConfidenceBadge(confidence: ConfidenceLevel, modifier: Modifier = Modifier) {
    val extended = RecallThemeTokens.extendedColors
    val badge = when (confidence) {
        ConfidenceLevel.HIGH -> BadgeStyle(
            label = "Verified pattern",
            icon = Icons.Default.CheckCircle,
            container = extended.successContainer,
            content = extended.success,
        )
        ConfidenceLevel.MEDIUM -> BadgeStyle(
            label = "Likely match",
            icon = Icons.Default.CheckCircle,
            container = MaterialTheme.colorScheme.primaryContainer,
            content = MaterialTheme.colorScheme.primary,
        )
        ConfidenceLevel.LOW -> BadgeStyle(
            label = "Suggested — check value",
            icon = Icons.Default.Warning,
            container = extended.warningContainer,
            content = extended.warning,
        )
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = badge.container,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = badge.icon,
                contentDescription = null,
                tint = badge.content,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = badge.label,
                style = MaterialTheme.typography.labelMedium,
                color = badge.content,
            )
        }
    }
}

@Composable
fun ScreenshotThumbnailBox(screenshot: ScreenshotSummary, modifier: Modifier = Modifier) {
    Box(modifier = modifier) {
        if (screenshot.isSensitive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Sensitive screenshot masked",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Sensitive",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            AsyncImage(
                model = screenshot.thumbnailPath ?: screenshot.sourceUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScreenshotGridCard(
    screenshot: ScreenshotSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    isSelected: Boolean = false,
) {
    val reducedMotion = RecallThemeTokens.isReducedMotion
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            isSelected -> 0.96f
            isPressed && !reducedMotion -> 0.975f
            else -> 1f
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "gridCardScale",
    )

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                RecallThemeTokens.extendedColors.hairlineBorder
            },
        ),
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(MaterialTheme.shapes.medium)
            .let { base ->
                if (onLongClick != null) {
                    base.combinedClickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick,
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onLongClick()
                        },
                    )
                } else {
                    base.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick,
                    )
                }
            }
            .semantics {
                contentDescription = if (screenshot.isSensitive) {
                    "Sensitive screenshot preview hidden"
                } else {
                    "Screenshot ${screenshot.id}"
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f),
        ) {
            ScreenshotThumbnailBox(screenshot = screenshot, modifier = Modifier.fillMaxSize())
            ScreenshotGridBadges(screenshot = screenshot, isSelected = isSelected)
        }
    }
}

@Composable
private fun ScreenshotGridBadges(screenshot: ScreenshotSummary, isSelected: Boolean) {
    val hasBadge = screenshot.isFavorite || screenshot.isVaulted || isSelected
    Box(modifier = Modifier.fillMaxSize()) {
        if (!screenshot.isSensitive && hasBadge) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f)),
                        ),
                    ),
            )
        }
        if (isSelected) {
            GridCornerBadge(
                icon = Icons.Default.CheckCircle,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.onPrimary,
                containerColor = MaterialTheme.colorScheme.primary,
                iconSize = 16.dp,
                modifier = Modifier.align(Alignment.TopStart),
            )
        }
        if (screenshot.isVaulted) {
            GridCornerBadge(
                icon = Icons.Default.Lock,
                contentDescription = "AES-GCM Vaulted",
                tint = MaterialTheme.colorScheme.primary,
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                iconSize = 14.dp,
                modifier = Modifier.align(Alignment.BottomStart),
            )
        }
        if (screenshot.isFavorite) {
            GridCornerBadge(
                icon = Icons.Default.Star,
                contentDescription = "Favorite",
                tint = RecallThemeTokens.extendedColors.warning,
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                iconSize = 16.dp,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
    }
}

@Composable
private fun GridCornerBadge(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    containerColor: Color,
    iconSize: Dp,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        modifier = modifier.padding(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier
                .padding(4.dp)
                .size(iconSize),
        )
    }
}

private data class BadgeStyle(
    val label: String,
    val icon: ImageVector,
    val container: androidx.compose.ui.graphics.Color,
    val content: androidx.compose.ui.graphics.Color,
)
