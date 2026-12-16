package com.example.todowallapp.data.repository

import android.accounts.Account
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import java.time.LocalDate

/** What completing a task found: the task as Google now has it, and whether it was already done. */
data class CompleteOutcome(val task: Task, val wasAlreadyCompleted: Boolean)

/**
 * Google Tasks operations the app uses. [GoogleTasksRepository] is the real implementation;
 * the interface exists so tests can supply a fake.
 *
 * Every call returns a [Result] and is safe to call from the main thread. Calls made before
 * [initialize] fail with an [IllegalStateException].
 */
interface TasksRepository {

    /** Points the repository at the account whose tasks it reads and writes. */
    fun initialize(account: Account?)

    suspend fun getTaskLists(): Result<List<TaskList>>

    suspend fun getTasks(taskListId: String): Result<List<Task>>

    suspend fun completeTask(taskListId: String, taskId: String): Result<Task>

    /**
     * Completes the task and also says whether Google already had it completed when it was read,
     * which is what a second screen finds when the first has just ticked it off. The default
     * cannot tell and reports it as open; [GoogleTasksRepository] reads the real status.
     */
    suspend fun completeTaskChecked(taskListId: String, taskId: String): Result<CompleteOutcome> =
        completeTask(taskListId, taskId).map { CompleteOutcome(it, wasAlreadyCompleted = false) }

    suspend fun uncompleteTask(taskListId: String, taskId: String): Result<Task>

    /** Sets the due date of a task, or clears it when [dueDate] is null. */
    suspend fun updateTaskDueDate(
        taskListId: String,
        taskId: String,
        dueDate: LocalDate?
    ): Result<Task>

    suspend fun deleteTask(taskListId: String, taskId: String): Result<Unit>

    suspend fun createTaskList(title: String): Result<TaskList>

    suspend fun createTask(
        taskListId: String,
        title: String,
        dueDate: LocalDate? = null,
        parentId: String? = null,
        notes: String? = null
    ): Result<Task>

    /**
     * Moves a task after [previousTaskId], or to the first position when that is null, among the
     * subtasks of [parentTaskId]. Google moves the task to the top level when no parent is given,
     * so a subtask must pass its own parent to stay a subtask.
     */
    suspend fun moveTask(
        taskListId: String,
        taskId: String,
        previousTaskId: String? = null,
        parentTaskId: String? = null
    ): Result<Task>

    /** Replaces only the notes field, for metadata changes such as priority or recurrence. */
    suspend fun updateTaskNotes(
        taskListId: String,
        taskId: String,
        notes: String
    ): Result<Task>

    /** Replaces only the title. */
    suspend fun updateTaskTitle(
        taskListId: String,
        taskId: String,
        title: String
    ): Result<Task>

    /**
     * Moves a task (with its subtasks) to the top of another list. Google gives the task a new
     * id in some cases, so callers should use the id of the returned task from here on.
     */
    suspend fun moveTaskToList(
        fromListId: String,
        taskId: String,
        toListId: String
    ): Result<Task>
}
