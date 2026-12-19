package com.example.todowallapp.ui.screens

import com.example.todowallapp.ui.components.rememberRoundedRipple
import androidx.compose.ui.graphics.drawscope.clipRect
import com.example.todowallapp.ui.theme.LocalWallColors
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.composed
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.round
import kotlinx.coroutines.launch
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import android.os.SystemClock
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import com.example.todowallapp.ui.components.GlowOuterClip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.PurchaseCount
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskUrgency
import com.example.todowallapp.data.model.isPurchasesList
import com.example.todowallapp.data.model.purchaseLabel
import com.example.todowallapp.ui.components.FocusGlowEasing
import com.example.todowallapp.ui.components.TaskItem
import com.example.todowallapp.ui.components.wallFocusGlow
import com.example.todowallapp.ui.components.rememberFocusFollowModifier
import com.example.todowallapp.ui.theme.WallAnimations
import com.example.todowallapp.ui.theme.WallShapes
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.ceil
import kotlin.math.roundToInt

private val FolderSectionRadius = WallShapes.LargeCornerRadius.dp * 2
private val FolderSectionShape = RoundedCornerShape(FolderSectionRadius)
private val FolderHeaderRadius = WallShapes.LargeCornerRadius.dp
private val FolderHeaderShape = RoundedCornerShape(FolderHeaderRadius)
private val ProgressBarRadius = 1.dp

/** The folder card as its header sees it: 12 dp in from each side, 8 dp down from the top. */
private val FolderPaddingHorizontal = 12.dp
private val FolderPaddingVertical = 8.dp
private val FolderGlowClip = GlowOuterClip(
    left = FolderPaddingHorizontal,
    top = FolderPaddingVertical,
    right = FolderPaddingHorizontal,
    cornerRadius = FolderSectionRadius
)

/** Folder bloom (design decision 4): about 300 ms ease-in-out, tasks fading rather than popping. */
private const val FOLDER_BLOOM_MS = WallAnimations.MEDIUM

private val BloomFadeSpec = tween<Float>(durationMillis = FOLDER_BLOOM_MS, easing = FocusGlowEasing)

/**
 * The fade that fadeIn/fadeOut gave the bloom, driven from the AnimatedVisibility's own transition
 * with the same duration and easing. Applied with [bloomFade] it modulates each draw's alpha
 * instead of rendering the whole folder into an offscreen layer that is resized every frame.
 */
@Composable
private fun AnimatedVisibilityScope.bloomFadeAlpha(): State<Float> =
    transition.animateFloat(transitionSpec = { BloomFadeSpec }, label = "folderBloomAlpha") { state ->
        if (state == EnterExitState.Visible) 1f else 0f
    }

private fun Modifier.bloomFade(alpha: State<Float>): Modifier = graphicsLayer {
    this.alpha = alpha.value
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

@Composable
internal fun FolderSection(
    model: FolderSectionModel,
    isExpanded: Boolean,
    selectedFocusKey: State<String?>,
    isAmbientMode: Boolean,
    scheduledTaskIds: Set<String>,
    scheduledTaskTimes: Map<String, LocalDateTime>,
    today: LocalDate,
    modifier: Modifier = Modifier,
    holdProgressFraction: Float = 0f,
    /** Open purchases waiting on each task, by task id. Worked out once by the caller. */
    purchaseCountsByTask: Map<String, PurchaseCount> = emptyMap(),
    /** Open purchases waiting on this whole list, if any. */
    listPurchaseCount: PurchaseCount? = null,
    /** This folder's completed tasks are unfolded under its Completed row (folded by default). */
    completedOpen: Boolean = false,
    onHeaderClick: () -> Unit,
    onCompletedClick: () -> Unit = {},
    onParentClick: (Task) -> Unit,
    onTaskToggle: (Task) -> Unit,
    onTaskLongClick: (Task) -> Unit = {},
    onOpenScheduledTask: (Task, LocalDateTime?) -> Unit = { _, _ -> }
) {
    val folderId = model.taskList.id
    val isPurchasesFolder = model.taskList.isPurchasesList()
    val listPurchaseLabel = remember(listPurchaseCount) { listPurchaseCount?.let(::purchaseLabel) }
    val colors = LocalWallColors.current
    // Tasks that just completed while the Completed row is folded stay drawn for a moment under it,
    // so the card can drift down and its ripple can play before the rows close up.
    val linger = remember(folderId) { CompletionLinger() }
    var lingerTick by remember(folderId) { mutableIntStateOf(0) }
    val lingering = linger.refresh(
        model = model,
        track = isExpanded && !completedOpen,
        nowMs = SystemClock.uptimeMillis(),
        recomposeToken = lingerTick
    )
    LaunchedEffect(lingering) {
        val due = linger.nextExpiryMs() ?: return@LaunchedEffect
        delay((due - SystemClock.uptimeMillis()).coerceAtLeast(0L) + 20L)
        lingerTick++
    }
    val sectionShape = FolderSectionShape
    val headerRipple = rememberRoundedRipple(FolderHeaderShape)
    val headerKey = remember(folderId) { folderHeaderKey(folderId) }
    // Only flips when focus lands on or leaves this header, so a detent inside the folder does not
    // recompose it.
    val isHeaderSelected by remember(headerKey, selectedFocusKey) {
        derivedStateOf { selectedFocusKey.value == headerKey }
    }
    // Scroll the header back into view when the encoder lands on it (mostly when turning upward).
    val headerFocusFollowModifier = rememberFocusFollowModifier(isFocused = isHeaderSelected)

    val sectionBackground by animateColorAsState(
        targetValue = when {
            isAmbientMode -> Color.Transparent
            isExpanded -> colors.surfaceCard.copy(alpha = 0.25f)
            isHeaderSelected -> colors.surfaceCard.copy(alpha = 0.4f)
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM),
        label = "folderSectionBackground"
    )

    val chevronRotation = animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = tween(durationMillis = FOLDER_BLOOM_MS, easing = FocusGlowEasing),
        label = "folderChevronRotation"
    )

    val headerFocusFill by animateColorAsState(
        targetValue = if (isHeaderSelected && !isAmbientMode) {
            lerp(colors.surfaceCard, colors.accentPrimary, 0.06f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM, easing = FocusGlowEasing),
        label = "folderHeaderFocusFill"
    )
    val headerFocusBorder = animateColorAsState(
        targetValue = if (isHeaderSelected && !isAmbientMode) colors.accentPrimary else Color.Transparent,
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM, easing = FocusGlowEasing),
        label = "folderHeaderFocusBorder"
    )

    // Folder urgency edge: collapsed folder with overdue tasks
    val hasOverdue = remember(model, today, isExpanded) {
        !isExpanded && model.pendingGroups.any { group ->
            group.parent.getUrgencyLevel(today) == TaskUrgency.OVERDUE ||
                group.children.any { it.getUrgencyLevel(today) == TaskUrgency.OVERDUE }
        }
    }
    val titleText = remember(model.taskList.title) { model.taskList.title.uppercase() }
    val pendingCountText = remember(model.pendingCount) { model.pendingCount.toString() }
    val progressColor = remember(colors.accentSubtle) { colors.accentSubtle.copy(alpha = 0.3f) }

    // Progress bar: completion ratio
    val totalCount = model.pendingCount + model.completedCount
    val progressFraction = if (totalCount > 0) model.completedCount.toFloat() / totalCount else 0f
    val animatedProgress = animateFloatAsState(
        targetValue = progressFraction,
        animationSpec = tween(WallAnimations.MEDIUM),
        label = "folderProgress"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            // Drawn rounded rather than clipped. Nothing inside reaches the corners, and the
            // header's glow is clipped to the same rounded box on its own (FolderGlowClip).
            .drawBehind {
                if (sectionBackground.alpha > 0f) {
                    drawRoundRect(
                        color = sectionBackground,
                        cornerRadius = CornerRadius(minOf(FolderSectionRadius.toPx(), size.minDimension / 2f))
                    )
                }
            }
            .then(
                when {
                    isAmbientMode -> Modifier
                    isExpanded -> Modifier.border(1.dp, colors.rimGloss, sectionShape)
                    // A collapsed folder hiding overdue tasks gets a faint amber edge. (It used
                    // a coloured shadow, but shadow colours need API 28, so the wall tablet drew
                    // a neutral grey shadow instead.)
                    hasOverdue -> Modifier.border(1.dp, colors.urgencyOverdue.copy(alpha = 0.25f), sectionShape)
                    else -> Modifier
                }
            )
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = FolderPaddingHorizontal, vertical = FolderPaddingVertical)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(headerFocusFollowModifier)
                    // Same coral glow as a focused task card, so the encoder stop is unmistakable.
                    .wallFocusGlow(
                        focused = isHeaderSelected && !isAmbientMode,
                        cornerRadius = WallShapes.LargeCornerRadius.dp,
                        // The folder card clips 8 dp above the header, so keep the halo inside it.
                        spread = 10.dp,
                        outerClip = FolderGlowClip
                    )
                    .drawBehind {
                        if (headerFocusFill.alpha > 0f) {
                            drawRoundRect(
                                color = headerFocusFill,
                                cornerRadius = CornerRadius(minOf(FolderHeaderRadius.toPx(), size.minDimension / 2f))
                            )
                        }
                    }
                    // The 2 dp header border, drawn the way Modifier.border draws a simple rounded
                    // shape, but with the animated colour read in the draw phase.
                    .drawWithContent {
                        drawContent()
                        val borderColor = headerFocusBorder.value
                        if (borderColor.alpha <= 0f) return@drawWithContent
                        val strokeWidth = minOf(ceil(2.dp.toPx()), ceil(size.minDimension / 2f))
                        val half = strokeWidth / 2f
                        val radius = minOf(WallShapes.LargeCornerRadius.dp.toPx(), size.minDimension / 2f)
                        drawRoundRect(
                            color = borderColor,
                            topLeft = Offset(half, half),
                            size = Size(size.width - strokeWidth, size.height - strokeWidth),
                            cornerRadius = CornerRadius(maxOf(0f, radius - half)),
                            style = Stroke(strokeWidth)
                        )
                    }
                    .clickable(
                        interactionSource = null,
                        indication = headerRipple,
                        onClick = onHeaderClick
                    )
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.labelLarge,
                        // Weight, not coral, marks the open folder. Coral is for focus only.
                        color = when {
                            isAmbientMode -> colors.ambientText
                            isExpanded || isHeaderSelected -> colors.textPrimary
                            else -> colors.textSecondary
                        },
                        fontWeight = if (isExpanded) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    // Task count (10sp, textMuted)
                    Text(
                        text = pendingCountText,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted
                    )
                    // What is waiting to be bought for this list, quiet, and gone while the wall is dimmed.
                    if (listPurchaseLabel != null && !isAmbientMode) {
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = listPurchaseLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    // (A small coral open/closed triangle chip used to sit here. It repeated what
                    // the chevron on the right already shows, so it was removed.)
                }
                if (!isAmbientMode) {
                    Icon(imageVector = Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = if (isHeaderSelected) colors.accentPrimary else colors.textSecondary, modifier = Modifier.size(28.dp).graphicsLayer { rotationZ = chevronRotation.value })
                }
            }

            // Progress bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(2.dp)
                    .drawBehind {
                        // Drawn with rounded ends instead of a clip layer on a 2 dp strip.
                        val radius = CornerRadius(minOf(ProgressBarRadius.toPx(), size.minDimension / 2f))
                        drawRoundRect(colors.borderColor, cornerRadius = radius)
                        // Width read in the draw phase, so the fill animates without recomposing the folder.
                        val fillWidth = (size.width * animatedProgress.value.coerceIn(0f, 1f)).roundToInt().toFloat()
                        if (fillWidth > 0f) {
                            clipRect(right = fillWidth) { drawRoundRect(progressColor, cornerRadius = radius) }
                        }
                    }
            )

            // Collapsed: the first task as one faded, cut-off line, so the folder says what is in it
            // without the encoder having to land on it.
            AnimatedVisibility(
                visible = !isExpanded && !isAmbientMode && model.collapsedPreview != null,
                enter = EnterTransition.None,
                exit = ExitTransition.None
            ) {
                val previewFade = bloomFadeAlpha()
                Text(
                    text = model.collapsedPreview.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .bloomFade(previewFade)
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(animationSpec = tween(FOLDER_BLOOM_MS, easing = FocusGlowEasing)),
                exit = shrinkVertically(animationSpec = tween(FOLDER_BLOOM_MS, easing = FocusGlowEasing))
            ) {
                // Every row (open parent, open subtask, the Completed row, completed task) is a
                // sibling in one keyed loop, in focus order. A task keeps its key, and so its row and
                // its animation state, when it moves from the open rows to the completed ones, and
                // driftPlacement glides it there instead of it jumping (drift to bottom).
                val rows = folderRows(model, isExpanded, completedOpen, lingering)
                // The bloom's fade, applied per draw rather than through an offscreen layer (as fadeIn did).
                val bloomFade = bloomFadeAlpha()
                Column(modifier = Modifier.bloomFade(bloomFade).fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 16.dp)) {
                    rows.forEachIndexed { index, row ->
                        key(row.key) {
                            // The gaps the old nested layout had: 10 dp from a parent to its
                            // subtasks, 16 dp between everything else.
                            val gap = when {
                                index == 0 -> 0.dp
                                row is FolderRow.TaskRow && row.isChild -> 10.dp
                                else -> 16.dp
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .driftPlacement()
                                    .padding(top = gap)
                            ) {
                                when (row) {
                                    is FolderRow.CompletedHeader -> CompletedHeaderRow(
                                        folderId = folderId,
                                        count = row.count,
                                        isOpen = row.isOpen,
                                        selectedFocusKey = selectedFocusKey,
                                        isAmbientMode = isAmbientMode,
                                        onClick = onCompletedClick
                                    )
                                    is FolderRow.TaskRow -> if (row.lingering) LingerFade {
                                        FolderTaskRow(
                                            row = row,
                                            folderId = folderId,
                                            selectedFocusKey = selectedFocusKey,
                                            isAmbientMode = isAmbientMode,
                                            scheduledTaskIds = scheduledTaskIds,
                                            scheduledTaskTimes = scheduledTaskTimes,
                                            today = today,
                                            holdProgressFraction = holdProgressFraction,
                                            onParentClick = onParentClick,
                                            onTaskToggle = onTaskToggle,
                                            onTaskLongClick = onTaskLongClick,
                                            onOpenScheduledTask = onOpenScheduledTask,
                                            isPurchasesFolder = isPurchasesFolder,
                                            purchaseCountsByTask = purchaseCountsByTask
                                        )
                                    } else FolderTaskRow(
                                        row = row,
                                        folderId = folderId,
                                        selectedFocusKey = selectedFocusKey,
                                        isAmbientMode = isAmbientMode,
                                        scheduledTaskIds = scheduledTaskIds,
                                        scheduledTaskTimes = scheduledTaskTimes,
                                        today = today,
                                        holdProgressFraction = holdProgressFraction,
                                        onParentClick = onParentClick,
                                        onTaskToggle = onTaskToggle,
                                        onTaskLongClick = onTaskLongClick,
                                        onOpenScheduledTask = onOpenScheduledTask,
                                        isPurchasesFolder = isPurchasesFolder,
                                        purchaseCountsByTask = purchaseCountsByTask
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One row of an open folder, in the same order as [buildFocusOrder] lists them. */
private sealed interface FolderRow {
    val key: String

    /** An open parent, an open subtask or a completed task. The key is the task id alone, so it survives completion. */
    class TaskRow(
        val task: Task,
        val kind: Kind,
        /** For an open parent: its subtasks are shown under it. */
        val showsChildren: Boolean = false,
        /** A task that just completed under a folded Completed row, drawn briefly while it settles. */
        val lingering: Boolean = false
    ) : FolderRow {
        enum class Kind { PENDING_PARENT, PENDING_CHILD, COMPLETED }
        override val key: String get() = task.id
        val isChild: Boolean get() = kind == Kind.PENDING_CHILD
    }

    /** The "COMPLETED" row: one encoder stop that folds and unfolds the completed tasks under it. */
    class CompletedHeader(val count: Int, val isOpen: Boolean) : FolderRow {
        // Task ids from Google never contain a space, so this cannot clash with one.
        override val key: String = "completed label"
    }
}

private fun folderRows(
    model: FolderSectionModel,
    isExpanded: Boolean,
    completedOpen: Boolean,
    lingering: Set<String>
): List<FolderRow> {
    val rows = mutableListOf<FolderRow>()
    model.pendingGroups.forEach { group ->
        val showChildren = isExpanded && group.children.isNotEmpty()
        rows += FolderRow.TaskRow(group.parent, FolderRow.TaskRow.Kind.PENDING_PARENT, showsChildren = showChildren)
        if (showChildren) {
            group.children.forEach { child ->
                rows += FolderRow.TaskRow(child, FolderRow.TaskRow.Kind.PENDING_CHILD)
            }
        }
    }
    if (model.shownCompletedTasks.isNotEmpty()) {
        rows += FolderRow.CompletedHeader(count = model.completedCount, isOpen = completedOpen)
        model.shownCompletedTasks.forEach { task ->
            when {
                completedOpen -> rows += FolderRow.TaskRow(task, FolderRow.TaskRow.Kind.COMPLETED)
                task.id in lingering -> rows += FolderRow.TaskRow(task, FolderRow.TaskRow.Kind.COMPLETED, lingering = true)
            }
        }
    }
    // A task listed twice (a data glitch) would give two rows one key and crash the loop.
    return rows.distinctBy { it.key }
}

/**
 * One TaskItem call for open and completed tasks alike. The row around it keeps its key, so a
 * task that completes or is restored still glides to its new place (driftPlacement).
 *
 * The card itself starts fresh when the task completes or is restored, as it did before the
 * drift: on the wall tablet (Android 6) a restored card that was not focused kept drawing with
 * no border until the next full redraw when the same card faded from its completed look. A fresh
 * card starts in its finished look, and its completion ripple still plays. TaskItem still adds
 * its fade layer (an offscreen one) while a card eases to or from the completed look and drops
 * it when the card is back at full strength, so the fresh card is still needed.
 */
@Composable
private fun FolderTaskRow(
    row: FolderRow.TaskRow,
    folderId: String,
    selectedFocusKey: State<String?>,
    isAmbientMode: Boolean,
    scheduledTaskIds: Set<String>,
    scheduledTaskTimes: Map<String, LocalDateTime>,
    today: LocalDate,
    holdProgressFraction: Float,
    onParentClick: (Task) -> Unit,
    onTaskToggle: (Task) -> Unit,
    onTaskLongClick: (Task) -> Unit,
    onOpenScheduledTask: (Task, LocalDateTime?) -> Unit,
    isPurchasesFolder: Boolean,
    purchaseCountsByTask: Map<String, PurchaseCount>
) {
    val task = row.task
    val focusKey = remember(folderId, task.id) { taskFocusKey(folderId, task.id) }
    // Only flips when focus lands on or leaves this row, so a detent elsewhere does not recompose it.
    val isSelected by remember(focusKey, selectedFocusKey) { derivedStateOf { selectedFocusKey.value == focusKey } }
    val isOpen = row.kind != FolderRow.TaskRow.Kind.COMPLETED
    key(task.isCompleted) {
        TaskItem(
            task = task,
            isSelected = isSelected,
            isChild = row.isChild,
            isAmbientMode = isAmbientMode,
            // Completed rows never showed the schedule chip or the hold ring; they still don't.
            scheduledTaskIds = if (isOpen) scheduledTaskIds else emptySet(),
            scheduledStartTime = if (isOpen) scheduledTaskTimes[task.id] else null,
            isExpanded = row.showsChildren,
            holdProgressFraction = if (isOpen && isSelected) holdProgressFraction else 0f,
            purchaseItem = isPurchasesFolder,
            // "2 things to buy" on a task that open purchases wait on; completed rows never had it.
            linkedPurchaseLabel = if (isOpen) purchaseCountsByTask[task.id]?.let(::purchaseLabel) else null,
            today = today,
            modifier = if (row.isChild) Modifier.padding(start = 32.dp) else Modifier,
            onClick = {
                if (row.kind == FolderRow.TaskRow.Kind.PENDING_PARENT) onParentClick(task) else onTaskToggle(task)
            },
            onLongClick = { onTaskLongClick(task) },
            onOpenScheduledSlot = if (isOpen) {
                { onOpenScheduledTask(task, scheduledTaskTimes[task.id]) }
            } else null
        )
    }
}

/**
 * The Completed row: thin dividers either side of "COMPLETED · 12" and a small chevron (down while
 * folded, up while open). It is an encoder stop, and shows the same coral glow, fill and edge as a
 * focused folder header. A click or tap folds or unfolds the completed tasks under it.
 */
@Composable
private fun CompletedHeaderRow(
    folderId: String,
    count: Int,
    isOpen: Boolean,
    selectedFocusKey: State<String?>,
    isAmbientMode: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalWallColors.current
    val focusKey = remember(folderId) { completedHeaderKey(folderId) }
    val isSelected by remember(focusKey, selectedFocusKey) { derivedStateOf { selectedFocusKey.value == focusKey } }
    val focused = isSelected && !isAmbientMode
    // Keeps the row on screen when the encoder turns onto it, as the task rows and folder header do.
    val focusFollow = rememberFocusFollowModifier(isFocused = isSelected)
    val ripple = rememberRoundedRipple(CompletedRowShape)
    val fill by animateColorAsState(
        targetValue = if (focused) lerp(colors.surfaceCard, colors.accentPrimary, 0.06f) else Color.Transparent,
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM, easing = FocusGlowEasing),
        label = "completedRowFill"
    )
    val edge by animateColorAsState(
        targetValue = if (focused) colors.accentPrimary else Color.Transparent,
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM, easing = FocusGlowEasing),
        label = "completedRowEdge"
    )
    val chevronRotation = animateFloatAsState(
        targetValue = if (isOpen) 180f else 0f,
        animationSpec = tween(durationMillis = FOLDER_BLOOM_MS, easing = FocusGlowEasing),
        label = "completedChevronRotation"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(focusFollow)
            .wallFocusGlow(
                focused = focused,
                cornerRadius = WallShapes.LargeCornerRadius.dp,
                spread = 10.dp
            )
            .drawBehind {
                if (fill.alpha > 0f) {
                    drawRoundRect(
                        color = fill,
                        cornerRadius = CornerRadius(minOf(CompletedRowRadius.toPx(), size.minDimension / 2f))
                    )
                }
            }
            .border(2.dp, edge, CompletedRowShape)
            .clickable(interactionSource = null, indication = ripple, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 1.dp,
            color = colors.dividerColor
        )
        Text(
            text = "COMPLETED \u00B7 $count",
            style = MaterialTheme.typography.labelSmall,
            color = if (focused) colors.textPrimary else colors.textMuted,
            fontWeight = if (focused) FontWeight.SemiBold else null,
            modifier = Modifier.padding(start = 8.dp, end = 4.dp)
        )
        if (!isAmbientMode) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = if (focused) colors.accentPrimary else colors.textMuted,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer { rotationZ = chevronRotation.value }
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 1.dp,
            color = colors.dividerColor
        )
    }
}

private val CompletedRowRadius = WallShapes.LargeCornerRadius.dp
private val CompletedRowShape = RoundedCornerShape(CompletedRowRadius)

/** How long a task that just completed stays drawn under a folded Completed row. */
private const val COMPLETION_LINGER_MS = 800L

/** The last part of that time, over which the card fades out. */
private const val COMPLETION_FADE_MS = 250L

/**
 * Remembers which tasks completed while the Completed row is folded, so their rows can stay for
 * [COMPLETION_LINGER_MS] before closing up. A task counts only if the last composition saw it
 * open, so opening a folder, a sync of old data or a restore never lingers anything. Plain
 * fields, written during composition but always to the same result for the same input.
 */
private class CompletionLinger {
    private val until = HashMap<String, Long>()
    private var openIds: Set<String> = emptySet()

    /** The ids to keep drawing now. [recomposeToken] only makes the caller re-read this when time passes. */
    @Suppress("UNUSED_PARAMETER")
    fun refresh(model: FolderSectionModel, track: Boolean, nowMs: Long, recomposeToken: Int): Set<String> {
        val pendingNow = HashSet<String>()
        model.pendingGroups.forEach { group ->
            pendingNow += group.parent.id
            group.children.forEach { pendingNow += it.id }
        }
        until.entries.removeAll { it.key in pendingNow || it.value <= nowMs }
        if (track) {
            model.shownCompletedTasks.forEach { task ->
                if (task.id in openIds && task.id !in until) until[task.id] = nowMs + COMPLETION_LINGER_MS
            }
        }
        openIds = pendingNow
        return until.keys.toSet()
    }

    fun nextExpiryMs(): Long? = until.values.minOrNull()
}

/** Fades what it holds out over the last [COMPLETION_FADE_MS] of the linger, so the row leaves gently. */
@Composable
private fun LingerFade(content: @Composable () -> Unit) {
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        delay(COMPLETION_LINGER_MS - COMPLETION_FADE_MS)
        alpha.animateTo(0f, tween(COMPLETION_FADE_MS.toInt(), easing = FocusGlowEasing))
    }
    Box(modifier = Modifier.graphicsLayer { this.alpha = alpha.value }) { content() }
}

/** Drift to bottom (design decision 1): about 300 ms, ease-in-out. */
private const val DRIFT_MS = WallAnimations.MEDIUM

private class DriftState {
    var offset: Animatable<IntOffset, AnimationVector2D>? = null
    var target: IntOffset = IntOffset.Zero
}

/**
 * When a row's place in its column changes (a task completing and dropping to Completed, or the
 * rows below a completed task closing the gap), it glides from where it was drawn to its new
 * place instead of jumping. The first placement snaps, so opening a folder is unchanged. Only the
 * drawing position moves: the layout, and so the focus-follow scroll after it settles, see the
 * final place.
 *
 * The position is read inside the placement block, after the parent has placed the row, so the
 * first frame at a new place is already drawn at the old one (no one-frame flash).
 */
private fun Modifier.driftPlacement(): Modifier = composed {
    val scope = rememberCoroutineScope()
    val state = remember { DriftState() }
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            val target = coordinates?.positionInParent()?.round()
            if (target == null) {
                placeable.place(0, 0)
                return@layout
            }
            val anim = state.offset ?: Animatable(target, IntOffset.VectorConverter).also {
                state.offset = it
                state.target = target
            }
            if (target != state.target) {
                state.target = target
                scope.launch { anim.animateTo(target, tween(DRIFT_MS, easing = FocusGlowEasing)) }
            }
            val shift = anim.value - target
            // On a layer, so a drifting row moves a layer offset rather than re-recording the column.
            if (shift == IntOffset.Zero) placeable.place(0, 0) else placeable.placeWithLayer(shift.x, shift.y)
        }
    }
}
