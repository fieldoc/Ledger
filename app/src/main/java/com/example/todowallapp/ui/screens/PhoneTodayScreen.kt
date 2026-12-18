package com.example.todowallapp.ui.screens

import com.example.todowallapp.data.model.isPurchasesList
import com.example.todowallapp.ui.components.PhoneTaskEdits

import com.example.todowallapp.viewmodel.syncProblemLine
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.LocalDateTime
import com.example.todowallapp.ui.components.rememberPhoneTimeFormat
import com.example.todowallapp.capture.todayScheduleEntries
import com.example.todowallapp.capture.ScheduleEntry
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.todowallapp.capture.repository.PendingCaptureRecord
import com.example.todowallapp.data.model.PurchaseCount
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.purchaseCountsByTask
import com.example.todowallapp.data.model.purchaseLabel
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.data.model.TaskUrgency
import com.example.todowallapp.ui.components.AppCard
import com.example.todowallapp.ui.components.ButtonIcon
import com.example.todowallapp.ui.components.CardKind
import com.example.todowallapp.ui.components.EmptyState
import com.example.todowallapp.ui.components.GroupedRow
import com.example.todowallapp.ui.components.IconLine
import com.example.todowallapp.ui.components.PhoneTaskItem
import com.example.todowallapp.ui.components.QuietActions
import com.example.todowallapp.ui.components.ScreenTitle
import com.example.todowallapp.ui.components.SectionHeader
import com.example.todowallapp.ui.components.computeNextAction
import com.example.todowallapp.ui.components.taskDividerInset
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.viewmodel.PhoneCaptureUiState
import kotlinx.coroutines.delay
import java.time.LocalDate

/** A task that is due, with where it lives: its list, and its parent's title when it is a subtask. */
internal data class TodayEntry(val task: Task, val listTitle: String, val parentTitle: String?)

internal data class TodaySections(
    val overdue: List<TodayEntry>,
    val dueToday: List<TodayEntry>,
    val comingUp: List<TodayEntry>,
) {
    val isEmpty: Boolean get() = overdue.isEmpty() && dueToday.isEmpty() && comingUp.isEmpty()
}

/**
 * Sorts every open task that has its own due date, across all lists, into overdue, due today and
 * coming up (the next two days). A parent is not pulled in because its subtask is due. Within a
 * section: due date, then priority, then title.
 */
internal fun buildTodaySections(lists: List<TaskListWithTasks>, today: LocalDate): TodaySections {
    val entries = lists.flatMap { list ->
        val titles = list.tasks.associate { it.id to it.title }
        list.tasks
            .filter { !it.isCompleted && it.dueDate != null }
            .map { task -> TodayEntry(task, list.taskList.title, task.parentId?.let { id -> titles[id] }) }
    }
    val order = compareBy<TodayEntry> { it.task.dueDate }
        .thenBy { priorityRank(it.task.priority) }
        .thenBy { it.task.title.lowercase() }
    fun pick(urgency: TaskUrgency) = entries.filter { it.task.getUrgencyLevel(today) == urgency }.sortedWith(order)
    return TodaySections(
        overdue = pick(TaskUrgency.OVERDUE),
        dueToday = pick(TaskUrgency.DUE_TODAY),
        comingUp = pick(TaskUrgency.DUE_SOON),
    )
}

private fun priorityRank(priority: TaskPriority): Int = when (priority) {
    TaskPriority.HIGH -> 0
    TaskPriority.MEDIUM -> 1
    TaskPriority.NORMAL -> 2
}

/** The clock time of an epoch-millisecond moment, in the phone's own 12 or 24 hour style. */
private fun clockTimeText(epochMillis: Long, format: DateTimeFormatter): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalTime().format(format)

/** "just now", "5 min ago", "3 h ago", "2 d ago". */
private fun agoText(thenMillis: Long, nowMillis: Long): String {
    val minutes = (nowMillis - thenMillis).coerceAtLeast(0L) / 60_000L
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 60 * 24 -> "${minutes / 60} h ago"
        else -> "${minutes / (60 * 24)} d ago"
    }
}

/**
 * The Today tab: what needs the user now, without opening a list. A way to add something, any
 * problem to look at, scans waiting to retry, then overdue, due today and coming up across all lists.
 * When nothing is due it still names one next thing to do.
 */
@Composable
fun PhoneTodayScreen(
    uiState: PhoneCaptureUiState,
    isOnline: Boolean,
    onTaskToggle: (Task) -> Unit,
    onDeleteTask: (Task) -> Unit,
    taskEdits: PhoneTaskEdits = PhoneTaskEdits.None,
    onRetryPendingCapture: (String) -> Unit,
    onRemovePendingCapture: (String) -> Unit,
    onCameraClick: () -> Unit,
    onVoiceClick: () -> Unit,
    onPlanDayClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onSaveCaptureForRetry: () -> Unit,
    onDismissMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // Ticks once a minute so "Updated 5 min ago" and the date stay true on a phone left open.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            now = System.currentTimeMillis()
        }
    }
    val today = remember(now) { LocalDate.now() }
    val sections = remember(uiState.taskLists, today) { buildTodaySections(uiState.taskLists, today) }
    val nextUp = remember(uiState.taskLists) {
        computeNextAction(
            allTasks = uiState.taskLists.flatMap { list -> list.tasks.map { list.taskList.title to it } },
            subtaskCounts = emptyMap(),
        )
    }
    // Counted once per change to the lists, never per row.
    val purchaseCounts = remember(uiState.taskLists) { purchaseCountsByTask(uiState.taskLists) }
    val hasNoTasks = uiState.taskLists.all { it.tasks.isEmpty() }
    // Today's remaining events. The list is empty without calendar access, so the section hides.
    val schedule = remember(uiState.todayEvents, now) { todayScheduleEntries(uiState.todayEvents, LocalDateTime.now()) }
    val timeFormat = rememberPhoneTimeFormat()
    val busy = uiState.isLoading || uiState.isSyncing || uiState.isParsingCapture

    val date = DateUtils.formatDateTime(
        context,
        now,
        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR or DateUtils.FORMAT_ABBREV_ALL,
    )
    val lastSynced = uiState.lastSyncedAtMillis
    val subtitle = when {
        !isOnline -> "$date · Offline"
        lastSynced != null -> "$date · Updated ${agoText(lastSynced, now)}"
        else -> date
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = PhoneBottomClearance),
    ) {
        item(key = "title") {
            PhoneGutter {
                ScreenTitle("Today", subtitle = subtitle) {
                    IconButton(onClick = onRefreshClick, enabled = !busy) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                        }
                    }
                }
            }
        }

        if (uiState.lastSyncFailed) {
            item(key = "sync_problem") {
                PhoneGutter {
                    Text(
                        text = syncProblemLine(lastSynced?.let { clockTimeText(it, timeFormat) }),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = Spacing.s),
                    )
                }
            }
        }

        item(key = "capture") {
            PhoneGutter { CaptureCard(onVoiceClick = onVoiceClick, onCameraClick = onCameraClick, onPlanDayClick = onPlanDayClick) }
        }

        val error = uiState.error
        if (error != null) {
            item(key = "error") {
                PhoneGutter {
                    AppCard(kind = CardKind.Notice) {
                        IconLine(
                            icon = Icons.Outlined.Warning,
                            text = error,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        QuietActions {
                            TextButton(onClick = onSaveCaptureForRetry) { Text("Save for later") }
                            TextButton(onClick = onDismissMessage) { Text("Dismiss") }
                        }
                    }
                }
            }
        }

        if (schedule.isNotEmpty()) {
            item(key = "schedule_header") { PhoneGutter { SectionHeader("Today's schedule") } }
            itemsIndexed(schedule, key = { _, entry -> "schedule_${entry.eventId}" }) { index, entry ->
                GroupedRow(index = index, count = schedule.size, dividerInset = Spacing.l) {
                    ScheduleRow(entry, timeFormat)
                }
            }
        }

        if (uiState.pendingCaptures.isNotEmpty()) {
            item(key = "pending_header") {
                PhoneGutter { SectionHeader("Waiting to retry", count = uiState.pendingCaptures.size) }
            }
            items(uiState.pendingCaptures, key = { "pending_${it.id}" }) { pending ->
                PhoneGutter {
                    PendingCaptureCard(
                        pending = pending,
                        onRetry = { onRetryPendingCapture(pending.id) },
                        onDelete = { onRemovePendingCapture(pending.id) },
                    )
                }
            }
        }

        when {
            // While the first load runs, the spinner in the title is enough.
            hasNoTasks && uiState.isLoading -> Unit

            // The lists could not be read, so "No tasks yet" would not be true; the line above says so.
            hasNoTasks && uiState.lastSyncFailed -> Unit

            // Only the saved Purchases list is on screen: the other lists were never read, so
            // "Nothing due today" would not be true. The line above says the load failed.
            uiState.purchasesCachedAtMillis != null &&
                uiState.taskLists.all { it.taskList.isPurchasesList() } -> Unit

            hasNoTasks -> item(key = "empty") {
                PhoneGutter {
                    EmptyState(
                        title = "No tasks yet",
                        body = "Tap Speak to add your first one.",
                        icon = Icons.Outlined.Checklist,
                    )
                }
            }

            sections.isEmpty -> {
                item(key = "nothing_due") {
                    PhoneGutter {
                        EmptyState(
                            title = "Nothing due today",
                            body = "Everything else is under Lists.",
                            icon = Icons.Outlined.EventAvailable,
                        )
                    }
                }
                if (nextUp != null) {
                    item(key = "next_header") { PhoneGutter { SectionHeader("Next up") } }
                    item(key = "next_${nextUp.task.id}") {
                        GroupedRow(index = 0, count = 1, dividerInset = taskDividerInset()) {
                            PhoneTaskItem(
                                task = nextUp.task,
                                onToggle = onTaskToggle,
                                onDelete = onDeleteTask,
                                edits = taskEdits,
                                listName = nextUp.listName,
                                linkedPurchaseLabel = purchaseCounts[nextUp.task.id]?.let(::purchaseLabel),
                            )
                        }
                    }
                }
            }

            else -> {
                taskSection("Overdue", sections.overdue, purchaseCounts, onTaskToggle, onDeleteTask, taskEdits)
                taskSection("Due today", sections.dueToday, purchaseCounts, onTaskToggle, onDeleteTask, taskEdits)
                taskSection("Coming up", sections.comingUp, purchaseCounts, onTaskToggle, onDeleteTask, taskEdits)
            }
        }
    }
}

private fun LazyListScope.taskSection(
    title: String,
    entries: List<TodayEntry>,
    purchaseCounts: Map<String, PurchaseCount>,
    onTaskToggle: (Task) -> Unit,
    onDeleteTask: (Task) -> Unit,
    taskEdits: PhoneTaskEdits = PhoneTaskEdits.None,
) {
    if (entries.isEmpty()) return
    item(key = "header_$title") { PhoneGutter { SectionHeader(title, count = entries.size) } }
    itemsIndexed(entries, key = { _, entry -> "${title}_${entry.task.id}" }) { index, entry ->
        GroupedRow(index = index, count = entries.size, dividerInset = taskDividerInset()) {
            PhoneTaskItem(
                task = entry.task,
                onToggle = onTaskToggle,
                onDelete = onDeleteTask,
                edits = taskEdits,
                listName = entry.listTitle,
                parentTitle = entry.parentTitle,
                linkedPurchaseLabel = purchaseCounts[entry.task.id]?.let(::purchaseLabel),
            )
        }
    }
}

/** Speak or scan: the card's one filled button is Speak, Scan sits beside it as a tonal button. */
@Composable
private fun CaptureCard(onVoiceClick: () -> Unit, onCameraClick: () -> Unit, onPlanDayClick: () -> Unit) {
    AppCard {
        Text("Add something", style = MaterialTheme.typography.titleMedium)
        Text(
            "Say a task, or scan a handwritten list.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.m))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Button(onClick = onVoiceClick, modifier = Modifier.weight(1f)) {
                ButtonIcon(Icons.Outlined.Mic)
                Text("Speak")
            }
            FilledTonalButton(onClick = onCameraClick, modifier = Modifier.weight(1f)) {
                ButtonIcon(Icons.Outlined.DocumentScanner)
                Text("Scan")
            }
        }
        QuietActions {
            TextButton(onClick = onPlanDayClick) {
                ButtonIcon(Icons.Outlined.EventAvailable)
                Text("Plan my day")
            }
        }
    }
}

/** One event of today's schedule: its start time (or "All day") and its title. */
@Composable
private fun ScheduleRow(entry: ScheduleEntry, timeFormat: DateTimeFormatter) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.l, vertical = Spacing.m),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Text(
            text = entry.start?.format(timeFormat) ?: "All day",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // Grows to fit "10:30 p.m." (Canadian style) instead of wrapping onto two lines.
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.widthIn(min = Spacing.xxl * 2),
        )
        Text(
            text = entry.title,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** A scan that failed to read, kept on the phone until it is retried or deleted. */
@Composable
private fun PendingCaptureCard(pending: PendingCaptureRecord, onRetry: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val label = if (pending.createdAtEpochMs > 0L) {
        "Scan from " + DateUtils.formatDateTime(
            context,
            pending.createdAtEpochMs,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_NO_YEAR or DateUtils.FORMAT_ABBREV_ALL,
        )
    } else {
        "Scan ${pending.id.take(8)}"
    }
    AppCard {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        pending.lastError?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        QuietActions {
            TextButton(onClick = onDelete) { Text("Delete") }
            TextButton(onClick = onRetry) { Text("Retry") }
        }
    }
}
