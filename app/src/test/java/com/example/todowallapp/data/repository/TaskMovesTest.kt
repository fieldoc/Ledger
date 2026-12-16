package com.example.todowallapp.data.repository

import android.accounts.Account
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskMetadata
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

/** A task as Google returns it: the raw notes, with the tags decoded the way the repository does. */
private fun taskWithNotes(id: String, notes: String?): Task {
    val decoded = TaskMetadata.decode(notes)
    return Task(
        id = id,
        title = "Brake pads",
        notes = notes,
        recurrenceRule = decoded.recurrenceRule,
        priority = decoded.priority,
        cleanNotes = decoded.cleanNotes,
        preferredTime = decoded.preferredTime,
        purchase = decoded.purchase
    )
}

private class MoveFake(private val movedNotes: String?, private val movedId: String) : TasksRepository {
    val moves = mutableListOf<Triple<String, String, String>>()
    val notesWrites = mutableListOf<Triple<String, String, String>>()
    var failMove: Throwable? = null
    var failNotes: Throwable? = null

    override fun initialize(account: Account?) = Unit
    override suspend fun getTaskLists(): Result<List<TaskList>> = Result.success(emptyList())
    override suspend fun getTasks(taskListId: String): Result<List<Task>> = Result.success(emptyList())
    override suspend fun completeTask(taskListId: String, taskId: String): Result<Task> =
        Result.success(Task(id = taskId, title = ""))
    override suspend fun uncompleteTask(taskListId: String, taskId: String): Result<Task> =
        Result.success(Task(id = taskId, title = ""))
    override suspend fun updateTaskDueDate(taskListId: String, taskId: String, dueDate: LocalDate?): Result<Task> =
        Result.success(Task(id = taskId, title = ""))
    override suspend fun deleteTask(taskListId: String, taskId: String): Result<Unit> = Result.success(Unit)
    override suspend fun createTaskList(title: String): Result<TaskList> = Result.success(TaskList("l", title))
    override suspend fun createTask(
        taskListId: String,
        title: String,
        dueDate: LocalDate?,
        parentId: String?,
        notes: String?
    ): Result<Task> = Result.success(Task(id = "new", title = title))
    override suspend fun moveTask(
        taskListId: String,
        taskId: String,
        previousTaskId: String?,
        parentTaskId: String?
    ): Result<Task> = Result.success(Task(id = taskId, title = ""))
    override suspend fun updateTaskNotes(taskListId: String, taskId: String, notes: String): Result<Task> {
        failNotes?.let { return Result.failure(it) }
        notesWrites += Triple(taskListId, taskId, notes)
        return Result.success(taskWithNotes(taskId, notes))
    }
    override suspend fun updateTaskTitle(taskListId: String, taskId: String, title: String): Result<Task> =
        Result.success(Task(id = taskId, title = title))
    override suspend fun moveTaskToList(fromListId: String, taskId: String, toListId: String): Result<Task> {
        failMove?.let { return Result.failure(it) }
        moves += Triple(fromListId, taskId, toListId)
        return Result.success(taskWithNotes(movedId, movedNotes))
    }
}

class TaskMovesTest {

    @Test
    fun `a move by the user writes the manual flag on the moved task in its new list under its new id`() = runTest {
        val repo = MoveFake(movedNotes = null, movedId = "t1-new")

        val result = repo.moveTaskToListByUser("home", "t1", "work")

        assertEquals(listOf(Triple("home", "t1", "work")), repo.moves)
        assertEquals(listOf(Triple("work", "t1-new", "||MANUAL:1||")), repo.notesWrites)
        val moved = result.getOrThrow()
        assertEquals("t1-new", moved.id)
        assertTrue(moved.purchase.manuallySet)
        assertEquals("||MANUAL:1||", moved.notes)
    }

    @Test
    fun `the flag keeps the other tags and the users own notes`() = runTest {
        val notes = "||RECUR:weekly:1:MONDAY||||PRIORITY:high||||PREFERRED:morning||" +
            "||FOR:list:car:Car repair||||CAT:Hardware||||QTY:2||||PROCESSED:1||Ceramic ones, front axle"
        val repo = MoveFake(movedNotes = notes, movedId = "t1")

        val moved = repo.moveTaskToListByUser("purchases", "t1", "work").getOrThrow()

        val written = repo.notesWrites.single().third
        val decoded = TaskMetadata.decode(written)
        assertTrue(decoded.purchase.manuallySet)
        assertEquals("Ceramic ones, front axle", decoded.cleanNotes)
        assertEquals(TaskMetadata.decode(notes).recurrenceRule, decoded.recurrenceRule)
        assertEquals(TaskMetadata.decode(notes).priority, decoded.priority)
        assertEquals("morning", decoded.preferredTime)
        assertEquals("Hardware", decoded.purchase.category)
        assertEquals(2, decoded.purchase.quantity)
        assertTrue(decoded.purchase.processed)
        assertEquals(TaskMetadata.decode(notes).purchase.link, decoded.purchase.link)
        // The copy handed back for the screen matches what was written.
        assertEquals(written, moved.notes)
        assertEquals(decoded.purchase, moved.purchase)
    }

    @Test
    fun `an already flagged task gets no second write`() = runTest {
        val repo = MoveFake(movedNotes = "||CAT:Hardware||||MANUAL:1||", movedId = "t1")

        val moved = repo.moveTaskToListByUser("purchases", "t1", "work").getOrThrow()

        assertEquals(1, repo.moves.size)
        assertTrue(repo.notesWrites.isEmpty())
        assertTrue(moved.purchase.manuallySet)
    }

    @Test
    fun `a failed flag write leaves the move done`() = runTest {
        val repo = MoveFake(movedNotes = "Call first", movedId = "t1-new")
        repo.failNotes = IOException("offline")

        val result = repo.moveTaskToListByUser("home", "t1", "work")

        assertTrue(result.isSuccess)
        assertEquals(1, repo.moves.size)
        val moved = result.getOrThrow()
        assertEquals("t1-new", moved.id)
        assertFalse(moved.purchase.manuallySet)
        assertEquals("Call first", moved.notes)
    }

    @Test
    fun `a failed move comes back as a failure and writes nothing`() = runTest {
        val repo = MoveFake(movedNotes = null, movedId = "t1")
        repo.failMove = IOException("offline")

        val result = repo.moveTaskToListByUser("home", "t1", "work")

        assertTrue(result.isFailure)
        assertTrue(repo.notesWrites.isEmpty())
    }

    @Test
    fun `a blank id in the moved task falls back to the id that was asked for`() = runTest {
        val repo = MoveFake(movedNotes = null, movedId = "")

        repo.moveTaskToListByUser("home", "t1", "work")

        assertEquals(listOf(Triple("work", "t1", "||MANUAL:1||")), repo.notesWrites)
    }
}
