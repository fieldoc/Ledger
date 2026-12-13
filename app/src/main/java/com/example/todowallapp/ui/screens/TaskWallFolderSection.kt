package com.example.todowallapp.ui.screens

import com.example.todowallapp.ui.theme.LocalWallColors
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskUrgency
import com.example.todowallapp.ui.components.FocusGlowEasing
import com.example.todowallapp.ui.components.TaskItem
import com.example.todowallapp.ui.components.wallFocusGlow
import com.example.todowallapp.ui.components.rememberFocusFollowModifier
import com.example.todowallapp.ui.theme.WallAnimations
import com.example.todowallapp.ui.theme.WallShapes
import java.time.LocalDate
import java.time.LocalDateTime

private val FolderSectionShape = RoundedCornerShape(WallShapes.LargeCornerRadius.dp * 2)
private val FolderHeaderShape = RoundedCornerShape(WallShapes.LargeCornerRadius.dp)
private val ProgressBarShape = RoundedCornerShape(1.dp)

/** Folder bloom (design decision 4): about 300 ms ease-in-out, tasks fading rather than popping. */
private const val FOLDER_BLOOM_MS = WallAnimations.MEDIUM

@Composable
internal fun FolderSection(
    model: FolderSectionModel,
    isExpanded: Boolean,
    selectedFocusKey: String?,
    isAmbientMode: Boolean,
    scheduledTaskIds: Set<String>,
    scheduledTaskTimes: Map<String, LocalDateTime>,
    today: LocalDate,
    modifier: Modifier = Modifier,
    holdProgressFraction: Float = 0f,
    onHeaderClick: () -> Unit,
    onParentClick: (Task) -> Unit,
    onTaskToggle: (Task) -> Unit,
    onTaskLongClick: (Task) -> Unit = {},
    onOpenScheduledTask: (Task, LocalDateTime?) -> Unit = { _, _ -> }
) {
    val folderId = model.taskList.id
    val colors = LocalWallColors.current
    val sectionShape = FolderSectionShape
    val isHeaderSelected = selectedFocusKey == folderHeaderKey(folderId)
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

    val chevronRotation by animateFloatAsState(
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
    val headerFocusBorder by animateColorAsState(
        targetValue = if (isHeaderSelected && !isAmbientMode) colors.borderFocused else Color.Transparent,
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM, easing = FocusGlowEasing),
        label = "folderHeaderFocusBorder"
    )

    // Folder urgency edge: collapsed folder with overdue tasks
    val hasOverdue = !isExpanded && model.pendingGroups.any { group ->
        group.parent.getUrgencyLevel() == TaskUrgency.OVERDUE ||
            group.children.any { it.getUrgencyLevel() == TaskUrgency.OVERDUE }
    }

    // Progress bar: completion ratio
    val totalCount = model.pendingCount + model.completedCount
    val progressFraction = if (totalCount > 0) model.completedCount.toFloat() / totalCount else 0f
    val animatedProgress by animateFloatAsState(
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
                    .border(1.dp, headerFocusBorder, FolderHeaderShape)
                    .clickable(onClick = onHeaderClick)
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Text(
                        text = model.taskList.title.uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = when {
                            isAmbientMode -> colors.ambientText
                            isExpanded -> colors.accentPrimary
                            else -> colors.textSecondary
                        },
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    // Task count (10sp, textMuted)
                    Text(
                        text = "${model.pendingCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    // Expand indicator
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(MaterialTheme.shapes.extraSmall)
                            .background(colors.accentPrimary.copy(alpha = 0.08f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isExpanded) "\u25BE" else "\u25B8",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accentPrimary
                        )
                    }
                }
                if (!isAmbientMode) {
                    Icon(imageVector = Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = if (isExpanded) colors.accentPrimary else colors.textMuted, modifier = Modifier.size(28.dp).rotate(chevronRotation))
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
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction = animatedProgress)
                        .background(colors.accentSubtle.copy(alpha = 0.3f))
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(animationSpec = tween(FOLDER_BLOOM_MS, easing = FocusGlowEasing)) +
                    fadeIn(tween(FOLDER_BLOOM_MS, easing = FocusGlowEasing)),
                exit = shrinkVertically(animationSpec = tween(FOLDER_BLOOM_MS, easing = FocusGlowEasing)) +
                    fadeOut(tween(FOLDER_BLOOM_MS, easing = FocusGlowEasing))
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    model.pendingGroups.forEach { group ->
                        ParentChildGroup(group, folderId, selectedFocusKey, isAmbientMode, isExpanded, scheduledTaskIds, scheduledTaskTimes, today, holdProgressFraction, onParentClick, onTaskToggle, onTaskLongClick, onOpenScheduledTask)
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
                            val completedKey = taskFocusKey(folderId, completedTask.id)
                            TaskItem(
                                task = completedTask,
                                isSelected = selectedFocusKey == completedKey,
                                isChild = false,
                                isAmbientMode = isAmbientMode,
                                today = today,
                                onClick = { onTaskToggle(completedTask) },
                                onLongClick = { onTaskLongClick(completedTask) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ParentChildGroup(
    group: PendingTaskGroup,
    folderId: String,
    selectedFocusKey: String?,
    isAmbientMode: Boolean,
    isExpanded: Boolean,
    scheduledTaskIds: Set<String>,
    scheduledTaskTimes: Map<String, LocalDateTime>,
    today: LocalDate,
    holdProgressFraction: Float,
    onParentClick: (Task) -> Unit,
    onTaskToggle: (Task) -> Unit,
    onTaskLongClick: (Task) -> Unit = {},
    onOpenScheduledTask: (Task, LocalDateTime?) -> Unit = { _, _ -> }
) {
    val parentKey = taskFocusKey(folderId, group.parent.id)
    val shouldShowChildren = isExpanded && group.children.isNotEmpty()

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TaskItem(
            task = group.parent,
            isSelected = selectedFocusKey == parentKey,
            isChild = false,
            isAmbientMode = isAmbientMode,
            scheduledTaskIds = scheduledTaskIds,
            scheduledStartTime = scheduledTaskTimes[group.parent.id],
            isExpanded = shouldShowChildren,
            holdProgressFraction = if (selectedFocusKey == parentKey) holdProgressFraction else 0f,
            today = today,
            onClick = { onParentClick(group.parent) },
            onLongClick = { onTaskLongClick(group.parent) },
            onOpenScheduledSlot = {
                onOpenScheduledTask(group.parent, scheduledTaskTimes[group.parent.id])
            }
        )

        if (shouldShowChildren) {
            group.children.forEach { child ->
                val childKey = taskFocusKey(folderId, child.id)
                TaskItem(
                    task = child,
                    isSelected = selectedFocusKey == childKey,
                    isChild = true,
                    isAmbientMode = isAmbientMode,
                    scheduledTaskIds = scheduledTaskIds,
                    scheduledStartTime = scheduledTaskTimes[child.id],
                    holdProgressFraction = if (selectedFocusKey == childKey) holdProgressFraction else 0f,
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
