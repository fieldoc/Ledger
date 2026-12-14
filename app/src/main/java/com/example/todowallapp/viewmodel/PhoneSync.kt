package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.sortTasksForDisplay

/**
 * The lists the phone shows after a refresh. A list whose tasks could not be read keeps the tasks
 * it had ([local]); one with nothing to keep is left out, never shown as empty. The same rule as
 * the wall's, so "Nothing due today" is never said about a list that just could not be read.
 * Lists with open tasks come first, then by title.
 */
internal fun buildPhoneLists(
    fetched: List<FetchedList>,
    local: List<TaskListWithTasks>
): List<TaskListWithTasks> {
    val sorted = fetched.map { list -> list.copy(tasks = list.tasks?.let { sortTasksForDisplay(it) }) }
    return mergeFetchedLists(sorted, local)
        .sortedWith(
            compareBy<TaskListWithTasks> { it.tasks.none { task -> !task.isCompleted } }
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
