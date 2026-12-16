package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class PhoneVoiceAnswersTest {

    private val today = LocalDate.of(2026, 12, 15)

    private fun task(id: String, due: LocalDate? = null, done: Boolean = false) =
        Task(id = id, title = id, dueDate = due, isCompleted = done)

    private fun lists(vararg tasks: Task) = listOf(TaskListWithTasks(TaskList(id = "l", title = "List"), tasks.toList()))

    @Test
    fun `empty lists say all clear`() {
        assertEquals("Nothing on your lists. All clear.", pendingTasksSummary(emptyList(), today))
    }

    @Test
    fun `completed tasks are not counted`() {
        assertEquals("1 open task", pendingTasksSummary(lists(task("a"), task("b", done = true)), today))
    }

    @Test
    fun `counts overdue and due today and names the next due`() {
        val summary = pendingTasksSummary(
            lists(
                task("Old", due = today.minusDays(2)),
                task("Now", due = today),
                task("Later", due = today.plusDays(3)),
                task("Someday")
            ),
            today
        )
        assertEquals("4 open tasks · 1 overdue · 1 due today · Next: Old", summary)
    }

    @Test
    fun `undo labels name what is taken back`() {
        assertEquals("Task completed", phoneUndoLabel(PhoneUndoKind.COMPLETE, "Milk"))
        assertEquals("Deleted \"Milk\"", phoneUndoLabel(PhoneUndoKind.DELETE, "Milk"))
        assertEquals("Moved to tomorrow", phoneUndoLabel(PhoneUndoKind.RESCHEDULE, "Milk", "Moved to tomorrow"))
        assertEquals("Moved \"Milk\"", phoneUndoLabel(PhoneUndoKind.RESCHEDULE, "Milk"))
    }
}
