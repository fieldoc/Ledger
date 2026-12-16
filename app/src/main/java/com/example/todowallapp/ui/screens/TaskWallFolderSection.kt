package com.example.todowallapp.ui.screens

import com.example.todowallapp.ui.theme.LocalWallColors
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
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

private val FolderSectionShape = RoundedCornerShape(WallShapes.LargeCornerRadius.dp * 2)
private val FolderHeaderShape = RoundedCornerShape(WallShapes.LargeCornerRadius.dp)
private val ProgressBarShape = RoundedCornerShape(1.dp)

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
    onHeaderClick: () -> Unit,
    onParentClick: (Task) -> Unit,
    onTaskToggle: (Task) -> Unit,
    onTaskLongClick: (Task) -> Unit = {},
    onOpenScheduledTask: (Task, LocalDateTime?) -> Unit = { _, _ -> }
) {
    val folderId = model.taskList.id
    val isPurchasesFolder = model.taskList.isPurchasesList()
    val listPurchaseLabel = remember(listPurchaseCount) { listPurchaseCount?.let(::purchaseLabel) }
    val colors = LocalWallColors.current
    val sectionShape = FolderSectionShape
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
            .clip(sectionShape)
            .drawBehind { drawRect(sectionBackground) }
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
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(headerFocusFollowModifier)
                    // Same coral glow as a focused task card, so the encoder stop is unmistakable.
                    .wallFocusGlow(
                        focused = isHeaderSelected && !isAmbientMode,
                        cornerRadius = WallShapes.LargeCornerRadius.dp,
                        // The folder card clips 8 dp above the header, so keep the halo inside it.
                        spread = 10.dp
                    )
                    .clip(FolderHeaderShape)
                    .drawBehind { drawRect(headerFocusFill) }
                    // The 2 dp header border, drawn the way Modifier.border draws a simple rounded
                    // shape, but with the animated colour read in the draw phase.
                    .drawWithContent {
                        drawContent()
                        val strokeWidth = minOf(ceil(2.dp.toPx()), ceil(size.minDimension / 2f))
                        val half = strokeWidth / 2f
                        val radius = minOf(WallShapes.LargeCornerRadius.dp.toPx(), size.minDimension / 2f)
                        drawRoundRect(
                            color = headerFocusBorder.value,
                            topLeft = Offset(half, half),
                            size = Size(size.width - strokeWidth, size.height - strokeWidth),
                            cornerRadius = CornerRadius(maxOf(0f, radius - half)),
                            style = Stroke(strokeWidth)
                        )
                    }
                    .clickable(onClick = onHeaderClick)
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
                    .clip(ProgressBarShape)
                    .background(colors.borderColor)
            ) {
                // Width read in the draw phase, so the fill animates without recomposing the folder.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val fillWidth = (size.width * animatedProgress.value.coerceIn(0f, 1f)).roundToInt().toFloat()
                            drawRect(progressColor, size = Size(fillWidth, size.height))
                        }
                )
            }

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
                val bloomFade = bloomFadeAlpha()
                Column(modifier = Modifier.bloomFade(bloomFade).fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    // Rows are keyed by task id, so a row keeps its own animation state when the task
                    // above it completes, and a completed task's ripple plays on its own card.
                    model.pendingGroups.forEach { group ->
                        key(group.parent.id) {
                            ParentChildGroup(group, folderId, selectedFocusKey, isAmbientMode, isExpanded, scheduledTaskIds, scheduledTaskTimes, today, holdProgressFraction, onParentClick, onTaskToggle, onTaskLongClick, onOpenScheduledTask, isPurchasesFolder = isPurchasesFolder, purchaseCountsByTask = purchaseCountsByTask)
                        }
                    }

                    // Completed section divider + completed tasks
                    if (model.shownCompletedTasks.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                thickness = 1.dp,
                                color = colors.dividerColor
                            )
                            // A plain label, not an encoder stop: the encoder steps straight from
                            // the last open task to the first completed one.
                            Text(
                                text = "COMPLETED",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textMuted,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                thickness = 1.dp,
                                color = colors.dividerColor
                            )
                        }

                        model.shownCompletedTasks.forEach { completedTask ->
                            key(completedTask.id) {
                                CompletedTaskRow(
                                    task = completedTask,
                                    folderId = folderId,
                                    selectedFocusKey = selectedFocusKey,
                                    isAmbientMode = isAmbientMode,
                                    purchaseItem = isPurchasesFolder,
                                    today = today,
                                    onTaskToggle = onTaskToggle,
                                    onTaskLongClick = onTaskLongClick
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompletedTaskRow(
    task: Task,
    folderId: String,
    selectedFocusKey: State<String?>,
    isAmbientMode: Boolean,
    purchaseItem: Boolean,
    today: LocalDate,
    onTaskToggle: (Task) -> Unit,
    onTaskLongClick: (Task) -> Unit
) {
    val rowKey = remember(folderId, task.id) { taskFocusKey(folderId, task.id) }
    val isSelected by remember(rowKey, selectedFocusKey) { derivedStateOf { selectedFocusKey.value == rowKey } }
    TaskItem(
        task = task,
        isSelected = isSelected,
        isChild = false,
        isAmbientMode = isAmbientMode,
        purchaseItem = purchaseItem,
        today = today,
        onClick = { onTaskToggle(task) },
        onLongClick = { onTaskLongClick(task) }
    )
}

@Composable
internal fun ParentChildGroup(
    group: PendingTaskGroup,
    folderId: String,
    selectedFocusKey: State<String?>,
    isAmbientMode: Boolean,
    isExpanded: Boolean,
    scheduledTaskIds: Set<String>,
    scheduledTaskTimes: Map<String, LocalDateTime>,
    today: LocalDate,
    holdProgressFraction: Float,
    onParentClick: (Task) -> Unit,
    onTaskToggle: (Task) -> Unit,
    onTaskLongClick: (Task) -> Unit = {},
    onOpenScheduledTask: (Task, LocalDateTime?) -> Unit = { _, _ -> },
    isPurchasesFolder: Boolean = false,
    purchaseCountsByTask: Map<String, PurchaseCount> = emptyMap()
) {
    val parentKey = remember(folderId, group.parent.id) { taskFocusKey(folderId, group.parent.id) }
    val isParentSelected by remember(parentKey, selectedFocusKey) { derivedStateOf { selectedFocusKey.value == parentKey } }
    val shouldShowChildren = isExpanded && group.children.isNotEmpty()

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TaskItem(
            task = group.parent,
            isSelected = isParentSelected,
            isChild = false,
            isAmbientMode = isAmbientMode,
            scheduledTaskIds = scheduledTaskIds,
            scheduledStartTime = scheduledTaskTimes[group.parent.id],
            isExpanded = shouldShowChildren,
            holdProgressFraction = if (isParentSelected) holdProgressFraction else 0f,
            purchaseItem = isPurchasesFolder,
            linkedPurchaseLabel = purchaseCountsByTask[group.parent.id]?.let(::purchaseLabel),
            today = today,
            onClick = { onParentClick(group.parent) },
            onLongClick = { onTaskLongClick(group.parent) },
            onOpenScheduledSlot = {
                onOpenScheduledTask(group.parent, scheduledTaskTimes[group.parent.id])
            }
        )

        if (shouldShowChildren) {
            group.children.forEach { child ->
                key(child.id) {
                    val childKey = remember(folderId, child.id) { taskFocusKey(folderId, child.id) }
                    val isChildSelected by remember(childKey, selectedFocusKey) { derivedStateOf { selectedFocusKey.value == childKey } }
                    TaskItem(
                        task = child,
                        isSelected = isChildSelected,
                        isChild = true,
                        isAmbientMode = isAmbientMode,
                        scheduledTaskIds = scheduledTaskIds,
                        scheduledStartTime = scheduledTaskTimes[child.id],
                        holdProgressFraction = if (isChildSelected) holdProgressFraction else 0f,
                        purchaseItem = isPurchasesFolder,
                        linkedPurchaseLabel = purchaseCountsByTask[child.id]?.let(::purchaseLabel),
                        today = today,
                        modifier = Modifier.padding(start = 32.dp),
                        onClick = { onTaskToggle(child) },
                        onLongClick = { onTaskLongClick(child) },
                        onOpenScheduledSlot = {
                            onOpenScheduledTask(child, scheduledTaskTimes[child.id])
                        }
                    )
                }
            }
        }
    }
}
