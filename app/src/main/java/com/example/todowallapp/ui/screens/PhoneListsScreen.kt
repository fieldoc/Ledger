package com.example.todowallapp.ui.screens

import com.example.todowallapp.ui.components.PhoneTaskEdits

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.PurchaseCount
import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.isPurchasesList
import com.example.todowallapp.data.model.purchaseCountsByList
import com.example.todowallapp.data.model.purchaseCountsByTask
import com.example.todowallapp.data.model.purchaseLabel
import com.example.todowallapp.ui.components.CollapsibleSection
import com.example.todowallapp.ui.components.EmptyState
import com.example.todowallapp.ui.components.GroupDivider
import com.example.todowallapp.ui.components.GroupedRow
import com.example.todowallapp.ui.components.ListDot
import com.example.todowallapp.ui.components.PhonePurchaseEditSheet
import com.example.todowallapp.ui.components.PhoneTaskItem
import com.example.todowallapp.ui.components.ScreenTitle
import com.example.todowallapp.ui.components.taskDividerInset
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.viewmodel.purchaseCategoryChoices

private val ListDotSize = 10.dp
private val ListRowMinHeight = 64.dp
/** The divider under a list row starts past the colour dot, in line with the title. */
private val ListRowDividerInset = Spacing.l + ListDotSize + Spacing.m

/** One task in a list page, with how deep it sits under its parents. */
internal data class TaskRow(val task: Task, val depth: Int)

/**
 * Lays a list's tasks out as a tree, keeping the order they arrive in (the ViewModel sorts them).
 * Returns the open part (open top-level tasks with all their subtasks, open subtasks first) and the
 * completed part (completed top-level tasks with their subtasks). A subtask whose parent is missing
 * is treated as top-level.
 */
internal fun buildTaskTree(tasks: List<Task>): Pair<List<TaskRow>, List<TaskRow>> {
    val ids = tasks.mapTo(HashSet()) { it.id }
    val childrenOf = tasks.filter { it.parentId != null && it.parentId in ids }.groupBy { it.parentId }
    val roots = tasks.filter { it.parentId == null || it.parentId !in ids }
    val seen = HashSet<String>()

    fun walk(task: Task, depth: Int, out: MutableList<TaskRow>) {
        if (!seen.add(task.id)) return
        out += TaskRow(task, depth)
        val kids = childrenOf[task.id].orEmpty()
        (kids.filter { !it.isCompleted } + kids.filter { it.isCompleted }).forEach { walk(it, depth + 1, out) }
    }

    val open = mutableListOf<TaskRow>()
    val done = mutableListOf<TaskRow>()
    roots.filter { !it.isCompleted }.forEach { walk(it, 0, open) }
    roots.filter { it.isCompleted }.forEach { walk(it, 0, done) }
    return open to done
}

/**
 * Splits the open rows of the Purchases list into needs and wishes, keeping their order. A subtask
 * goes with its top-level parent; a top-level row with no purchase mark is a need.
 */
internal fun splitPurchaseRows(openRows: List<TaskRow>): Pair<List<TaskRow>, List<TaskRow>> {
    val needs = mutableListOf<TaskRow>()
    val wishes = mutableListOf<TaskRow>()
    var inWishes = false
    for (row in openRows) {
        if (row.depth == 0) inWishes = row.task.purchase.kind == PurchaseKind.WISH
        (if (inWishes) wishes else needs) += row
    }
    return needs to wishes
}

/**
 * The Lists tab: every list as a row, or, when [openList] is set, that list's own page.
 * [PhoneRoot] owns which list is open: Back, or tapping the Lists tab again, closes it. The overview and
 * each list page keep their own scroll position while the app is open.
 */
@Composable
fun PhoneListsScreen(
    taskLists: List<TaskListWithTasks>,
    openList: TaskListWithTasks?,
    onOpenList: (String) -> Unit,
    onCloseList: () -> Unit,
    onTaskToggle: (Task) -> Unit,
    onDeleteTask: (Task) -> Unit,
    taskEdits: PhoneTaskEdits = PhoneTaskEdits.None,
    modifier: Modifier = Modifier,
    onSetPurchaseOrdered: (Task, Boolean) -> Unit = { _, _ -> },
    onUpdatePurchaseDetails: (Task, PurchaseInfo) -> Unit = { _, _ -> },
    trip: TripSession = TripSession(),
    onTripChange: (TripSession) -> Unit = {},
    queuedTickCount: Int = 0,
    purchasesCachedAtMillis: Long? = null,
    isOnline: Boolean = true,
    onSetPurchasesBought: (List<Task>, Boolean) -> Unit = { _, _ -> },
) {
    val pages = rememberSaveableStateHolder()
    val tripShowing = openList != null && openList.taskList.isPurchasesList() && trip.open
    // Counted once per change to the lists, never per row.
    val countsByTask = remember(taskLists) { purchaseCountsByTask(taskLists) }
    val countsByList = remember(taskLists) { purchaseCountsByList(taskLists) }
    pages.SaveableStateProvider(
        if (tripShowing) "trip" else openList?.taskList?.id?.let { "list_$it" } ?: "overview"
    ) {
        if (openList != null && tripShowing) {
            PhoneStoreTripScreen(
                purchasesList = openList,
                allLists = taskLists,
                session = trip,
                onSessionChange = onTripChange,
                queuedTickCount = queuedTickCount,
                cachedAtMillis = purchasesCachedAtMillis,
                isOnline = isOnline,
                onSetBought = onSetPurchasesBought,
                onBack = { onTripChange(TripSession()) },
                modifier = modifier,
            )
        } else if (openList != null) {
            ListPage(
                list = openList,
                allLists = taskLists,
                purchaseCountsByTask = countsByTask,
                onBack = onCloseList,
                onTaskToggle = onTaskToggle,
                onDeleteTask = onDeleteTask,
                taskEdits = taskEdits,
                onSetPurchaseOrdered = onSetPurchaseOrdered,
                onUpdatePurchaseDetails = onUpdatePurchaseDetails,
                onOpenTrip = { onTripChange(TripSession(open = true)) },
                queuedTickCount = queuedTickCount,
                cachedAtMillis = purchasesCachedAtMillis,
                isOnline = isOnline,
                modifier = modifier,
            )
        } else {
            ListsOverview(
                taskLists = taskLists,
                purchaseCountsByList = countsByList,
                onOpenList = onOpenList,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun ListsOverview(
    taskLists: List<TaskListWithTasks>,
    purchaseCountsByList: Map<String, PurchaseCount>,
    onOpenList: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val openTotal = taskLists.sumOf { list -> list.tasks.count { !it.isCompleted } }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = PhoneBottomClearance),
    ) {
        item(key = "title") {
            PhoneGutter { ScreenTitle("Lists", subtitle = countLabel(openTotal, "open task", "open tasks")) }
        }
        if (taskLists.isEmpty()) {
            item(key = "empty") {
                PhoneGutter {
                    EmptyState(
                        title = "No lists yet",
                        body = "Your Google Tasks lists show up here.",
                        icon = Icons.Outlined.Checklist,
                    )
                }
            }
        } else {
            item(key = "gap") { Spacer(Modifier.height(Spacing.s)) }
            itemsIndexed(taskLists, key = { _, list -> list.taskList.id }) { index, list ->
                GroupedRow(index = index, count = taskLists.size, dividerInset = ListRowDividerInset) {
                    ListRow(
                        list = list,
                        purchaseNote = purchaseCountsByList[list.taskList.id]?.let(::purchaseLabel),
                        onClick = { onOpenList(list.taskList.id) },
                    )
                }
            }
        }
    }
}

/**
 * A list: colour dot, title, a peek at its first open task, and how many are open. [purchaseNote]
 * (such as "2 things to buy") is one more quiet line when purchases are waiting on the whole list.
 */
@Composable
private fun ListRow(list: TaskListWithTasks, purchaseNote: String?, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val open = list.tasks.filter { !it.isCompleted }
    val peek = (open.firstOrNull { it.parentId == null } ?: open.firstOrNull())?.title ?: "All done"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ListRowMinHeight)
            .clickable(onClickLabel = "Open list", onClick = onClick)
            .padding(start = Spacing.l, end = Spacing.s, top = Spacing.m, bottom = Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ListDot(list.taskList.title, size = ListDotSize)
        Spacer(Modifier.width(Spacing.m))
        Column(Modifier.weight(1f)) {
            Text(
                list.taskList.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                peek,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (purchaseNote != null) {
                Text(
                    purchaseNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (open.isNotEmpty()) {
            Spacer(Modifier.width(Spacing.s))
            Text(open.size.toString(), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
        )
    }
}

/**
 * One list's page: every open task with its whole tree showing, then the completed ones folded away.
 *
 * The Purchases list reads differently. Its open needs come first (not ordered, then ordered), then
 * the open wishes folded under "Wishes", then the bought items folded under "Bought". Purchase rows
 * carry their quantity, category and order status, and the ⋮ menu offers Mark ordered.
 * [purchaseCountsByTask] gives a task that purchases wait on its quiet "things to buy" line.
 */
@Composable
private fun ListPage(
    list: TaskListWithTasks,
    allLists: List<TaskListWithTasks>,
    purchaseCountsByTask: Map<String, PurchaseCount>,
    onBack: () -> Unit,
    onTaskToggle: (Task) -> Unit,
    onDeleteTask: (Task) -> Unit,
    taskEdits: PhoneTaskEdits = PhoneTaskEdits.None,
    onSetPurchaseOrdered: (Task, Boolean) -> Unit,
    onUpdatePurchaseDetails: (Task, PurchaseInfo) -> Unit,
    onOpenTrip: () -> Unit,
    queuedTickCount: Int,
    cachedAtMillis: Long?,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isPurchases = list.taskList.isPurchasesList()
    val tree = remember(list.tasks) { buildTaskTree(list.tasks) }
    val completedRows = tree.second
    // Needs stay in the open block; for any other list there are no wishes and nothing changes.
    val split = remember(tree, isPurchases) {
        if (isPurchases) splitPurchaseRows(tree.first) else tree.first to emptyList()
    }
    val openRows = split.first
    val wishRows = split.second
    val openCount = list.tasks.count { !it.isCompleted }
    // The item whose edit sheet is open, looked up fresh each time so a refresh cannot leave a stale copy.
    var editingId by remember { mutableStateOf<String?>(null) }
    val editing = editingId?.let { id -> list.tasks.firstOrNull { it.id == id } }
    val categoryChoices = remember(list.tasks, isPurchases) {
        if (isPurchases) purchaseCategoryChoices(list.tasks) else emptyList()
    }

    // One row, drawn the same way in every block of the page.
    @Composable
    fun TaskRowContent(row: TaskRow, showNotes: Boolean) {
        PhoneTaskItem(
            task = row.task,
            onToggle = onTaskToggle,
            onDelete = onDeleteTask,
            edits = taskEdits,
            depth = row.depth,
            showNotes = showNotes,
            isPurchase = isPurchases,
            onSetPurchaseOrdered = if (isPurchases) onSetPurchaseOrdered else null,
            onEditPurchase = if (isPurchases) ({ task -> editingId = task.id }) else null,
            linkedPurchaseLabel = purchaseCountsByTask[row.task.id]?.let(::purchaseLabel),
        )
    }

    if (isPurchases && editing != null) {
        PhonePurchaseEditSheet(
            task = editing,
            categoryChoices = categoryChoices,
            lists = allLists,
            onSave = { edited ->
                onUpdatePurchaseDetails(editing, edited)
                editingId = null
            },
            onCancel = { editingId = null },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = PhoneBottomClearance),
    ) {
        item(key = "title") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.xs, end = Spacing.gutter, top = Spacing.s, bottom = Spacing.m),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Spacer(Modifier.width(Spacing.xs))
                Column(Modifier.weight(1f)) {
                    Text(
                        list.taskList.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = scheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // An empty or finished list says so once, in the body ("All done"), not "0 open" here too.
                    if (openCount > 0) {
                        Text(
                            "$openCount open",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (isPurchases) {
            if (list.tasks.isNotEmpty()) {
                item(key = "store_trip") {
                    PhoneGutter {
                        FilledTonalButton(onClick = onOpenTrip, modifier = Modifier.fillMaxWidth()) {
                            Text("Store trip")
                        }
                    }
                }
            }
            item(key = "purchase_status") {
                PhoneGutter {
                    PurchasesStatusLines(
                        queuedTickCount = queuedTickCount,
                        cachedAtMillis = cachedAtMillis,
                        isOnline = isOnline,
                        modifier = Modifier.padding(top = Spacing.s),
                    )
                }
            }
        }

        if (list.tasks.isEmpty()) {
            item(key = "empty") {
                PhoneGutter {
                    EmptyState(
                        title = if (isPurchases) "Nothing to buy" else "Nothing here",
                        body = if (isPurchases) {
                            "Say buy, pick up or order and it lands here."
                        } else {
                            "Tasks you add to this list show up here."
                        },
                        icon = Icons.Outlined.Checklist,
                    )
                }
            }
        } else if (openRows.isEmpty() && wishRows.isEmpty()) {
            item(key = "all_done") {
                PhoneGutter {
                    EmptyState(title = "All done", body = "Nothing open in this list.", icon = Icons.Outlined.TaskAlt)
                }
            }
        }

        itemsIndexed(openRows, key = { _, row -> "open_${row.task.id}" }) { index, row ->
            GroupedRow(index = index, count = openRows.size, dividerInset = taskDividerInset(row.depth)) {
                TaskRowContent(row, showNotes = true)
            }
        }

        if (wishRows.isNotEmpty()) {
            item(key = "wishes") {
                CollapsibleSection(
                    title = "Wishes",
                    summary = countLabel(wishRows.count { it.depth == 0 }, "wish", "wishes"),
                    modifier = Modifier.padding(start = Spacing.gutter, end = Spacing.gutter, top = Spacing.l),
                ) {
                    // A plain group here: CollapsibleSection already sits inside the gutter.
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .background(scheme.surfaceContainerLow),
                    ) {
                        wishRows.forEachIndexed { index, row ->
                            key(row.task.id) {
                                TaskRowContent(row, showNotes = true)
                                if (index < wishRows.size - 1) GroupDivider(taskDividerInset(row.depth))
                            }
                        }
                    }
                }
            }
        }

        if (completedRows.isNotEmpty()) {
            item(key = "completed") {
                CollapsibleSection(
                    title = if (isPurchases) "Bought" else "Completed",
                    summary = if (isPurchases) {
                        countLabel(completedRows.size, "item", "items")
                    } else {
                        countLabel(completedRows.size, "task", "tasks")
                    },
                    modifier = Modifier.padding(start = Spacing.gutter, end = Spacing.gutter, top = Spacing.l),
                ) {
                    // A plain group here: CollapsibleSection already sits inside the gutter.
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .background(scheme.surfaceContainerLow),
                    ) {
                        completedRows.forEachIndexed { index, row ->
                            key(row.task.id) {
                                TaskRowContent(row, showNotes = false)
                                if (index < completedRows.size - 1) GroupDivider(taskDividerInset(row.depth))
                            }
                        }
                    }
                }
            }
        }
    }
}
