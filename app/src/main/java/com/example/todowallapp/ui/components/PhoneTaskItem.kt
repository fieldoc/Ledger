package com.example.todowallapp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import com.example.todowallapp.data.model.TaskList
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.data.model.TaskUrgency
import com.example.todowallapp.data.model.purchaseSupportingText
import com.example.todowallapp.data.model.purchaseTitleText
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.ui.theme.WallAnimations
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Width of the status-circle slot and of each indent step, so circles and connecting lines line up. */
internal val TaskTouchTarget = 48.dp
private val RowMinHeight = 56.dp
private val StatusCircleSize = 22.dp
private val StatusCheckSize = 14.dp
private val StatusRingWidth = 1.5.dp
private val ConnectorWidth = 2.dp
private val MarkerIconSize = 16.dp

/** Where the divider under a task row at [depth] starts, so it begins past that row's status circle. */
internal fun taskDividerInset(depth: Int = 0): Dp = Spacing.xs + TaskTouchTarget * (depth + 1)

/**
 * One task as a row inside a grouped block, used by Today and by the list page.
 *
 * Only the leading checkbox (a 48 dp target) ticks the task off or back on. Tapping the rest of the
 * row opens the title to its full length or folds it back to two lines, and does nothing else. The ⋮
 * menu, also opened by a long press on the row, holds Rename, Move to list (top-level tasks only, from
 * [edits]) and Delete, which goes through a confirm dialog. Subtasks at [depth] > 0 are indented
 * under their parent with a thin line on the left.
 *
 * The supporting line shows [listName] (with a colour dot) and [parentTitle] on Today, or the notes
 * when [showNotes] is set on the list page.
 *
 * A task in the Purchases list is drawn with [isPurchase]: its title carries the quantity (" × 2"), and
 * the supporting line gives its category, "Ordered" while it is ordered, then its spec. An open one also
 * gets "Mark ordered" or "Not ordered yet" in the ⋮ menu, which calls [onSetPurchaseOrdered]. Any purchase,
 * open or bought, gets "Edit" at the top of it when [onEditPurchase] is given.
 * [linkedPurchaseLabel] (such as "2 things to buy") is a second quiet line for a task that purchases
 * are waiting on.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhoneTaskItem(
    task: Task,
    onToggle: (Task) -> Unit,
    onDelete: (Task) -> Unit,
    modifier: Modifier = Modifier,
    depth: Int = 0,
    listName: String? = null,
    parentTitle: String? = null,
    showNotes: Boolean = false,
    edits: PhoneTaskEdits = PhoneTaskEdits.None,
    isPurchase: Boolean = false,
    onSetPurchaseOrdered: ((Task, Boolean) -> Unit)? = null,
    onEditPurchase: ((Task) -> Unit)? = null,
    linkedPurchaseLabel: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    // Rows are skipped when their task hasn't changed, so the date they compare against has to
    // move on at midnight by itself.
    val today by rememberTodayDate()
    val urgency = remember(task.id, task.dueDate, task.isCompleted, today) { task.getUrgencyLevel(today) }
    var confirmDelete by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var choosingList by remember { mutableStateOf(false) }
    var expanded by rememberSaveable(task.id) { mutableStateOf(false) }
    val connectorColour = scheme.outlineVariant
    // A subtask stays with its parent, so only a top-level task can go to another list.
    val moveTargets = if (task.parentId == null) edits.otherListsFor(task) else emptyList()
    val menuActions = buildList {
        // Any purchase, open or bought, can be edited by hand (need or wish, quantity, category, project).
        if (isPurchase && onEditPurchase != null) add(MenuAction("Edit", Icons.Outlined.Edit) { onEditPurchase(task) })
        // An open purchase can be marked ordered (or not ordered yet) from the same menu.
        if (isPurchase && !task.isCompleted && onSetPurchaseOrdered != null) {
            val label = if (task.purchase.ordered) "Not ordered yet" else "Mark ordered"
            add(MenuAction(label, Icons.Outlined.LocalShipping) { onSetPurchaseOrdered(task, !task.purchase.ordered) })
        }
        if (edits.canRename) add(MenuAction("Rename", Icons.Outlined.Edit) { renaming = true })
        if (moveTargets.isNotEmpty()) add(MenuAction("Move to list", Icons.Outlined.FolderOpen) { choosingList = true })
        add(MenuAction("Delete", Icons.Outlined.Delete, destructive = true) { confirmDelete = true })
    }

    val supporting: String? = when {
        isPurchase -> purchaseSupportingText(task)
        listName != null -> listOfNotNull(listName, parentTitle?.let { "part of $it" }).joinToString(" · ")
        showNotes && !task.isCompleted -> task.cleanNotes?.takeIf { it.isNotBlank() }
        else -> null
    }

    AnimatedTaskCompletion(task = task, modifier = modifier.fillMaxWidth()) { checkmarkAlpha, contentAlpha ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = RowMinHeight)
                .drawBehind {
                    val stroke = ConnectorWidth.toPx()
                    for (level in 0 until depth) {
                        val x = (Spacing.xs + TaskTouchTarget * level + TaskTouchTarget / 2).toPx()
                        drawLine(connectorColour, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
                    }
                }
                // The row itself only opens or folds the title, with a normal ripple.
                .combinedClickable(
                    onClickLabel = if (expanded) "Show less of the title" else "Show the whole title",
                    onLongClickLabel = "Task options",
                    onLongClick = { menuOpen = true },
                    onClick = { expanded = !expanded },
                )
                .padding(start = Spacing.xs + TaskTouchTarget * depth, end = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The checkbox is the only thing that completes or restores the task.
            Box(
                Modifier
                    .size(TaskTouchTarget)
                    .clip(CircleShape)
                    .toggleable(
                        value = task.isCompleted,
                        role = Role.Checkbox,
                        onValueChange = { onToggle(task) },
                    )
                    .semantics { contentDescription = task.title },
                contentAlignment = Alignment.Center,
            ) {
                StatusCircle(isCompleted = task.isCompleted, urgency = urgency, checkmarkAlpha = checkmarkAlpha)
            }
            // No fade on the text: a completed title stays at full onSurfaceVariant so it reads at 4.5:1 or better.
            Column(
                Modifier
                    .weight(1f)
                    .padding(vertical = Spacing.s),
            ) {
                Text(
                    text = if (isPurchase) purchaseTitleText(task.title, task.purchase.quantity) else task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (task.isCompleted) scheme.onSurfaceVariant else scheme.onSurface,
                    textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (supporting != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (listName != null) {
                            ListDot(listName, size = 8.dp)
                            Spacer(Modifier.width(Spacing.xs))
                        }
                        Text(
                            text = supporting,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (linkedPurchaseLabel != null && !task.isCompleted) {
                    Text(
                        text = linkedPurchaseLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TaskMarkers(task = task, today = today, modifier = Modifier.alpha(contentAlpha))
            CardMenu(open = menuOpen, onOpenChange = { menuOpen = it }, actions = menuActions)
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete task?",
            text = "\"${task.title}\" will be deleted from Google Tasks.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                onDelete(task)
            },
            onDismiss = { confirmDelete = false },
        )
    }

    if (renaming) {
        TextEntryDialog(
            title = "Rename task",
            label = "Title",
            initial = task.title,
            onDismiss = { renaming = false },
            onSave = { title ->
                renaming = false
                if (title != task.title) edits.onRename(task, title)
            },
        )
    }

    if (choosingList) {
        MoveToListDialog(
            lists = moveTargets,
            onDismiss = { choosingList = false },
            onPick = { list ->
                choosingList = false
                edits.onMove(task, list.id)
            },
        )
    }
}

/**
 * What a task row's menu can do besides delete. [otherListsFor] gives the lists a task could
 * move to (every list but its own). [None] leaves just Delete.
 */
class PhoneTaskEdits(
    val otherListsFor: (Task) -> List<TaskList>,
    val onRename: (Task, String) -> Unit,
    val onMove: (Task, String) -> Unit,
    val canRename: Boolean = true,
) {
    companion object {
        val None = PhoneTaskEdits(
            otherListsFor = { emptyList() },
            onRename = { _, _ -> },
            onMove = { _, _ -> },
            canRename = false,
        )
    }
}

/** Picks the list a task moves to. Tapping a list moves it at once; Cancel leaves it. */
@Composable
private fun MoveToListDialog(lists: List<TaskList>, onDismiss: () -> Unit, onPick: (TaskList) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move to list") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                lists.forEach { list ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = RowMinHeight)
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onPick(list) }
                            .padding(horizontal = Spacing.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ListDot(list.title, size = 8.dp)
                        Spacer(Modifier.width(Spacing.s))
                        Text(list.title, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * The leading circle: a neutral outline (amber when overdue or due today), and once done a quiet
 * neutral disc with a tick. Coral is kept for the main action and the selected state, not for done tasks.
 */
@Composable
internal fun StatusCircle(isCompleted: Boolean, urgency: TaskUrgency, checkmarkAlpha: Float) {
    val scheme = MaterialTheme.colorScheme
    val wall = LocalWallColors.current
    val ring = when {
        isCompleted -> scheme.outlineVariant
        urgency == TaskUrgency.OVERDUE -> wall.urgencyOverdue
        urgency == TaskUrgency.DUE_TODAY -> wall.urgencyDueToday
        else -> scheme.outline
    }
    val fill by animateColorAsState(
        targetValue = if (isCompleted) scheme.surfaceContainerHighest else Color.Transparent,
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM),
        label = "phoneStatusFill",
    )
    Box(
        modifier = Modifier
            .size(StatusCircleSize)
            .clip(CircleShape)
            .background(fill)
            .border(StatusRingWidth, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (isCompleted) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier
                    .size(StatusCheckSize)
                    .alpha(checkmarkAlpha),
            )
        }
    }
}

/** The small things on the right: a flag for high priority, a repeat mark, and the due label. */
@Composable
private fun TaskMarkers(task: Task, today: LocalDate, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val showFlag = task.priority == TaskPriority.HIGH && !task.isCompleted
    val showRepeat = task.recurrenceRule != null
    val due = task.dueDate?.takeIf { !task.isCompleted }
    if (!showFlag && !showRepeat && due == null) return
    Row(
        modifier = modifier.padding(start = Spacing.s),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showFlag) {
            Icon(
                Icons.Outlined.Flag,
                contentDescription = "High priority",
                tint = scheme.tertiary,
                modifier = Modifier.size(MarkerIconSize),
            )
        }
        if (showRepeat) {
            Icon(
                Icons.Outlined.Repeat,
                contentDescription = "Repeats",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(MarkerIconSize),
            )
        }
        if (due != null) DueLabel(due, today)
    }
}

/** "Overdue" and "Today" as pills; other dates in the same words the wall uses (Tomorrow, 3d, Dec 18). */
@Composable
private fun DueLabel(dueDate: LocalDate, today: LocalDate) {
    val days = ChronoUnit.DAYS.between(today, dueDate)
    when {
        days < 0 -> Pill("Overdue")
        days == 0L -> Pill("Today")
        else -> Text(
            text = when {
                days == 1L -> "Tomorrow"
                days <= 7 -> "${days}d"
                else -> dueDate.format(MonthDayFormatter)
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Today's date, updated just after each midnight while the composable is shown. */
@Composable
private fun rememberTodayDate(): State<LocalDate> = produceState(LocalDate.now()) {
    while (true) {
        val now = java.time.LocalDateTime.now()
        val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay()
        delay(java.time.Duration.between(now, nextMidnight).toMillis() + 1_000L)
        value = LocalDate.now()
    }
}
