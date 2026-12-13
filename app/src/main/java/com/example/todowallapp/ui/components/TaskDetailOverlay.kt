package com.example.todowallapp.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.ui.screens.SubtaskProgress
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.Spacing
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val DetailDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")
private val DetailTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")

@Composable
fun TaskDetailOverlay(
    visible: Boolean,
    task: Task?,
    listName: String,
    modifier: Modifier = Modifier,
    subtaskProgress: SubtaskProgress? = null,
    scheduledTime: LocalDateTime? = null,
    // Passed in by the wall so encoder rotation can scroll the notes.
    scrollState: ScrollState = rememberScrollState(),
    onDismiss: () -> Unit
) {
    if (!visible || task == null) return

    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.extraLarge
    val rowShape = MaterialTheme.shapes.medium

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.scrim)
            .clickable(onClick = onDismiss)
            .padding(Spacing.l)
    ) {
        Column(
            modifier = modifier
                .align(Alignment.Center)
                .widthIn(min = 320.dp, max = 500.dp)
                .background(colors.surfaceElevated, shape)
                .border(1.dp, colors.borderColor, shape)
                .semantics { dialog() }
                .padding(Spacing.xl)
        ) {
            // Title
            Text(
                text = "Task details",
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = Spacing.xs)
            )

            Text(
                text = task.title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = Spacing.xs)
            )

            // Notes (scrollable)
            if (!task.cleanNotes.isNullOrBlank()) {
                HorizontalDivider(
                    color = colors.dividerColor,
                    modifier = Modifier.padding(vertical = Spacing.s)
                )
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(scrollState)
                ) {
                    Text(
                        text = task.cleanNotes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        overflow = TextOverflow.Visible
                    )
                }
            }

            HorizontalDivider(
                color = colors.dividerColor,
                modifier = Modifier.padding(vertical = Spacing.s)
            )

            // Metadata rows
            Column {
                // Due date
                if (task.dueDate != null) {
                    val dueLabel = formatDueLabel(task.dueDate)
                    DetailMetadataRow(
                        icon = Icons.Outlined.CalendarToday,
                        label = "Due: $dueLabel"
                    )
                    Spacer(modifier = Modifier.height(Spacing.s))
                }

                // Priority
                if (task.priority != TaskPriority.NORMAL) {
                    val priorityLabel = when (task.priority) {
                        TaskPriority.HIGH -> "High"
                        TaskPriority.MEDIUM -> "Medium"
                        TaskPriority.NORMAL -> "Normal"
                    }
                    DetailMetadataRow(
                        icon = Icons.Outlined.Circle,
                        label = "Priority: $priorityLabel"
                    )
                    Spacer(modifier = Modifier.height(Spacing.s))
                }

                // Recurrence
                if (task.recurrenceRule != null) {
                    DetailMetadataRow(
                        icon = Icons.Outlined.Repeat,
                        label = task.recurrenceRule.toHumanReadable()
                    )
                    Spacer(modifier = Modifier.height(Spacing.s))
                }

                // List name
                DetailMetadataRow(
                    icon = Icons.Outlined.Folder,
                    label = "List: $listName"
                )

                // Subtask progress
                if (subtaskProgress?.hasSubtasks == true) {
                    Spacer(modifier = Modifier.height(Spacing.s))
                    DetailMetadataRow(
                        icon = Icons.Outlined.Checklist,
                        label = "Subtasks: ${subtaskProgress.completed}/${subtaskProgress.total} done"
                    )
                }

                // Scheduled time
                if (scheduledTime != null) {
                    Spacer(modifier = Modifier.height(Spacing.s))
                    val timeLabel = "${scheduledTime.toLocalDate().format(DetailDateFormatter)} at ${scheduledTime.format(DetailTimeFormatter)}"
                    DetailMetadataRow(
                        icon = Icons.Outlined.Schedule,
                        label = "Scheduled: $timeLabel"
                    )
                }
            }

            Spacer(modifier = Modifier.height(Spacing.l))

            // Close: the only action here, so it always carries the selected-row styling
            // and the encoder click closes. Rotation scrolls the notes above instead.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(rowShape)
                    .background(colors.accentPrimary.copy(alpha = 0.14f))
                    .border(1.dp, colors.accentPrimary, rowShape)
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = Spacing.l, vertical = Spacing.m),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Close",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DetailMetadataRow(icon: ImageVector, label: String) {
    val colors = LocalWallColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(Spacing.s))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatDueLabel(dueDate: LocalDate): String {
    val today = LocalDate.now()
    val days = ChronoUnit.DAYS.between(today, dueDate)
    return when {
        days < -1 -> "${-days} days overdue"
        days == -1L -> "Yesterday (overdue)"
        days == 0L -> "Today"
        days == 1L -> "Tomorrow"
        days <= 7 -> "In $days days"
        else -> dueDate.format(DetailDateFormatter)
    }
}
