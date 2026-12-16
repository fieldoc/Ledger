package com.example.todowallapp.data.repository

import android.accounts.Account
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.google.api.client.http.HttpHeaders
import com.google.api.client.http.HttpResponseException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDate

private fun httpError(status: Int) =
    HttpResponseException.Builder(status, "error $status", HttpHeaders()).build()

private fun done(id: String) = Task(id = id, title = "", isCompleted = true)

private class FakeTasks : TasksRepository {
    val calls = mutableListOf<String>()
    var onComplete: suspend (String, String) -> Result<Task> = { _, id -> Result.success(done(id)) }
    var onUncomplete: suspend (String, String) -> Result<Task> = { _, id -> Result.success(Task(id = id, title = "")) }

    override fun initialize(account: Account?) = Unit
    override suspend fun getTaskLists(): Result<List<TaskList>> = Result.success(emptyList())
    override suspend fun getTasks(taskListId: String): Result<List<Task>> = Result.success(emptyList())
    override suspend fun completeTask(taskListId: String, taskId: String): Result<Task> {
        calls += "complete:$taskId"
        return onComplete(taskListId, taskId)
    }
    override suspend fun uncompleteTask(taskListId: String, taskId: String): Result<Task> {
        calls += "uncomplete:$taskId"
        return onUncomplete(taskListId, taskId)
    }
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
    override suspend fun updateTaskNotes(taskListId: String, taskId: String, notes: String): Result<Task> =
        Result.success(Task(id = taskId, title = ""))
    override suspend fun updateTaskTitle(taskListId: String, taskId: String, title: String): Result<Task> =
        Result.success(Task(id = taskId, title = title))
    override suspend fun moveTaskToList(fromListId: String, taskId: String, toListId: String): Result<Task> =
        Result.success(Task(id = taskId, title = ""))
}

@OptIn(ExperimentalCoroutinesApi::class)
class PurchaseTickFlusherTest {

    private val queue = PurchaseTickQueue(InMemoryTextStorage(), clock = { 1_000L })
    private val repo = FakeTasks()
    private var now = 10_000L
    private val sentHook = mutableListOf<String>()

    private fun flusher(retryGapMillis: Long = 0L) = PurchaseTickFlusher(
        queue = queue,
        tasks = repo,
        clock = { now },
        retryGapMillis = retryGapMillis,
        onSent = { sentHook += it.taskId }
    )

    @Test
    fun `a tick that goes through is sent and leaves the queue`() = runTest {
        queue.enqueue("t1", "L", "Brake pads", wantBought = true)
        queue.enqueue("t2", "L", "Zip ties", wantBought = false)

        val report = flusher().flush()

        assertEquals(listOf("complete:t1", "uncomplete:t2"), repo.calls)
        assertEquals(listOf("t1", "t2"), report.sent.map { it.taskId })
        assertTrue(queue.snapshot().isEmpty())
        assertEquals(listOf("t1", "t2"), sentHook)
        assertEquals(FlushStop.NONE, report.stop)
    }

    @Test
    fun `no connection keeps the tick and stops the pass`() = runTest {
        queue.enqueue("t1", "L", "A", true)
        queue.enqueue("t2", "L", "B", true)
        repo.onComplete = { _, _ -> Result.failure(UnknownHostException("no signal")) }

        val report = flusher().flush()

        assertEquals(listOf("complete:t1"), repo.calls)
        assertEquals(2, queue.snapshot().size)
        assertEquals(FlushStop.OFFLINE, report.stop)
        assertTrue(report.dropped.isEmpty())
        assertEquals(0, queue.get("t1")!!.failedPasses)
    }

    @Test
    fun `a timeout counts as no connection`() = runTest {
        queue.enqueue("t1", "L", "A", true)
        repo.onComplete = { _, _ -> Result.failure(SocketTimeoutException("slow")) }

        assertEquals(FlushStop.OFFLINE, flusher().flush().stop)
        assertEquals(1, queue.snapshot().size)
    }

    @Test
    fun `a sign-in problem keeps the tick and stops the pass`() = runTest {
        queue.enqueue("t1", "L", "A", true)
        queue.enqueue("t2", "L", "B", true)
        repo.onComplete = { _, _ -> Result.failure(httpError(401)) }

        val report = flusher().flush()

        assertEquals(FlushStop.AUTH, report.stop)
        assertEquals(listOf("complete:t1"), repo.calls)
        assertEquals(2, queue.snapshot().size)
        assertTrue(report.dropped.isEmpty())
    }

    @Test
    fun `a task deleted elsewhere is dropped and reported once, and the pass carries on`() = runTest {
        queue.enqueue("gone", "L", "Brake pads", true)
        queue.enqueue("t2", "L", "Zip ties", true)
        repo.onComplete = { _, id -> if (id == "gone") Result.failure(httpError(404)) else Result.success(done(id)) }
        val flusher = flusher()

        val report = flusher.flush()

        assertEquals(listOf(TickDropReason.NOT_FOUND), report.dropped.map { it.reason })
        assertEquals("Brake pads", report.dropped.single().tick.title)
        assertEquals(listOf("t2"), report.sent.map { it.taskId })
        assertTrue(queue.snapshot().isEmpty())
        // Reported once: the next pass has nothing to say.
        assertTrue(flusher.flush().dropped.isEmpty())
    }

    @Test
    fun `410 gone is treated like 404`() = runTest {
        queue.enqueue("t1", "L", "A", true)
        repo.onComplete = { _, _ -> Result.failure(httpError(410)) }

        assertEquals(TickDropReason.NOT_FOUND, flusher().flush().dropped.single().reason)
        assertTrue(queue.snapshot().isEmpty())
    }

    @Test
    fun `any other error keeps the tick, and the fifth failed pass drops it once`() = runTest {
        queue.enqueue("t1", "L", "Brake pads", true)
        repo.onComplete = { _, _ -> Result.failure(httpError(500)) }
        val flusher = flusher()

        repeat(4) { pass ->
            val report = flusher.flush()
            assertTrue("pass ${pass + 1} must not drop", report.dropped.isEmpty())
            assertEquals(pass + 1, queue.get("t1")!!.failedPasses)
        }
        val fifth = flusher.flush()

        assertEquals(TickDropReason.GAVE_UP, fifth.dropped.single().reason)
        assertNull(queue.get("t1"))
        assertTrue(flusher.flush().dropped.isEmpty())
        assertEquals(5, repo.calls.size)
    }

    @Test
    fun `a tick that failed is not tried again straight away`() = runTest {
        queue.enqueue("t1", "L", "A", true)
        repo.onComplete = { _, _ -> Result.failure(httpError(503)) }
        val flusher = flusher(retryGapMillis = 30_000L)

        flusher.flush()
        flusher.flush()
        flusher.flush()
        assertEquals(1, repo.calls.size)
        assertEquals(1, queue.get("t1")!!.failedPasses)

        now += 31_000L
        flusher.flush()
        assertEquals(2, repo.calls.size)
    }

    @Test
    fun `a tick made while the call is out is kept and sent next`() = runTest {
        queue.enqueue("t1", "L", "Brake pads", wantBought = true)
        repo.onComplete = { listId, id ->
            // While the completion is on its way, the user unticks the item.
            queue.enqueue(id, listId, "Brake pads", wantBought = false)
            Result.success(done(id))
        }
        val flusher = flusher()

        val first = flusher.flush()

        assertEquals(1, first.sent.size)
        val kept = queue.get("t1")
        assertNotNull("the newer tick must not be lost", kept)
        assertEquals(false, kept!!.wantBought)
        assertEquals(2L, kept.sequence)

        flusher.flush()
        assertEquals(listOf("complete:t1", "uncomplete:t1"), repo.calls)
        assertTrue(queue.snapshot().isEmpty())
    }

    @Test
    fun `only one flush runs at a time`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var running = 0
        var most = 0
        repo.onComplete = { _, id ->
            running++
            most = maxOf(most, running)
            gate.await()
            running--
            Result.success(done(id))
        }
        queue.enqueue("t1", "L", "A", true)
        val flusher = flusher()

        val a = launch { flusher.flush() }
        advanceUntilIdle()
        queue.enqueue("t2", "L", "B", true)
        val b = launch { flusher.flush() }
        advanceUntilIdle()

        // The second flush waits for the first; it has not touched Google yet.
        assertEquals(listOf("complete:t1"), repo.calls)

        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(a.isCompleted && b.isCompleted)
        assertEquals(listOf("complete:t1", "complete:t2"), repo.calls)
        assertEquals(1, most)
        assertTrue(queue.snapshot().isEmpty())
    }

    @Test
    fun `only a pass that dropped a tick asks for a refresh`() = runTest {
        // Sent, offline and failed-but-kept passes must never start a refresh.
        queue.enqueue("t1", "L", "A", true)
        assertEquals(false, flusher().flush().needsRefresh())

        queue.enqueue("t2", "L", "B", true)
        repo.onComplete = { _, _ -> Result.failure(UnknownHostException()) }
        assertEquals(false, flusher().flush().needsRefresh())

        repo.onComplete = { _, _ -> Result.failure(httpError(500)) }
        assertEquals(false, flusher().flush().needsRefresh())

        repo.onComplete = { _, _ -> Result.failure(httpError(404)) }
        assertEquals(true, flusher().flush().needsRefresh())
        // The queue is now empty, so the refresh that follows starts a flush that does nothing.
        assertEquals(false, flusher().flush().needsRefresh())
    }

    @Test
    fun `failures are sorted into the four kinds`() {
        assertEquals(TickFailure.NETWORK, classifyTickFailure(IOException("reset")))
        assertEquals(TickFailure.NETWORK, classifyTickFailure(UnknownHostException()))
        assertEquals(TickFailure.NETWORK, classifyTickFailure(SocketTimeoutException()))
        assertEquals(TickFailure.AUTH, classifyTickFailure(httpError(401)))
        assertEquals(TickFailure.NOT_FOUND, classifyTickFailure(httpError(404)))
        assertEquals(TickFailure.NOT_FOUND, classifyTickFailure(httpError(410)))
        assertEquals(TickFailure.OTHER, classifyTickFailure(httpError(500)))
        assertEquals(TickFailure.OTHER, classifyTickFailure(httpError(429)))
        assertEquals(TickFailure.OTHER, classifyTickFailure(httpError(403)))
        assertEquals(TickFailure.OTHER, classifyTickFailure(IllegalStateException("not ready")))
    }

    @Test
    fun `the message for a dropped tick is one plain sentence`() {
        val tick = PurchaseTick("t1", "L", "Brake pads", true, 1, 0)

        assertEquals(
            "Couldn't send the tick for \"Brake pads\": it was deleted elsewhere.",
            droppedTickMessage(listOf(DroppedTick(tick, TickDropReason.NOT_FOUND)))
        )
        assertEquals(
            "Couldn't send the tick for \"Brake pads\": Google kept refusing it. Tick it again to retry.",
            droppedTickMessage(listOf(DroppedTick(tick, TickDropReason.GAVE_UP)))
        )
        assertNull(droppedTickMessage(emptyList()))
    }

    @Test
    fun `several dropped ticks share one message`() {
        val dropped = listOf("A", "B", "C").map {
            DroppedTick(PurchaseTick(it, "L", "Item $it", true, 1, 0), TickDropReason.NOT_FOUND)
        }

        assertEquals(
            "Couldn't send the ticks for \"Item A\", \"Item B\" and 1 more: they were deleted elsewhere.",
            droppedTickMessage(dropped)
        )
    }
}
