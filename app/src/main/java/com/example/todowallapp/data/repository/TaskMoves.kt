package com.example.todowallapp.data.repository

import android.util.Log
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskMetadata

private const val TAG = "TaskMoves"

/**
 * Moves a task to another list because the user asked for it in the app (the phone menu or a
 * voice command), and marks it "manually set" so the nightly purchase job never files it again.
 * Every user move goes through here, for any task and not only purchases.
 *
 * Returns the moved task as it stands now: with the new id Google may have given it, and with the
 * flag set. A failed move comes back as a failure and nothing else is written. If the move worked
 * but the notes write fails, the move still counts: the task is returned without the flag and the
 * failure is only logged, because the user has nothing to fix.
 */
suspend fun TasksRepository.moveTaskToListByUser(
    fromListId: String,
    taskId: String,
    toListId: String
): Result<Task> =
    moveTaskToList(fromListId, taskId, toListId).map { moved -> markManuallySet(moved, toListId, taskId) }

/**
 * Sets the manually-set tag on [moved], which now sits in [toListId], keeping every other tag and
 * the user's own notes. Writes nothing when the flag is already there. The notes are rebuilt from
 * [moved], which is what Google just returned, so no tag is lost.
 */
private suspend fun TasksRepository.markManuallySet(moved: Task, toListId: String, fallbackId: String): Task {
    if (moved.purchase.manuallySet) return moved
    val flagged = moved.purchase.copy(manuallySet = true)
    val notes = TaskMetadata.encode(
        moved.cleanNotes,
        moved.recurrenceRule,
        moved.priority,
        moved.preferredTime,
        flagged
    )
    val newId = moved.id.ifBlank { fallbackId }
    return updateTaskNotes(toListId, newId, notes).fold(
        onSuccess = { moved.copy(notes = notes, purchase = flagged) },
        onFailure = { error ->
            Log.w(TAG, "Moved task $newId but could not set its manually-set flag", error)
            moved
        }
    )
}
