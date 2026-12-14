package com.example.todowallapp.capture.repository

import com.example.todowallapp.capture.model.CaptureCommitFailure
import com.example.todowallapp.capture.model.CaptureCommitSummary
import com.example.todowallapp.capture.model.ListTarget
import com.example.todowallapp.capture.model.ParsedCapture
import com.example.todowallapp.capture.model.ParsedListDraft
import com.example.todowallapp.capture.model.ParsedTaskDraft
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

interface TaskCommitGateway {
    suspend fun createTaskList(title: String): Result<TaskList>
    suspend fun createTask(
        taskListId: String,
        title: String,
        dueDateIso: java.time.LocalDate?,
        parentId: String?
    ): Result<Task>
}

class CaptureCommitOrchestrator(
    private val gateway: TaskCommitGateway,
    private val routingResolver: ListRoutingResolver = ListRoutingResolver(),
    private val operationTimeoutMs: Long = 15_000L
) {

    /**
     * Saves every list and task. A create that fails or takes longer than the timeout is
     * recorded as a failure, never thrown, so the summary always comes back. What did not save is
     * in [CaptureCommitSummary.unsaved], ready to put back on the draft: a list that was made
     * already points at its new id, so trying again does not make it twice.
     */
    suspend fun commit(
        parsedCapture: ParsedCapture,
        existingLists: List<ExistingListRef>
    ): CaptureCommitSummary {
        val routedCapture = routingResolver.resolve(parsedCapture, existingLists)
        val createdListTitles = mutableListOf<String>()
        val failures = mutableListOf<CaptureCommitFailure>()
        val unsavedLists = mutableListOf<ParsedListDraft>()
        var createdTasksCount = 0

        for (listDraft in routedCapture.lists) {
            val listId = when (listDraft.target) {
                ListTarget.EXISTING -> listDraft.existingListId
                ListTarget.NEW_LIST -> null
            } ?: run {
                val listResult = withTimeoutOrFailure { gateway.createTaskList(listDraft.name) }
                listResult.fold(
                    onSuccess = { created ->
                        createdListTitles += created.title
                        created.id
                    },
                    onFailure = { error ->
                        failures += CaptureCommitFailure(
                            listName = listDraft.name,
                            taskTitle = null,
                            reason = "Failed to create list: ${error.message ?: error.javaClass.simpleName}"
                        )
                        null
                    }
                )
            }

            if (listId == null) {
                // The list was not made, so none of its tasks were tried: all of it comes back.
                if (listDraft.tasks.isNotEmpty()) unsavedLists += listDraft
                continue
            }

            val unsavedTasks = mutableListOf<ParsedTaskDraft>()
            for (task in listDraft.tasks) {
                createdTasksCount += createTaskRecursively(
                    taskListId = listId,
                    listName = listDraft.name,
                    task = task,
                    parentId = null,
                    failures = failures,
                    unsaved = unsavedTasks
                )
            }
            if (unsavedTasks.isNotEmpty()) {
                unsavedLists += listDraft.copy(
                    target = ListTarget.EXISTING,
                    existingListId = listId,
                    tasks = unsavedTasks
                )
            }
        }

        return CaptureCommitSummary(
            createdLists = createdListTitles,
            createdTasksCount = createdTasksCount,
            failures = failures,
            unsaved = unsavedLists
        )
    }

    /**
     * Runs [block] under the operation timeout. Running out of time becomes an ordinary
     * failure result: a timeout is a cancellation, and left to escape it would end the whole
     * commit without a summary.
     */
    private suspend fun <T> withTimeoutOrFailure(block: suspend () -> Result<T>): Result<T> =
        try {
            withTimeout(operationTimeoutMs) { block() }
        } catch (timeout: TimeoutCancellationException) {
            Result.failure(RuntimeException("Google took too long to answer."))
        }

    /**
     * Saves [task], then its subtasks. Whatever fails goes into [failures] and, with its own
     * subtasks, into [unsaved]. A subtask whose parent saved but which failed itself comes back
     * as a task of its own, because a draft cannot say "under a task that already exists".
     */
    private suspend fun createTaskRecursively(
        taskListId: String,
        listName: String,
        task: ParsedTaskDraft,
        parentId: String?,
        failures: MutableList<CaptureCommitFailure>,
        unsaved: MutableList<ParsedTaskDraft>
    ): Int {
        val createdTask = withTimeoutOrFailure {
            gateway.createTask(
                taskListId = taskListId,
                title = task.title,
                dueDateIso = task.dueDate,
                parentId = parentId
            )
        }.getOrElse { error ->
            failures += CaptureCommitFailure(
                listName = listName,
                taskTitle = task.title,
                reason = error.message ?: error.javaClass.simpleName
            )
            unsaved += task
            return 0
        }

        var createdCount = 1
        task.subtasks.forEach { child ->
            createdCount += createTaskRecursively(
                taskListId = taskListId,
                listName = listName,
                task = child,
                parentId = createdTask.id,
                failures = failures,
                unsaved = unsaved
            )
        }
        return createdCount
    }
}
