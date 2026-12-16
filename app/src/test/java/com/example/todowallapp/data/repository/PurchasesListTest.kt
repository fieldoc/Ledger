package com.example.todowallapp.data.repository

import android.accounts.Account
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class PurchasesListTest {

    private val inbox = TaskList(id = "inbox", title = "Inbox")
    private val purchases = TaskList(id = "p1", title = "Purchases")

    // ── findPurchasesList ───────────────────────────────────────────────────

    @Test
    fun `find returns null when no list matches`() {
        assertNull(findPurchasesList(emptyList()))
        assertNull(findPurchasesList(listOf(inbox)))
    }

    @Test
    fun `find matches ignoring case and spaces`() {
        val odd = TaskList(id = "p2", title = "  purchases ")
        assertSame(odd, findPurchasesList(listOf(inbox, odd)))
    }

    @Test
    fun `find takes the first when two lists match`() {
        val second = TaskList(id = "p2", title = "PURCHASES")
        assertSame(purchases, findPurchasesList(listOf(inbox, purchases, second)))
    }

    // ── ensurePurchasesList ─────────────────────────────────────────────────

    @Test
    fun `ensure returns the existing list without creating one`() = runTest {
        val repo = FakeTasksRepository()
        val result = ensurePurchasesList(repo, listOf(inbox, purchases))
        assertSame(purchases, result.getOrNull())
        assertTrue(repo.createdLists.isEmpty())
    }

    @Test
    fun `ensure creates the list when it is missing`() = runTest {
        val repo = FakeTasksRepository()
        val result = ensurePurchasesList(repo, listOf(inbox))
        assertEquals("Purchases", result.getOrNull()?.title)
        assertEquals(listOf("Purchases"), repo.createdLists)
    }

    @Test
    fun `ensure creates the list when there are no lists at all`() = runTest {
        val repo = FakeTasksRepository()
        val result = ensurePurchasesList(repo, emptyList())
        assertTrue(result.isSuccess)
        assertEquals(listOf("Purchases"), repo.createdLists)
    }

    @Test
    fun `ensure returns a failed create as a failure`() = runTest {
        val repo = FakeTasksRepository().apply { failCreateList = IOException("offline") }
        val result = ensurePurchasesList(repo, listOf(inbox))
        assertTrue(result.isFailure)
        assertEquals("offline", result.exceptionOrNull()?.message)
        assertTrue(repo.createdLists.isEmpty())
    }

    private class FakeTasksRepository : TasksRepository {
        val createdLists = mutableListOf<String>()
        var failCreateList: Throwable? = null

        override fun initialize(account: Account?) = Unit

        override suspend fun getTaskLists(): Result<List<TaskList>> = Result.success(emptyList())

        override suspend fun getTasks(taskListId: String): Result<List<Task>> =
            Result.success(emptyList())

        override suspend fun completeTask(taskListId: String, taskId: String): Result<Task> =
            Result.success(Task(id = taskId, title = ""))

        override suspend fun uncompleteTask(taskListId: String, taskId: String): Result<Task> =
            Result.success(Task(id = taskId, title = ""))

        override suspend fun updateTaskDueDate(
            taskListId: String,
            taskId: String,
            dueDate: LocalDate?
        ): Result<Task> = Result.success(Task(id = taskId, title = ""))

        override suspend fun deleteTask(taskListId: String, taskId: String): Result<Unit> =
            Result.success(Unit)

        override suspend fun createTaskList(title: String): Result<TaskList> {
            failCreateList?.let { return Result.failure(it) }
            createdLists += title
            return Result.success(TaskList(id = "list-$title", title = title))
        }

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

        override suspend fun updateTaskNotes(
            taskListId: String,
            taskId: String,
            notes: String
        ): Result<Task> = Result.success(Task(id = taskId, title = ""))

        override suspend fun updateTaskTitle(
            taskListId: String,
            taskId: String,
            title: String
        ): Result<Task> = Result.success(Task(id = taskId, title = title))

        override suspend fun moveTaskToList(
            fromListId: String,
            taskId: String,
            toListId: String
        ): Result<Task> = Result.success(Task(id = taskId, title = ""))
    }
}
