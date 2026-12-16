package com.example.todowallapp.capture

import android.accounts.Account
import com.example.todowallapp.data.model.RecurrenceFrequency
import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.data.repository.CompleteOutcome
import com.example.todowallapp.data.repository.TasksRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class TaskCompletionTest {

    private val repo = RecordingTasksRepository()
    private val today = LocalDate.of(2026, 12, 14)
    private val daily = RecurrenceRule(RecurrenceFrequency.DAILY, 1, null)

    private fun repeating(
        id: String = "t1",
        priority: TaskPriority = TaskPriority.HIGH,
        notes: String? = "Back garden too",
        preferredTime: String? = "morning",
    ) = Task(
        id = id,
        title = "Water the plants",
        recurrenceRule = daily,
        priority = priority,
        cleanNotes = notes,
        preferredTime = preferredTime,
        parentId = "p1"
    )

    @Test
    fun `a repeating task gets its next copy with the same rule, priority and notes`() = runTest {
        val result = repo.completeWithNextCopy("list", repeating(), today = today).getOrThrow()

        assertEquals(listOf("list" to "t1"), repo.completed)
        val made = repo.created.single()
        assertEquals("Water the plants", made.title)
        assertEquals(LocalDate.of(2026, 12, 15), made.dueDate)
        assertEquals("p1", made.parentId)
        assertEquals("||RECUR:daily:1:||||PRIORITY:high||||PREFERRED:morning||Back garden too", made.notes)
        assertEquals("copy-1", result.nextCopy?.id)
        assertNull(result.nextCopyError)
    }

    @Test
    fun `a task that does not repeat makes no copy`() = runTest {
        val result = repo.completeWithNextCopy("list", Task(id = "t1", title = "Once"), today = today).getOrThrow()

        assertTrue(repo.created.isEmpty())
        assertNull(result.nextCopy)
    }

    @Test
    fun `skip makes no copy even for a repeating task`() = runTest {
        repo.completeWithNextCopy("list", repeating(), makeNextCopy = false, today = today).getOrThrow()

        assertEquals(1, repo.completed.size)
        assertTrue(repo.created.isEmpty())
    }

    @Test
    fun `a task already done makes no copy`() = runTest {
        repo.completeWithNextCopy("list", repeating().copy(isCompleted = true), today = today).getOrThrow()

        assertTrue(repo.created.isEmpty())
    }

    @Test
    fun `a task Google already shows done makes no second copy, though this screen shows it open`() = runTest {
        repo.serverAlreadyDone = true

        val result = repo.completeWithNextCopy("list", repeating(), today = today).getOrThrow()

        assertTrue(repo.created.isEmpty())
        assertNull(result.nextCopy)
        assertNull(result.nextCopyError)
        assertTrue(result.serverTask.isCompleted)
    }

    @Test
    fun `a task Google shows open still makes its copy`() = runTest {
        repo.serverAlreadyDone = false

        val result = repo.completeWithNextCopy("list", repeating(), today = today).getOrThrow()

        assertEquals(1, repo.created.size)
        assertEquals("copy-1", result.nextCopy?.id)
    }

    @Test
    fun `a failed completion fails and makes no copy`() = runTest {
        val boom = IOException("offline")
        repo.failComplete = boom

        val result = repo.completeWithNextCopy("list", repeating(), today = today)

        assertSame(boom, result.exceptionOrNull())
        assertTrue(repo.created.isEmpty())
    }

    @Test
    fun `a failed copy still completes the task and reports the failure`() = runTest {
        val boom = IOException("create")
        repo.failCreate = boom

        val result = repo.completeWithNextCopy("list", repeating(), today = today).getOrThrow()

        assertEquals("t1", result.serverTask.id)
        assertNull(result.nextCopy)
        assertSame(boom, result.nextCopyError)
    }

    @Test
    fun `undo restores the task and deletes the copy the completion made`() = runTest {
        val done = repo.completeWithNextCopy("list", repeating(), today = today).getOrThrow()

        val undone = repo.undoCompletionWithCopy("list", "t1", done.nextCopy?.id).getOrThrow()

        assertEquals(listOf("list" to "t1"), repo.uncompleted)
        assertEquals(listOf("list" to "copy-1"), repo.deleted)
        assertNull(undone.nextCopyError)
    }

    @Test
    fun `undo of a task with no copy deletes nothing`() = runTest {
        repo.undoCompletionWithCopy("list", "t1", null).getOrThrow()

        assertTrue(repo.deleted.isEmpty())
    }

    @Test
    fun `a failed undo leaves the copy alone`() = runTest {
        repo.failUncomplete = IOException("offline")

        val result = repo.undoCompletionWithCopy("list", "t1", "copy-1")

        assertTrue(result.isFailure)
        assertTrue(repo.deleted.isEmpty())
    }

    @Test
    fun `a copy that cannot be deleted is reported but the task is restored`() = runTest {
        val boom = IOException("delete")
        repo.failDelete = boom

        val result = repo.undoCompletionWithCopy("list", "t1", "copy-1").getOrThrow()

        assertFalse(repo.uncompleted.isEmpty())
        assertSame(boom, result.nextCopyError)
    }

    @Test
    fun `voice completes a repeating task the same way`() = runTest {
        val executor = VoiceCommandExecutor(repo)

        val result = executor.complete(VoiceTarget("t1", "list"), repeating()).getOrThrow()

        assertEquals(1, repo.created.size)
        assertEquals("copy-1", result.nextCopy?.id)
    }

    @Test
    fun `voice without the task completes it and makes no copy`() = runTest {
        val executor = VoiceCommandExecutor(repo)

        executor.complete(VoiceTarget("t1", "list")).getOrThrow()

        assertEquals(1, repo.completed.size)
        assertTrue(repo.created.isEmpty())
    }

    private class Created(val title: String, val dueDate: LocalDate?, val parentId: String?, val notes: String?)

    private class RecordingTasksRepository : TasksRepository {
        val completed = mutableListOf<Pair<String, String>>()
        val uncompleted = mutableListOf<Pair<String, String>>()
        val deleted = mutableListOf<Pair<String, String>>()
        val created = mutableListOf<Created>()
        var failComplete: Throwable? = null
        var failUncomplete: Throwable? = null
        var failDelete: Throwable? = null
        var failCreate: Throwable? = null
        /** Google already shows the task done when the completion reads it (another screen got there first). */
        var serverAlreadyDone = false

        override fun initialize(account: Account?) = Unit
        override suspend fun getTaskLists(): Result<List<TaskList>> = Result.success(emptyList())
        override suspend fun getTasks(taskListId: String): Result<List<Task>> = Result.success(emptyList())

        override suspend fun completeTask(taskListId: String, taskId: String): Result<Task> {
            failComplete?.let { return Result.failure(it) }
            completed += taskListId to taskId
            return Result.success(Task(id = taskId, title = "", isCompleted = true))
        }

        override suspend fun completeTaskChecked(taskListId: String, taskId: String): Result<CompleteOutcome> {
            if (serverAlreadyDone) {
                return Result.success(CompleteOutcome(Task(id = taskId, title = "", isCompleted = true), true))
            }
            return completeTask(taskListId, taskId).map { CompleteOutcome(it, wasAlreadyCompleted = false) }
        }

        override suspend fun uncompleteTask(taskListId: String, taskId: String): Result<Task> {
            failUncomplete?.let { return Result.failure(it) }
            uncompleted += taskListId to taskId
            return Result.success(Task(id = taskId, title = ""))
        }

        override suspend fun updateTaskDueDate(taskListId: String, taskId: String, dueDate: LocalDate?): Result<Task> =
            Result.success(Task(id = taskId, title = ""))

        override suspend fun deleteTask(taskListId: String, taskId: String): Result<Unit> {
            failDelete?.let { return Result.failure(it) }
            deleted += taskListId to taskId
            return Result.success(Unit)
        }

        override suspend fun createTaskList(title: String): Result<TaskList> =
            Result.success(TaskList(id = "list-$title", title = title))

        override suspend fun createTask(
            taskListId: String,
            title: String,
            dueDate: LocalDate?,
            parentId: String?,
            notes: String?
        ): Result<Task> {
            failCreate?.let { return Result.failure(it) }
            created += Created(title, dueDate, parentId, notes)
            return Result.success(Task(id = "copy-${created.size}", title = title))
        }

        override suspend fun moveTask(taskListId: String, taskId: String, previousTaskId: String?, parentTaskId: String?): Result<Task> =
            Result.success(Task(id = taskId, title = ""))

        override suspend fun updateTaskNotes(taskListId: String, taskId: String, notes: String): Result<Task> =
            Result.success(Task(id = taskId, title = ""))
        override suspend fun updateTaskTitle(taskListId: String, taskId: String, title: String): Result<Task> =
            Result.success(Task(id = taskId, title = title))

        override suspend fun moveTaskToList(fromListId: String, taskId: String, toListId: String): Result<Task> =
            Result.success(Task(id = taskId, title = ""))
    }
}
