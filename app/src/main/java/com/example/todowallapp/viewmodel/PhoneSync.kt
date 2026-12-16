package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.isPurchasesList
import java.time.LocalDate

/**
 * The lists the phone shows after a refresh. A list whose tasks could not be read keeps the tasks
 * it had ([local]); one with nothing to keep is left out, never shown as empty. The same rule as
 * the wall's, so "Nothing due today" is never said about a list that just could not be read.
 * A task in [inFlightIds] (a tick or untick still saving, or one made after this fetch began) keeps its
 * copy from [local], so an older refresh cannot draw it back (see [InFlightChanges]).
 * Lists with open tasks come first, then by title. The Purchases list always comes last, and its
 * tasks keep their own order (needs, then wishes, then bought) rather than the normal one.
 */
internal fun buildPhoneLists(
    fetched: List<FetchedList>,
    local: List<TaskListWithTasks>,
    inFlightIds: Set<String> = emptySet(),
    today: LocalDate = LocalDate.now()
): List<TaskListWithTasks> {
    val merged = keepInFlightTasks(mergeFetchedLists(fetched, local), local, inFlightIds)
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
