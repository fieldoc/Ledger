package com.example.todowallapp.ui.components

import androidx.compose.ui.graphics.drawscope.clipRect
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.urgencyColor

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.MockData
import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.data.model.TaskUrgency
import com.example.todowallapp.ui.screens.SubtaskProgress
import com.example.todowallapp.ui.theme.LedgerTheme
import com.example.todowallapp.ui.theme.WallAnimations
import com.example.todowallapp.ui.theme.WallShapes
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

private val BadgeTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val CardShape = RoundedCornerShape(WallShapes.CardCornerRadius.dp)
private val EmptyScheduledIds: Set<String> = emptySet()
private const val PROMOTE_THRESHOLD = 0.4375f

@Composable
fun TaskItem(
    task: Task,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    isChild: Boolean = false,
    isAmbientMode: Boolean = false,
    scheduledTaskIds: Set<String> = EmptyScheduledIds,
    scheduledStartTime: LocalDateTime? = null,
    subtaskProgress: SubtaskProgress? = null,
    isExpanded: Boolean = false,
    holdProgressFraction: Float = 0f,
    listNameBadge: String? = null,
    /** True for an item in the Purchases list: shows its quantity, Wish and Ordered marks. */
    purchaseItem: Boolean = false,
    /** Quiet line for a task that purchases wait on, such as "2 things to buy". Null for none. */
    linkedPurchaseLabel: String? = null,
    today: LocalDate = LocalDate.now(),
    onClick: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onScheduleTask: (() -> Unit)? = null,
    onOpenScheduledSlot: (() -> Unit)? = null
) {
    // `today` is a key, so the colour is worked out again when the date changes overnight.
    val urgency = remember(task.id, task.dueDate, task.isCompleted, today) {
        task.getUrgencyLevel(today)
    }
    // Keeps the encoder-focused task on screen, including inside a tall open folder.
    val focusFollowModifier = rememberFocusFollowModifier(isFocused = isSelected)

    Box(modifier = modifier.then(focusFollowModifier)) {
        TaskItemContent(
            task = task,
            urgency = urgency,
            isSelected = isSelected,
            isChild = isChild,
            isAmbientMode = isAmbientMode,
            isScheduled = task.id in scheduledTaskIds,
            scheduledStartTime = scheduledStartTime,
            subtaskProgress = subtaskProgress,
            isExpanded = isExpanded,
            holdProgressFraction = holdProgressFraction,
            listNameBadge = listNameBadge,
            purchaseItem = purchaseItem,
            linkedPurchaseLabel = linkedPurchaseLabel,
            today = today,
            onClick = onClick,
            onLongClick = onLongClick,
            onScheduleTask = onScheduleTask,
            onOpenScheduledSlot = onOpenScheduledSlot
        )
    }
}

/** Breathing room kept above and below a focused item when the list scrolls to reveal it. */
private val FocusFollowMargin = 24.dp

/**
 * Folders bloom open and shut on a spring that takes roughly this long to settle, which moves
 * the focused item after the first request. A second request after this delay catches that.
 */
private const val FOCUS_FOLLOW_SETTLE_MS = 450L

/**
 * Returns a modifier that scrolls the nearest scrolling parent just enough to show this item in
 * full, with a little margin, whenever [isFocused] turns true. If the item is already fully on
 * screen nothing moves, so the list stays still while the encoder walks through visible items.
 * The scroll uses the list's own bring-into-view animation, which settles without bouncing.
 */
private class ItemSizeHolder {
    // State, so the focus effect can wait for the first layout without asking for frames.
    var size: IntSize by mutableStateOf(IntSize.Zero)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberFocusFollowModifier(isFocused: Boolean): Modifier {
    val requester = remember { BringIntoViewRequester() }
    // Only the focused item ever reads the size, and only from its effect.
    val sizeHolder = remember { ItemSizeHolder() }

    // Only the focused item runs any effect or reads the window size.
    if (isFocused) {
        val density = LocalDensity.current
        // A rotation or size change re-runs the follow, so the focused item comes back into view.
        val windowSize = LocalWindowInfo.current.containerSize
        LaunchedEffect(windowSize) {
            val marginPx = with(density) { FocusFollowMargin.toPx() }
            // A freshly composed item has no size until its first layout pass.
            snapshotFlow { sizeHolder.size.height }.first { it > 0 }
            requester.bringIntoViewQuietly(sizeHolder.size.withVerticalMargin(marginPx))
            delay(FOCUS_FOLLOW_SETTLE_MS)
            requester.bringIntoViewQuietly(sizeHolder.size.withVerticalMargin(marginPx))
        }
    }

    return remember(requester) {
        Modifier
            .bringIntoViewRequester(requester)
            .onSizeChanged { sizeHolder.size = it }
    }
}

private fun IntSize.withVerticalMargin(marginPx: Float): Rect =
    Rect(0f, -marginPx, width.toFloat(), height + marginPx)

/**
 * A newer scroll (another focus move, or the folder-level scroll) interrupts this request by
 * cancelling it. That is expected, so swallow it unless this coroutine itself was cancelled.
 */
@OptIn(ExperimentalFoundationApi::class)
private suspend fun BringIntoViewRequester.bringIntoViewQuietly(rect: Rect) {
    try {
        bringIntoView(rect)
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
    }
}

/**
 * Every animated value on a row. Each one costs nothing until its target first changes, and is
 * read only in draw or graphicsLayer lambdas, so an animating row does not recompose per frame.
 */
@Stable
private class TaskRowEases(
    ambientAlpha: Float,
    cardBackground: Color,
    borderColor: Color,
    completedAlpha: Float,
    urgencyAlpha: Float,
    urgencyColor: Color,
    completion: Float,
    glow: Float
) {
    val ambientAlpha = FloatEase(ambientAlpha)
    val cardBackground = ColorEase(cardBackground)
    val borderColor = ColorEase(borderColor)
    val completedAlpha = FloatEase(completedAlpha)
    val urgencyAlpha = FloatEase(urgencyAlpha)
    val urgencyColor = ColorEase(urgencyColor)

    /** Content alpha from completion, 1 to 0.5. The checkmark alpha is (1 - this) * 2. */
    val completion = FloatEase(completion)
    val glow = FloatEase(glow, WallAnimations.MEDIUM, FocusGlowEasing)
}

@Stable
private class RippleState {
    var progress by mutableFloatStateOf(0f)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskItemContent(
    task: Task,
    urgency: TaskUrgency,
    isSelected: Boolean,
    isChild: Boolean = false,
    isAmbientMode: Boolean,
    isScheduled: Boolean,
    scheduledStartTime: LocalDateTime?,
    subtaskProgress: SubtaskProgress?,
    isExpanded: Boolean,
    holdProgressFraction: Float,
    listNameBadge: String?,
    purchaseItem: Boolean,
    linkedPurchaseLabel: String?,
    today: LocalDate,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onScheduleTask: (() -> Unit)? = null,
    onOpenScheduledSlot: (() -> Unit)? = null
) {
    val cardShape = CardShape
    val showUrgencyAccent = !task.isCompleted && urgency != TaskUrgency.NORMAL && !isAmbientMode
    val colors = LocalWallColors.current
    val urgencyAccentColor = if (urgency == TaskUrgency.COMPLETED || urgency == TaskUrgency.NORMAL) {
        Color.Transparent
    } else {
        colors.urgencyColor(urgency)
    }

    // A focused completed task is read in full: its title must be legible from across the room,
    // and a click there restores it, so it is not faded while it has focus.
    val focusedCompleted = task.isCompleted && isSelected && !isAmbientMode

    // --- Targets. The values ease to these in draw, not in composition. ---
    val ambientAlphaTarget = when {
        isAmbientMode && isSelected -> 0.9f
        isAmbientMode -> 0.42f
        else -> 1f
    }
    val cardBackgroundTarget = when {
        isAmbientMode -> Color.Transparent
        // The focused card keeps a subtle coral fill under its glow.
        // Light theme needs a firmer fill to read from across the room; dark is unchanged.
        isSelected -> lerp(colors.surfaceCard, colors.accentPrimary, if (colors.isDark) 0.06f else 0.10f)
        else -> Color.Transparent // borderline resting: transparent
    }
    // Focus is checked before completion, so a focused completed task still shows its edge.
    val borderColorTarget = when {
        isAmbientMode && isSelected -> colors.ambientText.copy(alpha = 0.55f)
        isSelected -> if (colors.isDark) colors.borderFocused else colors.accentPrimary
        task.isCompleted -> colors.dividerColor
        else -> colors.borderColor
    }
    // An unfocused completed task recedes but stays readable. Its content is already at the
    // completion fade (0.5). Dark theme fades the card further, to 0.35. In light theme that left
    // the title near 1.4:1 on the page, so the card is not faded again there: the title sits at
    // about 3.3:1 on F4EEEB.
    val completedAlphaTarget = if (task.isCompleted && !isAmbientMode && !isSelected) {
        if (colors.isDark) 0.35f else 1f
    } else 1f
    val urgencyAlphaTarget = if (showUrgencyAccent) 1f else 0f
    val completionTarget = if (task.isCompleted) 0.5f else 1f
    val glowTarget = if (isSelected && !isAmbientMode) 1f else 0f

    val scope = rememberCoroutineScope()
    val eases = remember {
        TaskRowEases(
            ambientAlpha = ambientAlphaTarget,
            cardBackground = cardBackgroundTarget,
            borderColor = borderColorTarget,
            completedAlpha = completedAlphaTarget,
            urgencyAlpha = urgencyAlphaTarget,
            urgencyColor = urgencyAccentColor,
            completion = completionTarget,
            glow = glowTarget
        )
    }
    SideEffect {
        eases.ambientAlpha.setTarget(ambientAlphaTarget, scope)
        eases.cardBackground.setTarget(cardBackgroundTarget, scope)
        eases.borderColor.setTarget(borderColorTarget, scope)
        eases.completedAlpha.setTarget(completedAlphaTarget, scope)
        eases.urgencyAlpha.setTarget(urgencyAlphaTarget, scope)
        eases.urgencyColor.setTarget(urgencyAccentColor, scope)
        eases.completion.setTarget(completionTarget, scope)
        eases.glow.setTarget(glowTarget, scope)
    }
    val checkmarkAlphaProvider = remember(eases) { { (1f - eases.completion.value) * 2f } }

    // A layer only exists while its alpha is, or is heading to or from, a value below 1. The old
    // target counts too: in the first composition after a target changes the ease has not been
    // told yet, and dropping the layer then would draw one frame at full strength.
    val completedLayer = eases.completedAlpha.needsLayer(completedAlphaTarget, 1f)
    val contentLayer = when {
        isAmbientMode -> true
        focusedCompleted -> false
        else -> eases.completion.needsLayer(completionTarget, 1f)
    }
    val glowLayer = eases.glow.needsLayer(glowTarget, 0f)
    // A completed row's checkmark is at full alpha at rest, so it needs its alpha layer only while
    // the completion ease runs.
    val checkmarkLayer = eases.completion.needsLayer(completionTarget, 0.5f)
    // While the card's own colours ease (focus, ambient dimming, urgency), a plain layer keeps
    // their redraws from re-recording the whole folder column. The glow layer covers it when it is
    // there. Nothing is composited differently, so it can come and go freely.
    val cardEaseLayer = !glowLayer && (
        !eases.cardBackground.settled || !eases.borderColor.settled ||
            !eases.urgencyAlpha.settled || !eases.urgencyColor.settled
        )
    val cardRipple = rememberRoundedRipple(cardShape)

    // --- Completion ripple ---
    val ripple = remember { RippleState() }
    if (task.isCompleted) {
        LaunchedEffect(Unit) {
            ripple.progress = 0f
            animate(0f, 1f, animationSpec = tween(WallAnimations.SHORT)) { v, _ -> ripple.progress = v }
        }
    }

    val connectingLineColor = remember(isChild, colors.textMuted) {
        if (isChild) colors.textMuted.copy(alpha = 0.3f) else Color.Transparent
    }
    val rimGlossColor = colors.rimGlossStrong
    val rippleStart = colors.accentPrimary
    val rippleEnd = colors.accentWarm
    // A clear 2 dp coral edge marks light-theme focus; dark keeps its 1 dp edge.
    val borderWidth = if (isSelected && !isAmbientMode && !colors.isDark) 2.dp else 1.dp

    // Purchases: a quantity after the title, and a quiet Wish / Ordered line. Wishes sit below
    // needs, so their title is a step dimmer. None of this uses coral or amber.
    val isWish = purchaseItem && !task.isCompleted && task.purchase.kind == PurchaseKind.WISH
    val purchaseStatusLine = if (purchaseItem && !task.isCompleted && !isAmbientMode) {
        listOfNotNull(
            "Wish".takeIf { isWish },
            "Ordered".takeIf { task.purchase.ordered }
        ).joinToString(" \u00B7 ").ifEmpty { null }
    } else null
    val quantityMuted = if (isAmbientMode) colors.ambientText.copy(alpha = 0.7f) else colors.textMuted
    val titleText = remember(task.title, task.purchase.quantity, purchaseItem, quantityMuted) {
        val quantity = task.purchase.quantity?.takeIf { purchaseItem && it > 1 }
        buildAnnotatedString {
            append(task.title)
            if (quantity != null) {
                withStyle(SpanStyle(color = quantityMuted)) { append(" \u00D7 $quantity") }
            }
        }
    }

    val innerContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (completedLayer) {
                        Modifier.graphicsLayer {
                            alpha = eases.completedAlpha.value
                            // Offscreen keeps the row's strike-through, checkbox and badge
                            // fading as one picture. It is a cached layer, so it costs little
                            // while the alpha is not changing.
                            compositingStrategy = CompositingStrategy.Offscreen
                            clip = true
                        }
                    } else Modifier
                )
                .then(
                    if (isChild || task.isCompleted) {
                        Modifier.drawWithContent {
                            if (isChild) {
                                val lineX = -(8.dp.toPx())
                                val strokeWidth = 1.5.dp.toPx()
                                drawLine(
                                    color = connectingLineColor,
                                    start = Offset(lineX, 0f),
                                    end = Offset(lineX, size.height),
                                    strokeWidth = strokeWidth,
                                    cap = StrokeCap.Round
                                )
                            }
                            drawContent()
                            // Completion ripple overlay, clipped to the card.
                            val rippleProgress = ripple.progress
                            if (rippleProgress > 0f && rippleProgress < 1f) {
                                val radius = min(WallShapes.CardCornerRadius.dp.toPx(), size.minDimension / 2f)
                                val rippleClip = Path().apply {
                                    addRoundRect(
                                        RoundRect(0f, 0f, size.width, size.height, CornerRadius(radius))
                                    )
                                }
                                clipPath(rippleClip) {
                                    drawCircle(
                                        color = lerp(rippleStart, rippleEnd, rippleProgress)
                                            .copy(alpha = (1f - rippleProgress) * 0.15f),
                                        radius = size.width * rippleProgress,
                                        center = Offset(24.dp.toPx(), size.height / 2)
                                    )
                                }
                            }
                        }
                    } else Modifier
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    // The card's corners are drawn rounded (fill, edge, rim gloss, urgency bar), so
                    // no clip layer is needed at rest. The ripple is clipped only while it runs.
                    .then(if (cardEaseLayer) Modifier.graphicsLayer { } else Modifier)
                    .combinedClickable(
                        interactionSource = null,
                        indication = cardRipple,
                        role = Role.Checkbox,
                        onClickLabel = if (task.isCompleted) "Mark task as incomplete" else "Mark task as complete",
                        onClick = onClick,
                        onLongClick = onLongClick,
                        onLongClickLabel = if (onLongClick != null) "Show task options" else null
                    )
                    // Card fill underneath, 1 or 2 dp edge on top of the content. The edge sits
                    // inside the bounds, inset by half its width, as Modifier.border draws it.
                    .drawWithCache {
                        val edgePx = min(ceil(borderWidth.toPx()), ceil(size.minDimension / 2f))
                        val edgeStroke = Stroke(width = edgePx)
                        val cornerPx = min(WallShapes.CardCornerRadius.dp.toPx(), size.minDimension / 2f)
                        val edgeRadius = (cornerPx - edgePx / 2f).coerceAtLeast(0f)
                        val edgeSize = Size(size.width - edgePx, size.height - edgePx)
                        onDrawWithContent {
                            val fill = eases.cardBackground.value
                            if (fill.alpha > 0f) drawRoundRect(fill, cornerRadius = CornerRadius(cornerPx))
                            drawContent()
                            drawRoundRect(
                                color = eases.borderColor.value,
                                topLeft = Offset(edgePx / 2f, edgePx / 2f),
                                size = edgeSize,
                                cornerRadius = CornerRadius(edgeRadius),
                                style = edgeStroke
                            )
                        }
                    }
                    .then(
                        if (contentLayer) {
                            Modifier.graphicsLayer {
                                alpha = when {
                                    isAmbientMode -> eases.ambientAlpha.value
                                    focusedCompleted -> 1f
                                    else -> eases.completion.value
                                }
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                        } else Modifier
                    )
            ) {
                // Rim Gloss (1dp highlight)
                if (!isAmbientMode) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(1.5.dp)
                            .drawWithCache {
                                // The strip follows the card's rounded top corners, as the clip did.
                                val radius = WallShapes.CardCornerRadius.dp.toPx()
                                var cachedMiddle = Color.Unspecified
                                var cachedBrush: Brush? = null
                                onDrawBehind {
                                    val middle = if (showUrgencyAccent) {
                                        eases.urgencyColor.value.copy(alpha = 0.4f)
                                    } else {
                                        rimGlossColor
                                    }
                                    var brush = cachedBrush
                                    if (brush == null || middle != cachedMiddle) {
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(Color.Transparent, middle, Color.Transparent),
                                            startX = 0f,
                                            endX = size.width
                                        )
                                        cachedBrush = brush
                                        cachedMiddle = middle
                                    }
                                    // A rounded box taller than the strip, cut to the strip: the
                                    // card's rounded top corners without a path.
                                    clipRect(bottom = size.height) {
                                        drawRoundRect(
                                            brush = brush,
                                            size = Size(size.width, size.height + radius * 2f),
                                            cornerRadius = CornerRadius(radius)
                                        )
                                    }
                                }
                            }
                    )
                }

                // Temperature-based Urgency Line
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(8.dp)
                        .align(Alignment.CenterStart)
                        .drawWithCache {
                            // The bar follows the card's rounded left corners, as the clip did.
                            val radius = min(WallShapes.CardCornerRadius.dp.toPx(), size.height / 2f)
                            var cachedColor = Color.Unspecified
                            var cachedBrush: Brush? = null
                            onDrawBehind {
                                val barAlpha = eases.urgencyAlpha.value
                                if (barAlpha <= 0f) return@onDrawBehind
                                val barColor = eases.urgencyColor.value
                                var brush = cachedBrush
                                if (brush == null || barColor != cachedColor) {
                                    brush = Brush.verticalGradient(
                                        colors = listOf(barColor, barColor.copy(alpha = 0.2f)),
                                        startY = 0f,
                                        endY = size.height
                                    )
                                    cachedBrush = brush
                                    cachedColor = barColor
                                }
                                clipRect(right = size.width) {
                                    drawRoundRect(
                                        brush = brush,
                                        size = Size(size.width + radius * 2f, size.height),
                                        cornerRadius = CornerRadius(radius),
                                        alpha = barAlpha
                                    )
                                }
                            }
                        }
                )

                Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 18.dp)
            ) {
                // Priority pip — left of checkbox for HIGH/MEDIUM priority tasks
                if (task.priority != TaskPriority.NORMAL && !task.isCompleted && !isAmbientMode) {
                    when (task.priority) {
                        TaskPriority.HIGH -> Box(
                            modifier = Modifier
                                .size(5.dp)
                                .background(
                                    color = colors.textSecondary.copy(alpha = 0.8f),
                                    shape = CircleShape
                                )
                        )
                        TaskPriority.MEDIUM -> Box(
                            modifier = Modifier
                                .size(5.dp)
                                .border(
                                    width = 1.dp,
                                    color = colors.textMuted,
                                    shape = CircleShape
                                )
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                }

                TaskStatusIndicator(
                    isCompleted = task.isCompleted,
                    isAmbientMode = isAmbientMode,
                    isSelected = isSelected,
                    subtaskProgress = subtaskProgress,
                    checkmarkAlpha = checkmarkAlphaProvider,
                    checkmarkLayer = checkmarkLayer
                )

                Spacer(modifier = Modifier.width(14.dp))

                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.titleLarge,
                            color = when {
                                isAmbientMode -> LocalWallColors.current.ambientText
                                isWish -> LocalWallColors.current.textSecondary
                                else -> LocalWallColors.current.textPrimary
                            },
                            textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        // Recurrence icon — shown when task has a recurrence rule
                        if (task.recurrenceRule != null && !task.isCompleted && !isAmbientMode) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Outlined.Repeat,
                                contentDescription = "Recurring task",
                                tint = LocalWallColors.current.textSecondary.copy(alpha = 0.4f),
                                modifier = Modifier.size(14.dp)
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ScheduledCalendarBadge(
                                visible = isScheduled && !task.isCompleted,
                                isAmbientMode = isAmbientMode,
                                scheduledStartTime = scheduledStartTime,
                                onClick = if (!isAmbientMode) onOpenScheduledSlot else null
                            )
                            if (!task.isCompleted && !isScheduled && !isAmbientMode && onScheduleTask != null) {
                                Icon(
                                    imageVector = Icons.Outlined.Schedule,
                                    contentDescription = "Schedule task",
                                    tint = LocalWallColors.current.textMuted,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(WallShapes.SmallCornerRadius.dp))
                                        .clickable(
                                            role = Role.Button,
                                            onClickLabel = "Schedule task",
                                            onClick = onScheduleTask
                                        )
                                        .padding(6.dp)
                                )
                            }
                            SubtaskCountBadge(
                                subtaskProgress = subtaskProgress,
                                isExpanded = isExpanded,
                                isAmbientMode = isAmbientMode
                            )
                        }
                    }

                    if (purchaseStatusLine != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = purchaseStatusLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalWallColors.current.textMuted,
                            maxLines = 1
                        )
                    }

                    // Says what a click does on a focused completed task, which is easy to forget.
                    if (focusedCompleted) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Click to restore",
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalWallColors.current.textSecondary,
                            maxLines = 1
                        )
                    }

                    if (!task.cleanNotes.isNullOrBlank() && !task.isCompleted) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = task.cleanNotes,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isAmbientMode) LocalWallColors.current.ambientText.copy(alpha = 0.82f) else LocalWallColors.current.textSecondary.copy(alpha = 0.94f),
                            maxLines = if (isSelected) 3 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (task.dueDate != null && !task.isCompleted) {
                        Spacer(modifier = Modifier.height(8.dp))
                        DueDateBadge(
                            dueDate = task.dueDate,
                            isAmbientMode = isAmbientMode,
                            today = today
                        )
                    }

                    // What is still to be bought for this task. Quiet, and gone while the wall is dimmed.
                    if (!linkedPurchaseLabel.isNullOrBlank() && !task.isCompleted && !isAmbientMode) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = linkedPurchaseLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalWallColors.current.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // List name badge (shown in search/filter results)
                    if (!listNameBadge.isNullOrBlank() && !isAmbientMode) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = LocalWallColors.current.textMuted,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = listNameBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = LocalWallColors.current.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

    }
    }

    // Always composed, so the glow can fade out as well as in when focus moves on.
    FocusedTaskDecorations(
        glow = eases.glow,
        glowLayer = glowLayer,
        isSelected = isSelected,
        holdProgressFraction = holdProgressFraction,
        content = innerContent
    )
}

@Composable
private fun FocusedTaskDecorations(
    glow: FloatEase,
    glowLayer: Boolean,
    isSelected: Boolean,
    holdProgressFraction: Float,
    content: @Composable () -> Unit
) {
    val colors = LocalWallColors.current

    // Coral glow behind the focused card (design decision 2), never in ambient mode.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .wallFocusGlowFrom(
                ease = glow,
                glowColor = colors.accentPrimary,
                peakAlpha = glowPeakAlpha(colors.isDark),
                cornerRadius = WallShapes.CardCornerRadius.dp,
                ownLayer = glowLayer
            )
    ) {
        content()
        if (isSelected && holdProgressFraction > 0f) {
            HoldProgressArc(
                progress = holdProgressFraction,
                lowColor = colors.accentPrimary,
                highColor = colors.urgencyDueToday,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp, end = 12.dp)
            )
        }
    }
}

@Composable
private fun ScheduledCalendarBadge(
    visible: Boolean,
    isAmbientMode: Boolean,
    scheduledStartTime: LocalDateTime?,
    onClick: (() -> Unit)? = null
) {
    if (!visible) return
    val shape = MaterialTheme.shapes.extraSmall
    val borderColor = if (isAmbientMode) {
        LocalWallColors.current.ambientText.copy(alpha = 0.45f)
    } else {
        LocalWallColors.current.textSecondary.copy(alpha = 0.45f)
    }
    val fillColor = if (isAmbientMode) {
        LocalWallColors.current.ambientText.copy(alpha = 0.12f)
    } else {
        LocalWallColors.current.textPrimary.copy(alpha = 0.06f)
    }
    val textColor = if (isAmbientMode) {
        LocalWallColors.current.ambientText.copy(alpha = 0.88f)
    } else {
        LocalWallColors.current.textPrimary
    }
    val label = remember(scheduledStartTime) {
        formatScheduledLabel(scheduledStartTime)
    }

    val ripple = rememberRoundedRipple(shape)
    Box(
        modifier = Modifier
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = null,
                        indication = ripple,
                        role = Role.Button,
                        onClickLabel = "Open scheduled time",
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
            .height(20.dp)
            .background(fillColor, shape)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HoldProgressArc(
    progress: Float,
    lowColor: Color,
    highColor: Color,
    modifier: Modifier = Modifier
) {
    val colorTarget = if (progress < PROMOTE_THRESHOLD) lowColor else highColor
    val scope = rememberCoroutineScope()
    val colorEase = remember { ColorEase(colorTarget, WallAnimations.SHORT) }
    SideEffect { colorEase.setTarget(colorTarget, scope) }
    Canvas(
        modifier = modifier.size(24.dp)
    ) {
        val strokeWidth = 2.5.dp.toPx()
        drawArc(
            color = colorEase.value,
            startAngle = -90f,
            sweepAngle = 360f * progress.coerceIn(0f, 1f),
            useCenter = false,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
    }
}

private fun formatScheduledLabel(scheduledStartTime: LocalDateTime?): String {
    if (scheduledStartTime == null) return "Scheduled"
    val date = scheduledStartTime.toLocalDate()
    val today = LocalDate.now()
    val dayLabel = when (date) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> date.format(MonthDayFormatter)
    }
    return "$dayLabel ${scheduledStartTime.format(BadgeTimeFormatter)}"
}

@Composable
private fun SubtaskCountBadge(
    subtaskProgress: SubtaskProgress?,
    isExpanded: Boolean,
    isAmbientMode: Boolean
) {
    if (isAmbientMode || subtaskProgress?.hasSubtasks != true) return
    val badgeAlpha by animateFloatAsState(
        targetValue = if (isExpanded) 0.5f else 1f,
        animationSpec = tween(durationMillis = WallAnimations.SHORT),
        label = "subtaskBadgeAlpha"
    )
    Text(
        text = "${subtaskProgress.completed}/${subtaskProgress.total}",
        style = MaterialTheme.typography.labelSmall,
        color = LocalWallColors.current.textMuted.copy(alpha = badgeAlpha)
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A)
@Composable
private fun TaskItemPreview() {
    LedgerTheme {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            TaskItem(
                task = MockData.sampleTasks[0],
                isSelected = true
            )
            TaskItem(
                task = MockData.sampleTasks[3],
                isSelected = false
            )
            TaskItem(
                task = MockData.sampleTasks[5],
                isSelected = false
            )
        }
    }
}


