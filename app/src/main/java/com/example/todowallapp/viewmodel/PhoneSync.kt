package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.isPurchasesList
import com.example.todowallapp.data.model.Task
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * The lists the phone shows after a refresh. A list whose tasks could not be read keeps the tasks
 * it had ([local]); one with nothing to keep is left out, never shown as empty. The same rule as
 * the wall's, so "Nothing due today" is never said about a list that just could not be read.
 * A task in [inFlightIds] (a tick or untick still saving, or one made after this fetch began) keeps its
 * copy from [local], so an older refresh cannot draw it back (see [InFlightChanges]).
 * Lists with open tasks come first, then by title. The Purchases list always comes last, and its
 * tasks keep their own order (needs, then wishes, then bought) rather than the normal one.
 * [queuedTicks] are purchase ticks still waiting to be sent (task id to wanted bought or not): see [applyQueuedTicks].
 */
internal fun buildPhoneLists(
    fetched: List<FetchedList>,
    local: List<TaskListWithTasks>,
    inFlightIds: Set<String> = emptySet(),
    today: LocalDate = LocalDate.now(),
    queuedTicks: Map<String, Boolean> = emptyMap()
): List<TaskListWithTasks> {
    val merged = applyQueuedTicks(
        keepInFlightTasks(mergeFetchedLists(fetched, local), local, inFlightIds),
        queuedTicks
    )
    return merged
        .map { list -> list.copy(tasks = sortTasksForList(list, today)) }
        .sortedWith(
            compareBy<TaskListWithTasks> { it.taskList.isPurchasesList() }
                .thenBy { it.tasks.none { task -> !task.isCompleted } }
                .thenBy { it.taskList.title.lowercase() }
        )
}

/**
 * Whether an automatic refresh should run now. Not while one is running, and not if the last good
 * one was within [minGapMillis], so coming back to the app does not refresh again straight after
 * a load that has just finished.
 */
internal fun shouldRefreshNow(
    lastGoodSyncMillis: Long?,
    nowMillis: Long,
    minGapMillis: Long,
    busy: Boolean
): Boolean {
    if (busy) return false
    if (lastGoodSyncMillis == null) return true
    return nowMillis - lastGoodSyncMillis >= minGapMillis
}

/**
 * The quiet line under the Today title when the last refresh did not load everything. [lastGoodTime]
 * is the clock time of the last refresh that did, already formatted, or null if none has yet.
 */
internal fun syncProblemLine(lastGoodTime: String?): String =
    if (lastGoodTime != null) {
        // "6:40 a.m." already ends in a full stop.
        "Couldn't update. Showing tasks from $lastGoodTime" + if (lastGoodTime.endsWith(".")) "" else "."
    } else {
        "Couldn't load your tasks yet. Check your connection and tap Refresh."
    }

/**
 * Shows every task in [queued] the way its waiting tick wants it (true = bought), whatever Google
 * returned, so a refresh cannot undo a tick that has not been sent yet. A task with no waiting tick,
 * or one that already matches, is left as it is.
 */
internal fun applyQueuedTicks(
    lists: List<TaskListWithTasks>,
    queued: Map<String, Boolean>,
    now: LocalDateTime = LocalDateTime.now()
): List<TaskListWithTasks> {
    if (queued.isEmpty()) return lists
    fun differs(task: Task): Boolean = queued[task.id]?.let { it != task.isCompleted } ?: false
    return lists.map { list ->
        if (list.tasks.none { differs(it) }) {
            list
        } else {
            list.copy(
                tasks = list.tasks.map { task ->
                    when {
                        !differs(task) -> task
                        queued[task.id] == true -> task.copy(isCompleted = true, completedAt = task.completedAt ?: now)
                        else -> task.copy(isCompleted = false, completedAt = null)
                    }
                }
            )
        }
    }
}

/**
 * [local] with the saved Purchases list added when [local] has no Purchases list of its own, so a load
 * that cannot read it still has something to show. Otherwise [local] unchanged.
 */
internal fun localWithCachedPurchases(
    local: List<TaskListWithTasks>,
    cached: TaskListWithTasks?
): List<TaskListWithTasks> =
    if (cached == null || local.any { it.taskList.isPurchasesList() }) local else local + cached
