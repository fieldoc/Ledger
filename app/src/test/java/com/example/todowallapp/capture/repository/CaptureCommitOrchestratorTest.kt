package com.example.todowallapp.capture.repository

import com.example.todowallapp.capture.model.ListTarget
import com.example.todowallapp.capture.model.ParsedCapture
import com.example.todowallapp.capture.model.ParsedListDraft
import com.example.todowallapp.capture.model.ParsedTaskDraft
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CaptureCommitOrchestratorTest {

    @Test
    fun `creates parent before child when committing recursive tasks`() = runBlocking {
        val operations = mutableListOf<String>()
        val gateway = object : TaskCommitGateway {
            private var listCounter = 0
            private var taskCounter = 0

            override suspend fun createTaskList(title: String): Result<TaskList> {
                listCounter += 1
                operations += "list:$title"
                return Result.success(TaskList(id = "list-$listCounter", title = title))
            }

            override suspend fun createTask(
                taskListId: String,
                title: String,
                dueDateIso: LocalDate?,
                parentId: String?
            ): Result<Task> {
                taskCounter += 1
                operations += "task:$title parent=${parentId ?: "root"}"
                return Result.success(Task(id = "task-$taskCounter", title = title, parentId = parentId))
            }
        }

        val orchestrator = CaptureCommitOrchestrator(gateway)
        val capture = ParsedCapture(
            lists = listOf(
                ParsedListDraft(
                    name = "Inbox",
                    target = ListTarget.NEW_LIST,
                    tasks = listOf(
                        ParsedTaskDraft(
                            title = "Parent",
                            subtasks = listOf(
                                ParsedTaskDraft(title = "Child")
                            )
                        )
                    )
                )
            )
        )

        val summary = orchestrator.commit(capture, existingLists = emptyList())

        assertEquals(1, summary.createdLists.size)
        assertEquals(2, summary.createdTasksCount)
        assertEquals(
            listOf(
                "list:Inbox",
                "task:Parent parent=root",
                "task:Child parent=task-1"
            ),
            operations
        )
    }

    /** A gateway whose create fails or hangs for the titles listed; everything else saves. */
    private class FlakyGateway(
        private val failTitles: Set<String> = emptySet(),
        private val hangTitles: Set<String> = emptySet()
    ) : TaskCommitGateway {
        private var counter = 0

        override suspend fun createTaskList(title: String): Result<TaskList> =
            Result.success(TaskList(id = "list-new", title = title))

        override suspend fun createTask(
            taskListId: String,
            title: String,
            dueDateIso: LocalDate?,
            parentId: String?
        ): Result<Task> {
            if (title in hangTitles) kotlinx.coroutines.delay(60_000L)
            if (title in failTitles) return Result.failure(RuntimeException("no"))
            counter += 1
            return Result.success(Task(id = "task-$counter", title = title, parentId = parentId))
        }
    }

    private fun capture(vararg titles: String) = ParsedCapture(
        lists = listOf(
            ParsedListDraft(
                name = "Inbox",
                target = ListTarget.NEW_LIST,
                tasks = titles.map { ParsedTaskDraft(title = it) }
            )
        )
    )

    @Test
    fun `a task that fails comes back on a draft that points at the list already made`() = runBlocking {
        val orchestrator = CaptureCommitOrchestrator(FlakyGateway(failTitles = setOf("b")))

        val summary = orchestrator.commit(capture("a", "b", "c"), existingLists = emptyList())

        assertEquals(2, summary.createdTasksCount)
        assertEquals(1, summary.failures.size)
        val unsaved = summary.unsaved.single()
        assertEquals(listOf("b"), unsaved.tasks.map { it.title })
        assertEquals(ListTarget.EXISTING, unsaved.target)
        assertEquals("list-new", unsaved.existingListId)
    }

    @Test
    fun `a create that times out is a failure with a summary, not a thrown cancellation`() = runBlocking {
        val orchestrator = CaptureCommitOrchestrator(
            FlakyGateway(hangTitles = setOf("slow")),
            operationTimeoutMs = 50L
        )

        val summary = orchestrator.commit(capture("a", "slow", "c"), existingLists = emptyList())

        assertEquals(2, summary.createdTasksCount)
        assertEquals(listOf("slow"), summary.unsaved.single().tasks.map { it.title })
        assertEquals("slow", summary.failures.single().taskTitle)
    }

    @Test
    fun `a failed parent brings its subtasks back with it`() = runBlocking {
        val orchestrator = CaptureCommitOrchestrator(FlakyGateway(failTitles = setOf("Parent")))
        val capture = ParsedCapture(
            lists = listOf(
                ParsedListDraft(
                    name = "Inbox",
                    target = ListTarget.NEW_LIST,
                    tasks = listOf(
                        ParsedTaskDraft(title = "Parent", subtasks = listOf(ParsedTaskDraft(title = "Child")))
                    )
                )
            )
        )

        val summary = orchestrator.commit(capture, existingLists = emptyList())

        val back = summary.unsaved.single().tasks.single()
        assertEquals("Parent", back.title)
        assertEquals(listOf("Child"), back.subtasks.map { it.title })
    }

    @Test
    fun `when everything saves nothing comes back`() = runBlocking {
        val summary = CaptureCommitOrchestrator(FlakyGateway())
            .commit(capture("a", "b"), existingLists = emptyList())

        assertTrue(summary.unsaved.isEmpty())
    }
}
