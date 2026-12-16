package com.example.todowallapp.data.repository

import com.example.todowallapp.data.model.NightlyMove

/** How putting one of the nightly job's moves back turned out. */
sealed interface PutBackResult {
    /** The task is back in the list it came from, marked as set by hand so the job leaves it alone. */
    data object Done : PutBackResult

    /** Google no longer has the task (or the list): it was deleted or moved on since the night it was filed. */
    data object TaskGone : PutBackResult

    /** Anything else, such as no connection. The move can be tried again. */
    data class Failed(val error: Throwable) : PutBackResult
}

/**
 * Puts a move the nightly job made back: moves the task from where the job left it
 * ([NightlyMove.toListId]) to where it was ([NightlyMove.fromListId]) the way a move made by hand
 * is done, so it also gets the "manually set" flag and the job never files it again.
 */
suspend fun TasksRepository.putBack(move: NightlyMove): PutBackResult =
    moveTaskToListByUser(move.toListId, move.taskId, move.fromListId).fold(
        onSuccess = { PutBackResult.Done },
        onFailure = { error ->
            if (GoogleTasksRepository.isNotFound(error)) PutBackResult.TaskGone else PutBackResult.Failed(error)
        }
    )
