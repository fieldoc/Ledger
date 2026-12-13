package com.example.todowallapp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.ui.screens.SubtaskProgress
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.WallAnimations
import com.example.todowallapp.ui.theme.WallShapes
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal val MonthDayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")
private val SmallBadgeShape: RoundedCornerShape = RoundedCornerShape(WallShapes.SmallCornerRadius.dp)

/** Ease-in-out used by the focus glow as it fades in and out. */
internal val FocusGlowEasing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

/** How many translucent rings make up the glow, and how far out from the item it reaches. */
private const val FOCUS_GLOW_RINGS = 8
private val FocusGlowSpread = 14.dp

/**
 * The encoder focus glow (design decision 2): a soft coral halo behind the focused item, like
 * light from behind it, not a border. Used by task cards, folder headers and header buttons.
 *
 * It is drawn as stacked translucent rounded rings outside the item's bounds, fading outward.
 * Modifier.shadow colours, Paint.setShadowLayer on shapes and BlurMaskFilter all need API 28 or
 * software rendering, and the wall tablet runs API 23 with hardware acceleration, so none of
 * them would show coral there. Eight rings on one focused item is cheap enough for that tablet.
 *
 * Put it before any clip or background in the chain, so the rings are not clipped away.
 * [cornerRadius] is the item's own corner radius, so the halo follows its shape.
 */
internal fun Modifier.wallFocusGlow(
    focused: Boolean,
    cornerRadius: Dp,
    spread: Dp = FocusGlowSpread
): Modifier = composed {
    val colors = LocalWallColors.current
    val progress by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM, easing = FocusGlowEasing),
        label = "focusGlow"
    )
    // Dark theme reads well at 0.26. On the light page a faint halo vanished from 6 feet, so the
    // light theme runs the deep coral (B83E25) much stronger (design decision 2: focus must be
    // unambiguous from across the room). Callers add a 2 dp coral edge on the item itself.
    val peakAlpha = if (colors.isDark) 0.26f else 0.45f
    val glowColor = colors.accentPrimary
    drawBehind {
        if (progress <= 0f) return@drawBehind
        val spreadPx = spread.toPx()
        val ringWidth = spreadPx / FOCUS_GLOW_RINGS
        val baseRadius = cornerRadius.toPx()
        val ringStroke = Stroke(width = ringWidth)
        for (ring in 0 until FOCUS_GLOW_RINGS) {
            val outset = ringWidth * (ring + 0.5f)
            val falloff = 1f - ring.toFloat() / FOCUS_GLOW_RINGS
            val radius = baseRadius + outset
            drawRoundRect(
                color = glowColor.copy(alpha = peakAlpha * progress * falloff * falloff),
                topLeft = Offset(-outset, -outset),
                size = Size(size.width + outset * 2f, size.height + outset * 2f),
                cornerRadius = CornerRadius(radius, radius),
                style = ringStroke
            )
        }
    }
}

/**
 * Focus treatment for a header pill (the Tasks/Calendar switcher, the calendar view switcher):
 * the same coral glow and 2 dp coral edge a focused task card gets. Used on both pages so focus
 * looks identical. Put it first in the pill's modifier chain. It adds no layout space.
 */
@Composable
internal fun Modifier.wallPillFocus(focused: Boolean): Modifier {
    val accent = LocalWallColors.current.accentPrimary
    return this
        .wallFocusGlow(focused = focused, cornerRadius = WallPillFocusRadius)
        .then(
            if (focused) {
                Modifier.border(2.dp, accent, RoundedCornerShape(WallPillFocusRadius))
            } else Modifier
        )
}

private val WallPillFocusRadius = 24.dp

@Composable
internal fun AnimatedTaskCompletion(
    task: Task,
    modifier: Modifier = Modifier,
    content: @Composable (checkmarkAlpha: Float, contentAlpha: Float) -> Unit
) {
    val checkmarkAlpha by animateFloatAsState(
        targetValue = if (task.isCompleted) 1f else 0f,
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM),
        label = "checkmarkAlpha"
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (task.isCompleted) 0.5f else 1f,
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM),
        label = "contentAlpha"
    )

    Box(modifier = modifier) {
        content(checkmarkAlpha, contentAlpha)
    }
}

@Composable
internal fun TaskStatusIndicator(
    isCompleted: Boolean,
    isAmbientMode: Boolean,
    isSelected: Boolean,
    subtaskProgress: SubtaskProgress?,
    checkmarkAlpha: Float = 1f,
    ringSize: Dp = 36.dp,
    innerSize: Dp = 28.dp,
    checkmarkSize: Dp = 20.dp
) {
    val colors = LocalWallColors.current
    val strokeWidth = 2.5.dp
    val targetProgress = subtaskProgress?.fraction?.coerceIn(0f, 1f) ?: 0f
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM),
        label = "subtaskProgressArc"
    )
    val checkboxFillColor by animateColorAsState(
        // Completion stays calm: a muted neutral fill, never the accent and never green.
        targetValue = if (isCompleted) colors.borderColor else Color.Transparent,
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM),
        label = "checkboxFill"
    )

    Box(
        modifier = Modifier.size(ringSize),
        contentAlignment = Alignment.Center
    ) {
        if (!isAmbientMode && !isCompleted && subtaskProgress?.hasSubtasks == true) {
            Box(
                modifier = Modifier
                    .size(ringSize)
                    .drawWithCache {
                        val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
                        onDrawBehind {
                            drawArc(
                                color = colors.borderColor,
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = stroke
                            )
                            if (animatedProgress > 0f) {
                                drawArc(
                                    color = if (isSelected) {
                                        colors.accentPrimary.copy(alpha = 0.55f)
                                    } else {
                                        colors.textSecondary.copy(alpha = 0.7f)
                                    },
                                    startAngle = -90f,
                                    sweepAngle = 360f * animatedProgress,
                                    useCenter = false,
                                    style = stroke
                                )
                            }
                        }
                    }
            )
        }

        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(CircleShape)
                .background(checkboxFillColor)
                .border(
                    width = if (isSelected) 2.dp else 1.5.dp,
                    color = when {
                        isAmbientMode && isSelected -> colors.ambientText.copy(alpha = 0.85f)
                        isAmbientMode -> colors.ambientText.copy(alpha = 0.65f)
                        isCompleted -> colors.borderColor
                        isSelected -> colors.accentPrimary
                        // Coral belongs to the focused row only; other rings are a plain neutral.
                        else -> colors.textMuted
                    },
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isCompleted) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Task completed",
                    tint = colors.textSecondary,
                    modifier = Modifier
                        .size(checkmarkSize)
                        .alpha(checkmarkAlpha)
                )
            }
        }
    }
}

@Composable
internal fun DueDateBadge(
    dueDate: LocalDate,
    isAmbientMode: Boolean,
    today: LocalDate = LocalDate.now()
) {
    val colors = LocalWallColors.current
    val daysUntilDue = ChronoUnit.DAYS.between(today, dueDate)
    val isOverdue = daysUntilDue < 0

    val displayText = when {
        daysUntilDue < 0 -> "${-daysUntilDue}d overdue"
        daysUntilDue == 0L -> "Today"
        daysUntilDue == 1L -> "Tomorrow"
        daysUntilDue <= 7 -> "${daysUntilDue}d"
        else -> dueDate.format(MonthDayFormatter)
    }

    val textColor = when {
        isAmbientMode -> colors.ambientText.copy(alpha = 0.85f)
        isOverdue -> colors.urgencyOverdue
        else -> colors.textSecondary.copy(alpha = 0.92f)
    }

    if (isOverdue) {
        Box(
            modifier = Modifier
                .border(
                    1.dp,
                    colors.urgencyOverdue,
                    SmallBadgeShape
                )
                .background(
                    colors.urgencyOverdueSubtle,
                    shape = SmallBadgeShape
                )
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(
                text = displayText,
                style = MaterialTheme.typography.labelSmall,
                color = textColor
            )
        }
    } else {
        Text(
            text = displayText,
            style = MaterialTheme.typography.labelMedium,
            color = textColor
        )
    }
}
