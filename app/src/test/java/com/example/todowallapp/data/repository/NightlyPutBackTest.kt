package com.example.todowallapp.data.repository

import android.accounts.Account
import com.example.todowallapp.data.model.NightlyMove
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskMetadata
import com.google.api.client.http.HttpHeaders
import com.google.api.client.http.HttpResponseException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

/** A Tasks repository that only records moves and notes writes, and answers the log reads from [logTasks]. */
internal class PutBackFake : TasksRepository {
    val moves = mutableListOf<Triple<String, String, String>>()
    val notesWrites = mutableListOf<Triple<String, String, String>>()
    var failMove: Throwable? = null
    var logTasks: Result<List<Task>> = Result.success(emptyList())

    override fun initialize(account: Account?) = Unit
    override suspend fun getTaskLists(): Result<List<TaskList>> = Result.success(emptyList())
    override suspend fun getLedgerLogTasks(): Result<List<Task>> = logTasks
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
        notesWrites += Triple(taskListId, taskId, notes)
        return Result.success(Task(id = taskId, title = "", notes = notes))
    }
    override suspend fun updateTaskTitle(taskListId: String, taskId: String, title: String): Result<Task> =
        Result.success(Task(id = taskId, title = title))
    override suspend fun moveTaskToList(fromListId: String, taskId: String, toListId: String): Result<Task> {
        failMove?.let { return Result.failure(it) }
        moves += Triple(fromListId, taskId, toListId)
        return Result.success(Task(id = taskId, title = "Brake cleaner"))
    }
}

internal val SAMPLE_MOVE = NightlyMove(
    taskId = "t1-new",
    title = "Brake cleaner",
    fromListId = "inbox",
    fromListTitle = "Inbox",
    toListId = "purchases",
    toListTitle = "Purchases"
)

class NightlyPutBackTest {

    @Test
    fun `put back moves the task from where the job left it to where it came from, as a user move`() = runTest {
        val repo = PutBackFake()

        val result = repo.putBack(SAMPLE_MOVE)

        assertEquals(PutBackResult.Done, result)
        // from list = the move's toListId, to list = its fromListId
        assertEquals(listOf(Triple("purchases", "t1-new", "inbox")), repo.moves)
        // The user-move path wrote the manually-set flag to the task, now in the original list.
        val write = repo.notesWrites.single()
        assertEquals("inbox", write.first)
        assertEquals("t1-new", write.second)
        assertTrue(TaskMetadata.decode(write.third).purchase.manuallySet)
    }

    @Test
    fun `put back says the task is gone when Google answers not found`() = runTest {
        val repo = PutBackFake().apply {
            failMove = HttpResponseException.Builder(404, "Not Found", HttpHeaders()).build()
        }

        assertEquals(PutBackResult.TaskGone, repo.putBack(SAMPLE_MOVE))
        assertTrue(repo.notesWrites.isEmpty())
    }

    @Test
    fun `put back reports any other failure so it can be tried again`() = runTest {
        val offline = IOException("offline")
        val repo = PutBackFake().apply { failMove = offline }

        assertEquals(PutBackResult.Failed(offline), repo.putBack(SAMPLE_MOVE))
        assertTrue(repo.moves.isEmpty())
    }

    @Test
    fun `not found is only a 404`() {
        assertTrue(GoogleTasksRepository.isNotFound(HttpResponseException.Builder(404, "x", HttpHeaders()).build()))
        assertEquals(false, GoogleTasksRepository.isNotFound(HttpResponseException.Builder(500, "x", HttpHeaders()).build()))
        assertEquals(false, GoogleTasksRepository.isNotFound(IOException("offline")))
    }
}
