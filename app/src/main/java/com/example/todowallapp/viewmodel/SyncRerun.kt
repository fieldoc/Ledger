package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.TaskListWithTasks

/**
 * Remembers that a refresh was asked for while a sync was already running. That sync may have
 * read the lists before the change being refreshed (a voice add, say) was saved, so the caller
 * runs one more pass when it ends instead of dropping the request.
 *
 * Call it from one thread (the ViewModel's main thread); it holds no lock.
 */
internal class SyncRerun {
    private var requested = false

    /** A refresh was asked for while a pass was running. */
    fun request() {
        requested = true
    }

    /** True once if a request came in since the last call, and forgets it. */
    fun take(): Boolean {
        val wasRequested = requested
        requested = false
        return wasRequested
    }

    fun clear() {
        requested = false
    }
}

/**
 * Runs [pass], then runs it again (at most [maxExtraPasses] more times) for as long as a refresh
 * was requested during the pass and [canRun] still holds. Returns the last pass's result.
 */
internal suspend fun <T> runPassesWhileRequested(
    rerun: SyncRerun,
    maxExtraPasses: Int,
    canRun: () -> Boolean,
    pass: suspend () -> T
): T {
    rerun.clear()
    var result = pass()
    var extra = 0
    while (extra < maxExtraPasses && rerun.take() && canRun()) {
        extra++
        result = pass()
    }
    rerun.clear()
    return result
}

/**
 * Which task list stays selected after a sync has loaded [lists]. The list selected on screen
 * right now wins over [preferredId], the one read before the fetch began: the user may have
 * moved to another folder while the sync ran, and the sync must not move him back (voice adds
 * go to the selected list). [preferredId] is used when nothing valid is selected yet, and the
 * first list when neither exists.
 */
internal fun pickSelectedTaskListId(
    currentId: String?,
    preferredId: String?,
    lists: List<TaskListWithTasks>
): String? {
    fun exists(id: String?) = id != null && lists.any { it.taskList.id == id }
    return when {
        exists(currentId) -> currentId
        exists(preferredId) -> preferredId
        else -> lists.firstOrNull()?.taskList?.id
    }
}
