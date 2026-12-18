package com.example.todowallapp.capture

import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskMetadata
import com.example.todowallapp.data.repository.TasksRepository
import java.time.LocalDate

/**
 * What happened when a task was completed.
 *
 * @property serverTask the task as Google now has it.
 * @property nextCopy the next occurrence made for a repeating task, or null when none was due.
 * @property nextCopyError why the next occurrence could not be made. The task itself is still done.
 */
data class CompletionResult(
    val serverTask: Task,
    val nextCopy: Task? = null,
    val nextCopyError: Throwable? = null,
)

/**
 * What happened when a completion was undone.
 *
 * @property restored the task as Google now has it, open again.
 * @property nextCopyError why the copy made by the completion could not be deleted, so it is
 *   still there beside the restored task. Null when there was no copy or it is gone.
 */
data class UndoCompletionResult(
    val restored: Task,
    val nextCopyError: Throwable? = null,
)

/**
 * Completes [task] and, when it repeats, makes its next occurrence. This is the one place that
 * does both: the wall (tap, click and voice) and the phone (checkbox and voice) all come through
 * here, so a repeating task comes back however it was ticked off.
 *
 * The next occurrence is due from today by the task's rule, and carries the same repeat rule,
 * priority, preferred time and notes. Pass [makeNextCopy] false to end the series (the wall's
 * "skip occurrence"). A task that is already done never makes a copy, whether this screen shows
 * it done or Google does: a screen that has not synced yet may still show it open after another
 * screen ticked it off, and the answer from Google decides.
 *
 * Fails only when the completion itself fails. A failed copy is reported in
 * [CompletionResult.nextCopyError].
 */
suspend fun TasksRepository.completeWithNextCopy(
    taskListId: String,
    task: Task,
    makeNextCopy: Boolean = true,
    today: LocalDate = LocalDate.now(),
): Result<CompletionResult> {
    return completeTaskChecked(taskListId, task.id).map { outcome ->
        val serverTask = outcome.task
        val wasOpen = !task.isCompleted && !outcome.wasAlreadyCompleted
        val rule = task.recurrenceRule
        if (!makeNextCopy || !wasOpen || rule == null) {
            CompletionResult(serverTask)
        } else {
            val created = createTask(
                taskListId = taskListId,
                title = task.title,
                dueDate = rule.nextDueDate(today),
                parentId = task.parentId,
                notes = TaskMetadata.encode(
                    task.cleanNotes,
                    rule,
                    task.priority,
                    task.preferredTime,
                    // The next copy is a fresh purchase: it keeps the link, category and kind
                    // but has not been ordered yet.
                    task.purchase.copy(ordered = false)
                ).ifEmpty { null }
            )
            CompletionResult(
                serverTask = serverTask,
                nextCopy = created.getOrNull(),
                nextCopyError = created.exceptionOrNull()
            )
        }
    }
}

/**
 * Puts a completed task back to open and deletes the next occurrence its completion made
 * ([nextCopyId]), so undo leaves one task, not two. The copy is deleted only after the task is
 * restored, so a failed restore leaves the series as it was.
 *
 * Fails only when the restore fails. A copy that cannot be deleted is reported in
 * [UndoCompletionResult.nextCopyError].
 */
suspend fun TasksRepository.undoCompletionWithCopy(
    taskListId: String,
    taskId: String,
    nextCopyId: String?,
): Result<UndoCompletionResult> =
    uncompleteTask(taskListId, taskId).map { restored ->
        val deleteError = nextCopyId?.let { deleteTask(taskListId, it).exceptionOrNull() }
        UndoCompletionResult(restored, deleteError)
    }
