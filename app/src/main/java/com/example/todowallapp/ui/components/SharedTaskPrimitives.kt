package com.example.todowallapp.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import kotlinx.coroutines.delay
import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
import kotlin.math.ceil
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal val MonthDayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")
private val SmallBadgeShape: RoundedCornerShape = RoundedCornerShape(WallShapes.SmallCornerRadius.dp)

/** Ease-in-out used by the focus glow as it fades in and out. */
internal val FocusGlowEasing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

/** How many translucent rings make up the glow, and how far out from the item it reaches. */
private const val FOCUS_GLOW_RINGS = 8
private val FocusGlowSpread = 14.dp

/**
 * A number that eases to each new target like animateFloatAsState (same tween, same restart from
 * the current value), but costs nothing until the target first changes: no Animatable, channel
 * or coroutine per row at rest. Read [value] inside a draw or graphicsLayer lambda so an
 * animating row does not recompose every frame. Call [setTarget] from a SideEffect.
 */
@Stable
internal class FloatEase(
    initial: Float,
    private val durationMillis: Int = WallAnimations.MEDIUM,
    private val easing: Easing = FastOutSlowInEasing
) {
    private var from = initial
    var target = initial
        private set
    private var progress by mutableFloatStateOf(1f)
    private var job: Job? = null

    /** False from the moment the target changes until the ease has finished. */
    var settled by mutableStateOf(true)
        private set

    val value: Float
        get() {
            val p = progress
            return if (p >= 1f) target else from + (target - from) * p
        }

    /**
     * Whether a render layer is needed to show this ease, given the target the caller is about to
     * set and the [resting] value that needs no layer. [target] still holds the previous target
     * during that composition, so a layer is kept for the first frame of an ease back to rest.
     * Reads [settled] first so the caller recomposes when the ease ends.
     */
    fun needsLayer(newTarget: Float, resting: Float): Boolean =
        !settled || newTarget != resting || target != resting

    fun setTarget(newTarget: Float, scope: CoroutineScope) {
        if (newTarget == target) return
        from = value
        target = newTarget
        progress = 0f
        settled = false
        job?.cancel()
        job = scope.launch {
            animate(0f, 1f, animationSpec = tween(durationMillis, easing = easing)) { v, _ -> progress = v }
            settled = true
        }
    }
}

/** [FloatEase] for colours. It blends in Oklab, the space animateColorAsState uses. */
@Stable
internal class ColorEase(
    initial: Color,
    private val durationMillis: Int = WallAnimations.MEDIUM,
    private val easing: Easing = FastOutSlowInEasing
) {
    private var from = initial
    var target = initial
        private set
    private var progress by mutableFloatStateOf(1f)
    private var job: Job? = null

    var settled by mutableStateOf(true)
        private set

    val value: Color
        get() {
            val p = progress
            return if (p >= 1f) target else lerp(from, target, p)
        }

    fun setTarget(newTarget: Color, scope: CoroutineScope) {
        if (newTarget == target) return
        from = value
        target = newTarget
        progress = 0f
        settled = false
        job?.cancel()
        job = scope.launch {
            animate(0f, 1f, animationSpec = tween(durationMillis, easing = easing)) { v, _ -> progress = v }
            settled = true
        }
    }
}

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
@Composable
internal fun Modifier.wallFocusGlow(
    focused: Boolean,
    cornerRadius: Dp,
    spread: Dp = FocusGlowSpread,
    outerClip: GlowOuterClip? = null
): Modifier {
    val colors = LocalWallColors.current
    val scope = rememberCoroutineScope()
    val target = if (focused) 1f else 0f
    val ease = remember { FloatEase(target, WallAnimations.MEDIUM, FocusGlowEasing) }
    SideEffect { ease.setTarget(target, scope) }
    return wallFocusGlowFrom(
        ease = ease,
        glowColor = colors.accentPrimary,
        peakAlpha = glowPeakAlpha(colors.isDark),
        cornerRadius = cornerRadius,
        spread = spread,
        ownLayer = ease.needsLayer(target, 0f),
        outerClip = outerClip
    )
}

// Dark theme reads well at 0.26. On the light page a faint halo vanished from 6 feet, so the
// light theme runs the deep coral (B83E25) much stronger (design decision 2: focus must be
// unambiguous from across the room). Callers add a 2 dp coral edge on the item itself.
internal fun glowPeakAlpha(isDark: Boolean): Float = if (isDark) 0.26f else 0.45f

/**
 * The glow drawn from an [ease] the caller owns. The ease is read only while drawing. While the
 * glow is showing or fading ([ownLayer]) it gets its own render layer, so its redraw does not
 * re-record the folder column that holds the item.
 */
internal fun Modifier.wallFocusGlowFrom(
    ease: FloatEase,
    glowColor: Color,
    peakAlpha: Float,
    cornerRadius: Dp,
    spread: Dp = FocusGlowSpread,
    ownLayer: Boolean,
    outerClip: GlowOuterClip? = null
): Modifier = this
    .then(if (ownLayer) Modifier.graphicsLayer { } else Modifier)
    .drawWithCache {
        val spreadPx = spread.toPx()
        val ringWidth = spreadPx / FOCUS_GLOW_RINGS
        val baseRadius = cornerRadius.toPx()
        val ringStroke = Stroke(width = ringWidth)
        val outerClipPath = outerClip?.let {
            Path().apply {
                addRoundRect(
                    RoundRect(
                        left = -it.left.toPx(),
                        top = -it.top.toPx(),
                        right = size.width + it.right.toPx(),
                        bottom = size.height + GlowClipBottomReach,
                        cornerRadius = CornerRadius(it.cornerRadius.toPx())
                    )
                )
            }
        }
        onDrawBehind {
            val progress = ease.value
            if (progress <= 0f) return@onDrawBehind
            if (outerClipPath != null) {
                clipPath(outerClipPath) { drawGlowRings(progress, glowColor, peakAlpha, baseRadius, ringWidth, ringStroke) }
            } else {
                drawGlowRings(progress, glowColor, peakAlpha, baseRadius, ringWidth, ringStroke)
            }
        }
    }

/**
 * A rounded box a glow may not draw outside, for an item inside a clipped card (a folder header
 * inside its folder). [left], [top] and [right] are how far the box reaches past the item. It
 * has no bottom edge.
 */
internal class GlowOuterClip(val left: Dp, val top: Dp, val right: Dp, val cornerRadius: Dp)

private const val GlowClipBottomReach = 4000f

private fun DrawScope.drawGlowRings(
    progress: Float,
    glowColor: Color,
    peakAlpha: Float,
    baseRadius: Float,
    ringWidth: Float,
    ringStroke: Stroke
) {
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

/**
 * The platform ripple, clipped to [shape] while a touch, focus or hover layer is showing. A ripple
 * is bounded to a square box, so a rounded item needs the clip, but only while the ripple runs:
 * the rest of the time the item is drawn with no clip. It stays clipped a little after release,
 * for the ripple's fade-out. Pass it as `indication` with a null interactionSource, so the
 * clickable still builds it lazily on the first touch.
 */
@Composable
internal fun rememberRoundedRipple(shape: Shape): Indication {
    val base = LocalIndication.current
    return remember(base, shape) {
        if (base is IndicationNodeFactory) RoundedRippleIndication(base, shape) else base
    }
}

private class RoundedRippleIndication(
    private val base: IndicationNodeFactory,
    private val shape: Shape
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        RoundedRippleNode(base.create(interactionSource), interactionSource, shape)

    override fun equals(other: Any?): Boolean =
        other is RoundedRippleIndication && other.base == base && other.shape == shape

    override fun hashCode(): Int = 31 * base.hashCode() + shape.hashCode()
}

// Delegates to the ripple node. This node sits ahead of it in the draw chain, so while it is
// active the ripple and the card content under it are drawn inside the clip.
private class RoundedRippleNode(
    rippleNode: DelegatableNode,
    private val interactionSource: InteractionSource,
    private val shape: Shape
) : DelegatingNode(), DrawModifierNode {
    private var held = 0
    private var clipping = false
    private var fadeJob: Job? = null

    init {
        delegate(rippleNode)
    }

    override fun onAttach() {
        coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press, is FocusInteraction.Focus, is HoverInteraction.Enter -> {
                        held++
                        fadeJob?.cancel()
                        setClipping(true)
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel,
                    is FocusInteraction.Unfocus, is HoverInteraction.Exit -> {
                        held = (held - 1).coerceAtLeast(0)
                        if (held == 0) {
                            fadeJob?.cancel()
                            fadeJob = launch {
                                delay(RIPPLE_FADE_MS)
                                setClipping(false)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun setClipping(value: Boolean) {
        if (clipping == value) return
        clipping = value
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        if (!clipping) {
            drawContent()
            return
        }
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = when (outline) {
            is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
            is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
            is Outline.Generic -> outline.path
        }
        clipPath(path) { this@draw.drawContent() }
    }
}

private const val RIPPLE_FADE_MS = 600L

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
    checkmarkAlpha: () -> Float = ConstantOne,
    checkmarkLayer: Boolean = true,
    ringSize: Dp = 36.dp,
    innerSize: Dp = 28.dp,
    checkmarkSize: Dp = 20.dp
) {
    val colors = LocalWallColors.current
    val strokeWidth = 2.5.dp
    val targetProgress = subtaskProgress?.fraction?.coerceIn(0f, 1f) ?: 0f
    // Completion stays calm: a muted neutral fill, never the accent and never green.
    val fillTarget = if (isCompleted) colors.borderColor else Color.Transparent
    val scope = rememberCoroutineScope()
    val progressEase = remember { FloatEase(targetProgress) }
    val fillEase = remember { ColorEase(fillTarget) }
    SideEffect {
        progressEase.setTarget(targetProgress, scope)
        fillEase.setTarget(fillTarget, scope)
    }
    val checkboxBorderWidth = if (isSelected) 2.dp else 1.5.dp
    val checkboxBorderColor = when {
        isAmbientMode && isSelected -> colors.ambientText.copy(alpha = 0.85f)
        isAmbientMode -> colors.ambientText.copy(alpha = 0.65f)
        isCompleted -> colors.borderColor
        isSelected -> colors.accentPrimary
        // Coral belongs to the focused row only; other rings are a plain neutral.
        else -> colors.textMuted
    }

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
                            val animatedProgress = progressEase.value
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

        // The fill and ring are drawn as circles, so no rounded clip layer is needed.
        Box(
            modifier = Modifier
                .size(innerSize)
                .drawWithCache {
                    val ringStrokePx = min(ceil(checkboxBorderWidth.toPx()), ceil(size.minDimension / 2f))
                    val ringStroke = Stroke(width = ringStrokePx)
                    val outerRadius = size.minDimension / 2f
                    onDrawWithContent {
                        val fill = fillEase.value
                        if (fill.alpha > 0f) drawCircle(color = fill, radius = outerRadius)
                        drawContent()
                        drawCircle(
                            color = checkboxBorderColor,
                            radius = outerRadius - ringStrokePx / 2f,
                            style = ringStroke
                        )
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (isCompleted) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Task completed",
                    tint = colors.textSecondary,
                    modifier = Modifier
                        .size(checkmarkSize)
                        .then(
                            if (checkmarkLayer) {
                                Modifier.graphicsLayer {
                                    alpha = checkmarkAlpha()
                                    compositingStrategy = CompositingStrategy.ModulateAlpha
                                }
                            } else Modifier
                        )
                )
            }
        }
    }
}

private val ConstantOne: () -> Float = { 1f }

@Composable
internal fun DueDateBadge(
    dueDate: LocalDate,
    isAmbientMode: Boolean,
    today: LocalDate = LocalDate.now()
) {
    val colors = LocalWallColors.current
    val isOverdue = dueDate.isBefore(today)

    val displayText = remember(dueDate, today) {
        val daysUntilDue = ChronoUnit.DAYS.between(today, dueDate)
        when {
            daysUntilDue < 0 -> "${-daysUntilDue}d overdue"
            daysUntilDue == 0L -> "Today"
            daysUntilDue == 1L -> "Tomorrow"
            daysUntilDue <= 7 -> "${daysUntilDue}d"
            else -> dueDate.format(MonthDayFormatter)
        }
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
