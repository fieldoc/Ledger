package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskFilter
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.data.model.TaskUrgency
import com.example.todowallapp.data.model.isPurchasesList
import com.example.todowallapp.data.model.orderPurchasesForDisplay
import com.example.todowallapp.data.model.sortTasksForDisplay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/*
 * Pure list, filter, timing and cycling logic pulled out of TaskWallViewModel so it can be
 * unit tested without Android. Nothing here reads the clock: callers pass `today` or the base
 * time, so a test can pin it.
 */

/** Durations the promotion draft cycles through, in minutes. */
internal val PROMOTION_DURATION_OPTIONS_MINUTES = listOf(15, 30, 45, 60, 90, 120)

/** Index used when the draft's current duration is not one of the options (30 minutes). */
private const val FALLBACK_DURATION_INDEX = 1

/**
 * Replaces each task in [fresh] whose id is in [inFlightIds] with its copy from [local].
 *
 * A sync can fetch a task before a completion or un-completion reaches the server and land
 * after the optimistic update. Without this the task would flick back to its old state until
 * the API call returns. A task with no local copy keeps the fetched version.
 */
internal fun keepInFlightTasks(
    fresh: List<TaskListWithTasks>,
    local: List<TaskListWithTasks>,
    inFlightIds: Set<String>
): List<TaskListWithTasks> {
    if (inFlightIds.isEmpty()) return fresh
    val localById = local.asSequence()
        .flatMap { it.tasks.asSequence() }
        .filter { it.id in inFlightIds }
        .associateBy { it.id }
    if (localById.isEmpty()) return fresh
    return fresh.map { list ->
        list.copy(tasks = list.tasks.map { task -> localById[task.id] ?: task })
    }
}

/**
 * One list as fetched from Google. [tasks] is null when this list's own fetch failed, which is
 * not the same as a list with no tasks.
 */
internal data class FetchedList(val taskList: TaskList, val tasks: List<Task>?)

/**
 * Builds the lists to show after a sync. A list whose fetch failed keeps the tasks it had on the
 * wall ([local]); one with no copy to keep is left out rather than shown empty, so the wall never
 * says a folder has nothing in it when it just could not be read.
 */
internal fun mergeFetchedLists(
    fetched: List<FetchedList>,
    local: List<TaskListWithTasks>
): List<TaskListWithTasks> {
    val localById = local.associateBy { it.taskList.id }
    // A fetched task equal to the one already on the wall is replaced by that same object, so the
    // screen can tell nothing changed by identity as well as by value.
    val localTaskById = HashMap<String, Task>()
    for (list in local) for (task in list.tasks) localTaskById[task.id] = task
    return fetched.mapNotNull { list ->
        val tasks = list.tasks
        if (tasks != null) {
            TaskListWithTasks(
                taskList = list.taskList,
                tasks = tasks.map { task -> localTaskById[task.id]?.takeIf { it == task } ?: task }
            )
        } else {
            localById[list.taskList.id]?.copy(taskList = list.taskList)
        }
    }
}

/**
 * Takes out of [fresh] every task in [protectedIds] that is no longer in [local]: the user has
 * deleted it and the delete may not have reached Google yet, or the sync fetched it before it did.
 * A delete that failed puts the task back into [local], so it stays.
 */
internal fun dropRemovedTasks(
    fresh: List<TaskListWithTasks>,
    local: List<TaskListWithTasks>,
    protectedIds: Set<String>
): List<TaskListWithTasks> {
    if (protectedIds.isEmpty()) return fresh
    val localIds = local.asSequence().flatMap { it.tasks.asSequence() }.map { it.id }.toSet()
    val removed = protectedIds.filterNot { it in localIds }.toSet()
    if (removed.isEmpty()) return fresh
    return fresh.map { list -> list.copy(tasks = list.tasks.filterNot { it.id in removed }) }
}

/**
 * The tasks in [fresh] (server versions) in the order they have in [local]. Tasks [local] does
 * not have follow, in their fetched order. Used while a reorder is open or saving, so a sync
 * brings in new data without putting the tasks back where they were.
 */
internal fun preserveLocalOrder(fresh: List<Task>, local: List<Task>): List<Task> {
    val freshById = fresh.associateBy { it.id }
    // The wall sorts by Google position, and a reorder step changes the local positions
    // (see moveTaskOneStep), so the local position is kept as well as the local slot.
    val inLocalOrder = local.mapNotNull { localTask -> freshById[localTask.id]?.copy(position = localTask.position) }
    val localIds = local.asSequence().map { it.id }.toSet()
    return inLocalOrder + fresh.filter { it.id !in localIds }
}

/**
 * The open tasks shown beside [task] in its folder, in the order the wall shows them: an open
 * subtask of an open parent among that parent's open subtasks (by position), anything else among
 * the top-level rows (open parents, sorted for display, then subtasks whose parent is not open).
 * The Purchases list ([isPurchasesList]) sorts in its own order. Mirrors buildPendingTaskGroups
 * in TaskWallFocusModel.
 */
private fun shownSiblings(open: List<Task>, task: Task, today: LocalDate, isPurchasesList: Boolean): List<Task> {
    fun order(list: List<Task>): List<Task> =
        if (isPurchasesList) orderPurchasesForDisplay(list, today) else sortTasksForDisplay(list, today)
    val openIds = open.asSequence().map { it.id }.toSet()
    val parentId = task.parentId
    return if (parentId != null && parentId in openIds) {
        open.filter { it.parentId == parentId }.sortedBy { it.position }
    } else {
        order(open.filter { it.parentId == null }) +
            order(open.filter { it.parentId != null && it.parentId !in openIds })
    }
}

/**
 * One step of reorder mode: the open task [taskId] trades places with the open task shown next to
 * it ([direction] 1 is down, -1 is up). The wall orders tasks by urgency, priority and due date
 * before Google position, so the two swap their positions, which is what makes the move show.
 *
 * Returns [tasks] with the swap made, or null when the task cannot move that way: it is at the
 * end, or the neighbour is ahead of it for a reason a manual order cannot override (more urgent,
 * higher priority, an earlier due date), or the two have no positions to swap. In the Purchases
 * list ([isPurchasesList]) a need never passes a wish, nor a not-ordered item an ordered one.
 */
internal fun moveTaskOneStep(
    tasks: List<Task>,
    taskId: String,
    direction: Int,
    today: LocalDate,
    isPurchasesList: Boolean = false
): List<Task>? {
    val task = tasks.firstOrNull { it.id == taskId && !it.isCompleted } ?: return null
    val open = tasks.filter { !it.isCompleted }
    val before = shownSiblings(open, task, today, isPurchasesList)
    val at = before.indexOfFirst { it.id == taskId }
    val neighbour = before.getOrNull(at + direction) ?: return null
    if (neighbour.position == task.position) return null

    val swapped = tasks.map {
        when (it.id) {
            task.id -> it.copy(position = neighbour.position)
            neighbour.id -> it.copy(position = task.position)
            else -> it
        }
    }
    val movedTask = swapped.first { it.id == taskId }
    val after = shownSiblings(swapped.filter { !it.isCompleted }, movedTask, today, isPurchasesList)
    if (after.indexOfFirst { it.id == taskId } != at + direction) return null
    return if (isPurchasesList) orderPurchasesForDisplay(swapped, today) else sortTasksForDisplay(swapped, today)
}

/**
 * The task Google should place [taskId] straight after when a reorder is saved: the open task with
 * the same parent whose position comes last before the task's own (local) position, or null for
 * the top of its level. Only open tasks count, so the open order Google keeps is the one shown.
 */
internal fun previousOpenSibling(tasks: List<Task>, taskId: String): String? {
    val task = tasks.firstOrNull { it.id == taskId } ?: return null
    return tasks
        .filter {
            it.id != taskId && !it.isCompleted && it.parentId == task.parentId &&
                it.position.isNotBlank() && it.position < task.position
        }
        .maxByOrNull { it.position }
        ?.id
}

/**
 * Which tasks are marked "scheduled", with the id of their event and its start. [calendarIds] says
 * which calendar each event is in, so a load of one calendar never clears a mark that lives in another.
 */
internal data class ScheduledMarks(
    val eventIds: Map<String, String>,
    val startTimes: Map<String, LocalDateTime>,
    val calendarIds: Map<String, String> = emptyMap()
)

/**
 * Updates the "scheduled" marks after a calendar load that covered [rangeStart] to [rangeEnd].
 * Events found in the load set or replace their task's mark. A mark whose start falls inside the
 * range but whose task has no event in the load is dropped, because that event is gone (deleted,
 * or removed by a plan undo). A mark outside the range is kept: this load could not see it. So is
 * a mark whose event is in another calendar than [loadedCalendarId], the one this load read.
 * A mark with no calendar recorded counts as being in the loaded one. A null [loadedCalendarId]
 * makes no calendar distinction.
 */
internal fun reconcileScheduledMarks(
    current: ScheduledMarks,
    loaded: ScheduledMarks,
    rangeStart: LocalDate,
    rangeEnd: LocalDate,
    loadedCalendarId: String? = null
): ScheduledMarks {
    val eventIds = current.eventIds.toMutableMap()
    val startTimes = current.startTimes.toMutableMap()
    val calendarIds = current.calendarIds.toMutableMap()
    for (taskId in current.eventIds.keys) {
        if (taskId in loaded.eventIds) continue
        val markCalendarId = current.calendarIds[taskId]
        if (loadedCalendarId != null && markCalendarId != null && markCalendarId != loadedCalendarId) continue
        val start = current.startTimes[taskId]?.toLocalDate() ?: continue
        if (start >= rangeStart && start <= rangeEnd) {
            eventIds.remove(taskId)
            startTimes.remove(taskId)
            calendarIds.remove(taskId)
        }
    }
    eventIds.putAll(loaded.eventIds)
    startTimes.putAll(loaded.startTimes)
    calendarIds.putAll(loaded.calendarIds)
    return ScheduledMarks(eventIds, startTimes, calendarIds)
}

/**
 * The lists narrowed to the tasks in [matches] (the result of [filterTasks]), with lists left
 * empty by that removed. Used so an active filter chip shows only what it names.
 */
internal fun narrowTaskListsToMatches(
    lists: List<TaskListWithTasks>,
    matches: List<Pair<Task, String>>
): List<TaskListWithTasks> {
    val matchIds = matches.asSequence().map { it.first.id }.toSet()
    return lists
        .map { list -> list.copy(tasks = list.tasks.filter { it.id in matchIds }) }
        .filter { it.tasks.isNotEmpty() }
}

/**
 * The tasks of [list] in display order. The Purchases list has its own order (needs, then wishes,
 * then bought); every other list uses the normal one.
 */
internal fun sortTasksForList(list: TaskListWithTasks, today: LocalDate): List<Task> =
    if (list.taskList.isPurchasesList()) {
        orderPurchasesForDisplay(list.tasks, today)
    } else {
        sortTasksForDisplay(list.tasks, today)
    }

/** Sorts the tasks inside every list for display, then orders the lists themselves. */
internal fun normalizeTaskLists(
    taskLists: List<TaskListWithTasks>,
    today: LocalDate
): List<TaskListWithTasks> {
    return sortTaskListsByNearestDueDate(
        taskLists.map { listWithTasks ->
            listWithTasks.copy(tasks = sortTasksForList(listWithTasks, today))
        }
    )
}

/**
 * For a list whose order the user is changing (reorder mode open, or the move still saving or
 * just saved), keeps the order it has on the wall instead of the sorted one.
 */
internal fun keepReorderedLists(
    sorted: List<TaskListWithTasks>,
    local: List<TaskListWithTasks>,
    protectedIds: Set<String>,
    reorderingTaskId: String?
): List<TaskListWithTasks> {
    val keepOrderIds = local.asSequence()
        .filter { list ->
            orderKey(list.taskList.id) in protectedIds ||
                (reorderingTaskId != null && list.tasks.any { it.id == reorderingTaskId })
        }
        .map { it.taskList.id }
        .toSet()
    if (keepOrderIds.isEmpty()) return sorted
    val localById = local.associateBy { it.taskList.id }
    return sorted.map { list ->
        val localList = localById[list.taskList.id]
        if (list.taskList.id in keepOrderIds && localList != null) {
            list.copy(tasks = preserveLocalOrder(list.tasks, localList.tasks))
        } else {
            list
        }
    }
}

/**
 * Everything a sync does to what it fetched, in order: merge with the wall, keep changes still
 * saving, drop deletions still saving, sort, keep a list being reordered in its order, and reuse
 * the wall's own objects wherever nothing changed. Pure, so it can run on a background thread.
 */
internal fun buildSyncedLists(
    fetched: List<FetchedList>,
    local: List<TaskListWithTasks>,
    protectedIds: Set<String>,
    reorderingTaskId: String?,
    today: LocalDate
): List<TaskListWithTasks> {
    val withLocalChanges = dropRemovedTasks(
        fresh = keepInFlightTasks(
            fresh = mergeFetchedLists(fetched, local),
            local = local,
            inFlightIds = protectedIds
        ),
        local = local,
        protectedIds = protectedIds
    )
    val sorted = keepReorderedLists(
        normalizeTaskLists(withLocalChanges, today),
        local,
        protectedIds,
        reorderingTaskId
    )
    return reuseUnchangedLists(sorted, local)
}

/**
 * Swaps each list in [fresh] for the equal list already in [local], so a sync that changed nothing
 * in a list hands the screen the very same object.
 */
internal fun reuseUnchangedLists(
    fresh: List<TaskListWithTasks>,
    local: List<TaskListWithTasks>
): List<TaskListWithTasks> {
    if (local.isEmpty()) return fresh
    val localById = local.associateBy { it.taskList.id }
    return fresh.map { list -> localById[list.taskList.id]?.takeIf { it == list } ?: list }
}

/**
 * Replaces the task with [taskId] using [update] and re-sorts only the list that holds it, so
 * folder order stays stable during optimistic updates.
 *
 * @return the new lists, or null when no list contains the task.
 */
internal fun updateTaskAcrossLists(
    lists: List<TaskListWithTasks>,
    taskId: String,
    today: LocalDate,
    update: (Task) -> Task
): List<TaskListWithTasks>? {
    var changed = false
    val updatedLists = lists.map { listWithTasks ->
        val taskIndex = listWithTasks.tasks.indexOfFirst { it.id == taskId }
        if (taskIndex < 0) {
            listWithTasks
        } else {
            changed = true
            val updatedTasks = listWithTasks.tasks.toMutableList()
            updatedTasks[taskIndex] = update(updatedTasks[taskIndex])
            val updatedList = listWithTasks.copy(tasks = updatedTasks)
            updatedList.copy(tasks = sortTasksForList(updatedList, today))
        }
    }
    return updatedLists.takeIf { changed }
}

/**
 * Removes the task with [taskId] from whichever list holds it.
 *
 * @return the new lists, or null when no list contains the task.
 */
internal fun removeTaskAcrossLists(
    lists: List<TaskListWithTasks>,
    taskId: String
): List<TaskListWithTasks>? {
    var changed = false
    val updatedLists = lists.map { listWithTasks ->
        val updatedTasks = listWithTasks.tasks.filterNot { task -> task.id == taskId }
        if (updatedTasks.size == listWithTasks.tasks.size) {
            listWithTasks
        } else {
            changed = true
            listWithTasks.copy(tasks = updatedTasks)
        }
    }
    return updatedLists.takeIf { changed }
}

/**
 * Orders folders for the wall (design spec #4): the list whose nearest pending due date is
 * soonest comes first, lists with no pending due date follow, ordered by most recently
 * updated, and the API order breaks any remaining tie. The Purchases list always comes last,
 * whatever its due dates: it is reached on purpose, by scrolling down.
 */
internal fun sortTaskListsByNearestDueDate(
    taskLists: List<TaskListWithTasks>
): List<TaskListWithTasks> {
    data class IndexedList(
        val index: Int,
        val listWithTasks: TaskListWithTasks,
        val nearestPendingDueDate: LocalDate?,
        val isPurchases: Boolean
    )

    return taskLists
        .withIndex()
        .map { indexed ->
            IndexedList(
                index = indexed.index,
                listWithTasks = indexed.value,
                nearestPendingDueDate = indexed.value.tasks
                    .asSequence()
                    .filter { !it.isCompleted }
                    .mapNotNull { it.dueDate }
                    .minOrNull(),
                isPurchases = indexed.value.taskList.isPurchasesList()
            )
        }
        .sortedWith { first, second ->
            if (first.isPurchases != second.isPurchases) {
                return@sortedWith if (first.isPurchases) 1 else -1
            }
            val firstDue = first.nearestPendingDueDate
            val secondDue = second.nearestPendingDueDate

            when {
                firstDue != null && secondDue != null -> firstDue.compareTo(secondDue)
                firstDue != null -> -1
                secondDue != null -> 1
                else -> {
                    val updatedCompare = second.listWithTasks.taskList.updatedAt
                        .compareTo(first.listWithTasks.taskList.updatedAt)
                    if (updatedCompare != 0) updatedCompare else first.index.compareTo(second.index)
                }
            }
        }
        .map { it.listWithTasks }
}

/**
 * Pending tasks that match every active filter and any of the search words, paired with their
 * list title, across all lists. High priority first, then earliest due date.
 *
 * @param searchQuery the raw query; split on spaces and compared case-insensitively.
 */
internal fun filterTasks(
    allTaskLists: List<TaskListWithTasks>,
    searchQuery: String?,
    activeFilters: Set<TaskFilter>,
    today: LocalDate
): List<Pair<Task, String>> {
    val queryWords = searchQuery?.lowercase()?.split(" ")?.filter { it.isNotBlank() }

    return allTaskLists.flatMap { listWithTasks ->
        listWithTasks.tasks
            .filter { task -> matchesFilters(task, activeFilters, today) }
            .filter { task -> matchesQuery(task, queryWords) }
            .filter { !it.isCompleted }
            .map { task -> task to listWithTasks.taskList.title }
    }.sortedWith(
        compareBy<Pair<Task, String>> { (task, _) ->
            if (task.priority == TaskPriority.HIGH) 0
            else if (task.priority == TaskPriority.MEDIUM) 1
            else 2
        }.thenBy { (task, _) -> task.dueDate ?: LocalDate.MAX }
    )
}

/** True when the task satisfies every filter in [filters]; an empty set matches everything. */
internal fun matchesFilters(task: Task, filters: Set<TaskFilter>, today: LocalDate): Boolean {
    if (filters.isEmpty()) return true
    return filters.all { filter ->
        when (filter) {
            TaskFilter.OVERDUE -> task.getUrgencyLevel(today) == TaskUrgency.OVERDUE
            TaskFilter.DUE_TODAY -> task.getUrgencyLevel(today) == TaskUrgency.DUE_TODAY
            TaskFilter.DUE_THIS_WEEK ->
                task.dueDate != null && ChronoUnit.DAYS.between(today, task.dueDate) in 0..7
            TaskFilter.HIGH_PRIORITY ->
                task.priority == TaskPriority.HIGH || task.priority == TaskPriority.MEDIUM
            TaskFilter.RECURRING -> task.recurrenceRule != null
        }
    }
}

/**
 * True when any of [queryWords] (already lower case) appears in the title or notes. A null or
 * empty word list matches everything.
 */
internal fun matchesQuery(task: Task, queryWords: List<String>?): Boolean {
    if (queryWords.isNullOrEmpty()) return true
    val searchable = "${task.title} ${task.cleanNotes.orEmpty()}".lowercase()
    return queryWords.any { word -> word in searchable }
}

/** Rounds [base] up to the next :00, :15, :30 or :45, dropping seconds. */
internal fun nextQuarterHour(base: LocalDateTime): LocalDateTime {
    val truncated = base.withSecond(0).withNano(0)
    val remainder = truncated.minute % 15
    return if (remainder == 0) truncated else truncated.plusMinutes((15 - remainder).toLong())
}

/** The longest wait a run of failed syncs can add. A user interval longer than this is kept as is. */
internal const val MAX_FAILURE_BACKOFF_MS = 10 * 60_000L

/**
 * Wait before the next automatic sync: the user's interval doubled for each consecutive
 * failure (up to three doublings), but never more than [MAX_FAILURE_BACKOFF_MS], so a wall that
 * has been offline picks up again within ten minutes of the network coming back. An interval
 * already longer than that is not shortened.
 */
internal fun nextAutoSyncDelayMillis(syncIntervalMinutes: Int, consecutiveFailures: Int): Long {
    val baseDelay = syncIntervalMinutes * 60_000L
    val backoffMultiplier = 1L shl consecutiveFailures.coerceAtMost(3)
    return (baseDelay * backoffMultiplier).coerceAtMost(maxOf(baseDelay, MAX_FAILURE_BACKOFF_MS))
}

/**
 * Next promotion duration in [PROMOTION_DURATION_OPTIONS_MINUTES], wrapping at both ends. A
 * current value that is not an option counts as 30 minutes.
 */
internal fun cyclePromotionDuration(currentMinutes: Int, forward: Boolean): Int {
    val options = PROMOTION_DURATION_OPTIONS_MINUTES
    val currentIndex = options.indexOf(currentMinutes).takeIf { it >= 0 } ?: FALLBACK_DURATION_INDEX
    val nextIndex = if (forward) {
        (currentIndex + 1) % options.size
    } else {
        (currentIndex - 1 + options.size) % options.size
    }
    return options[nextIndex]
}

/**
 * Id of the next writable calendar after [currentId], wrapping at both ends. A current id that
 * is not writable counts as the first writable calendar. Null when none is writable.
 */
internal fun cycleWritableCalendarId(
    calendars: List<GoogleCalendar>,
    currentId: String,
    forward: Boolean
): String? {
    val writableCalendars = calendars.filter { it.isWritable }
    if (writableCalendars.isEmpty()) return null
    val currentIndex = writableCalendars.indexOfFirst { it.id == currentId }.takeIf { it >= 0 } ?: 0
    val nextIndex = if (forward) {
        (currentIndex + 1) % writableCalendars.size
    } else {
        (currentIndex - 1 + writableCalendars.size) % writableCalendars.size
    }
    return writableCalendars[nextIndex].id
}
