package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.RecurrenceFrequency
import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskFilter
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.TaskPriority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class TaskListOpsTest {

    private val today = LocalDate.of(2026, 3, 29)
    private val noon = LocalDateTime.of(2026, 3, 29, 12, 0)

    private fun task(
        id: String,
        dueDate: LocalDate? = null,
        isCompleted: Boolean = false,
        priority: TaskPriority = TaskPriority.NORMAL,
        title: String = "Task $id",
        cleanNotes: String? = null,
        recurrenceRule: RecurrenceRule? = null
    ) = Task(
        id = id,
        title = title,
        dueDate = dueDate,
        isCompleted = isCompleted,
        priority = priority,
        cleanNotes = cleanNotes,
        recurrenceRule = recurrenceRule,
        updatedAt = noon
    )

    private fun list(
        id: String,
        vararg tasks: Task,
        updatedAt: LocalDateTime = noon
    ) = TaskListWithTasks(
        taskList = TaskList(id = id, title = "List $id", updatedAt = updatedAt),
        tasks = tasks.toList()
    )

    private fun ids(lists: List<TaskListWithTasks>) = lists.map { it.taskList.id }

    // ── Folder ordering (design spec #4) ─────────────────────────────────────

    @Test
    fun `folders with a nearer pending due date come first`() {
        val later = list("later", task("a", dueDate = today.plusDays(5)))
        val sooner = list("sooner", task("b", dueDate = today.plusDays(1)))

        assertEquals(listOf("sooner", "later"), ids(sortTaskListsByNearestDueDate(listOf(later, sooner))))
    }

    @Test
    fun `completed tasks do not count toward a folder's nearest due date`() {
        val doneButEarly = list(
            "doneEarly",
            task("a", dueDate = today.minusDays(3), isCompleted = true),
            task("b", dueDate = today.plusDays(9))
        )
        val pending = list("pending", task("c", dueDate = today.plusDays(2)))

        assertEquals(listOf("pending", "doneEarly"), ids(sortTaskListsByNearestDueDate(listOf(doneButEarly, pending))))
    }

    @Test
    fun `folders without a pending due date follow dated ones, newest update first`() {
        val dated = list("dated", task("a", dueDate = today))
        val older = list("older", task("b"), updatedAt = noon.minusDays(2))
        val newer = list("newer", task("c"), updatedAt = noon)

        val sorted = sortTaskListsByNearestDueDate(listOf(older, newer, dated))

        assertEquals(listOf("dated", "newer", "older"), ids(sorted))
    }

    @Test
    fun `equal due date and equal update time keep the API order`() {
        val first = list("first", task("a", dueDate = today))
        val second = list("second", task("b", dueDate = today))
        val emptyA = list("emptyA")
        val emptyB = list("emptyB")

        val sorted = sortTaskListsByNearestDueDate(listOf(emptyA, second, emptyB, first))

        assertEquals(listOf("second", "first", "emptyA", "emptyB"), ids(sorted))
    }

    @Test
    fun `normalizeTaskLists sorts tasks inside each list and then the lists`() {
        val lateList = list(
            "late",
            task("x", dueDate = today.plusDays(8)),
            task("y", dueDate = today.plusDays(4))
        )
        val soonList = list("soon", task("z", dueDate = today.plusDays(1)))

        val normalized = normalizeTaskLists(listOf(lateList, soonList), today)

        assertEquals(listOf("soon", "late"), ids(normalized))
        assertEquals(listOf("y", "x"), normalized[1].tasks.map { it.id })
    }

    // ── Update and remove across lists ───────────────────────────────────────

    @Test
    fun `update replaces the task in the list that holds it and leaves others alone`() {
        val lists = listOf(
            list("one", task("a"), task("b")),
            list("two", task("c"))
        )

        val updated = updateTaskAcrossLists(lists, "c", today) { it.copy(title = "Renamed") }

        assertNotNull(updated)
        assertEquals("Renamed", updated!![1].tasks.single().title)
        assertEquals(lists[0], updated[0])
    }

    @Test
    fun `update re-sorts only the touched list`() {
        val touched = list("touched", task("a"), task("b"))
        val untouched = list("untouched", task("z", dueDate = today.plusDays(3)), task("y"))

        val updated = updateTaskAcrossLists(listOf(untouched, touched), "b", today) {
            it.copy(dueDate = today)
        }!!

        // "b" is now due today, so it moves ahead of "a" in its own list.
        assertEquals(listOf("b", "a"), updated[1].tasks.map { it.id })
        // The other list keeps its stored order even though it is not in display order.
        assertEquals(listOf("z", "y"), updated[0].tasks.map { it.id })
    }

    @Test
    fun `update returns null when no list holds the task`() {
        val lists = listOf(list("one", task("a")))

        assertNull(updateTaskAcrossLists(lists, "missing", today) { it })
    }

    @Test
    fun `remove drops the task from its list only`() {
        val lists = listOf(list("one", task("a"), task("b")), list("two", task("c")))

        val removed = removeTaskAcrossLists(lists, "a")!!

        assertEquals(listOf("b"), removed[0].tasks.map { it.id })
        assertEquals(lists[1], removed[1])
    }

    @Test
    fun `remove returns null when no list holds the task`() {
        assertNull(removeTaskAcrossLists(listOf(list("one", task("a"))), "missing"))
    }

    // ── Filter and search ────────────────────────────────────────────────────

    @Test
    fun `no filters matches every task`() {
        assertTrue(matchesFilters(task("a"), emptySet(), today))
    }

    @Test
    fun `overdue and due-today filters follow the due date`() {
        val overdue = task("a", dueDate = today.minusDays(1))
        val dueToday = task("b", dueDate = today)

        assertTrue(matchesFilters(overdue, setOf(TaskFilter.OVERDUE), today))
        assertFalse(matchesFilters(dueToday, setOf(TaskFilter.OVERDUE), today))
        assertTrue(matchesFilters(dueToday, setOf(TaskFilter.DUE_TODAY), today))
        assertFalse(matchesFilters(overdue, setOf(TaskFilter.DUE_TODAY), today))
    }

    @Test
    fun `due this week covers today through seven days out`() {
        assertTrue(matchesFilters(task("a", dueDate = today), setOf(TaskFilter.DUE_THIS_WEEK), today))
        assertTrue(matchesFilters(task("b", dueDate = today.plusDays(7)), setOf(TaskFilter.DUE_THIS_WEEK), today))
        assertFalse(matchesFilters(task("c", dueDate = today.plusDays(8)), setOf(TaskFilter.DUE_THIS_WEEK), today))
        assertFalse(matchesFilters(task("d", dueDate = today.minusDays(1)), setOf(TaskFilter.DUE_THIS_WEEK), today))
        assertFalse(matchesFilters(task("e"), setOf(TaskFilter.DUE_THIS_WEEK), today))
    }

    @Test
    fun `high priority filter accepts high and medium only`() {
        val filters = setOf(TaskFilter.HIGH_PRIORITY)

        assertTrue(matchesFilters(task("a", priority = TaskPriority.HIGH), filters, today))
        assertTrue(matchesFilters(task("b", priority = TaskPriority.MEDIUM), filters, today))
        assertFalse(matchesFilters(task("c", priority = TaskPriority.NORMAL), filters, today))
    }

    @Test
    fun `several filters must all match`() {
        val task = task("a", dueDate = today, priority = TaskPriority.NORMAL)

        assertFalse(matchesFilters(task, setOf(TaskFilter.DUE_TODAY, TaskFilter.HIGH_PRIORITY), today))
        assertTrue(matchesFilters(task, setOf(TaskFilter.DUE_TODAY, TaskFilter.DUE_THIS_WEEK), today))
    }

    @Test
    fun `query matches any word in the title or notes, ignoring case`() {
        val task = task("a", title = "Buy Milk", cleanNotes = "from the corner store")

        assertTrue(matchesQuery(task, listOf("milk")))
        assertTrue(matchesQuery(task, listOf("zzz", "corner")))
        assertFalse(matchesQuery(task, listOf("bread")))
    }

    @Test
    fun `null or empty query matches everything`() {
        assertTrue(matchesQuery(task("a"), null))
        assertTrue(matchesQuery(task("a"), emptyList()))
    }

    @Test
    fun `filterTasks returns pending matches across lists with the list title, high priority first`() {
        val lists = listOf(
            list(
                "one",
                task("a", title = "Pay rent", dueDate = today.plusDays(2)),
                task("b", title = "Pay bill", isCompleted = true)
            ),
            list("two", task("c", title = "Pay tax", priority = TaskPriority.HIGH))
        )

        val result = filterTasks(lists, "pay", emptySet(), today)

        assertEquals(listOf("c", "a"), result.map { it.first.id })
        assertEquals(listOf("List two", "List one"), result.map { it.second })
    }

    @Test
    fun `filterTasks with only filters ignores the query`() {
        val lists = listOf(
            list("one", task("a", recurrenceRule = RecurrenceRule(RecurrenceFrequency.DAILY, 1, null)), task("b"))
        )

        val result = filterTasks(lists, null, setOf(TaskFilter.RECURRING), today)

        assertEquals(listOf("a"), result.map { it.first.id })
    }

    @Test
    fun `filterTasks breaks priority ties by earliest due date, undated last`() {
        val lists = listOf(
            list(
                "one",
                task("undated"),
                task("later", dueDate = today.plusDays(4)),
                task("sooner", dueDate = today.plusDays(1))
            )
        )

        val result = filterTasks(lists, "task", emptySet(), today)

        assertEquals(listOf("sooner", "later", "undated"), result.map { it.first.id })
    }

    // ── Timing ───────────────────────────────────────────────────────────────

    @Test
    fun `nextQuarterHour leaves an exact quarter alone but drops seconds`() {
        val base = LocalDateTime.of(2026, 3, 29, 9, 0, 41, 500)

        assertEquals(LocalDateTime.of(2026, 3, 29, 9, 0), nextQuarterHour(base))
    }

    @Test
    fun `nextQuarterHour rounds seven past up to quarter past`() {
        assertEquals(
            LocalDateTime.of(2026, 3, 29, 9, 15),
            nextQuarterHour(LocalDateTime.of(2026, 3, 29, 9, 7, 30))
        )
    }

    @Test
    fun `nextQuarterHour rolls over the hour and the day at fifty-nine`() {
        assertEquals(
            LocalDateTime.of(2026, 3, 29, 10, 0),
            nextQuarterHour(LocalDateTime.of(2026, 3, 29, 9, 59))
        )
        assertEquals(
            LocalDateTime.of(2026, 3, 30, 0, 0),
            nextQuarterHour(LocalDateTime.of(2026, 3, 29, 23, 59))
        )
    }

    @Test
    fun `auto sync delay doubles with each failure and stops at eight times`() {
        val fiveMinutes = 5 * 60_000L

        assertEquals(fiveMinutes, nextAutoSyncDelayMillis(5, 0))
        assertEquals(fiveMinutes * 2, nextAutoSyncDelayMillis(5, 1))
        assertEquals(fiveMinutes * 4, nextAutoSyncDelayMillis(5, 2))
        assertEquals(fiveMinutes * 8, nextAutoSyncDelayMillis(5, 3))
        assertEquals(fiveMinutes * 8, nextAutoSyncDelayMillis(5, 10))
    }

    // ── Cycling ──────────────────────────────────────────────────────────────

    @Test
    fun `duration cycling steps through the options`() {
        assertEquals(45, cyclePromotionDuration(30, forward = true))
        assertEquals(15, cyclePromotionDuration(30, forward = false))
    }

    @Test
    fun `duration cycling wraps both ways`() {
        assertEquals(15, cyclePromotionDuration(120, forward = true))
        assertEquals(120, cyclePromotionDuration(15, forward = false))
    }

    @Test
    fun `duration cycling treats an unknown value as thirty minutes`() {
        assertEquals(45, cyclePromotionDuration(50, forward = true))
        assertEquals(15, cyclePromotionDuration(50, forward = false))
    }

    private val calendars = listOf(
        GoogleCalendar(id = "a", title = "A", isPrimary = true, isWritable = true),
        GoogleCalendar(id = "ro", title = "Holidays", isPrimary = false, isWritable = false),
        GoogleCalendar(id = "b", title = "B", isPrimary = false, isWritable = true),
        GoogleCalendar(id = "c", title = "C", isPrimary = false, isWritable = true)
    )

    @Test
    fun `calendar cycling skips read-only calendars`() {
        assertEquals("b", cycleWritableCalendarId(calendars, "a", forward = true))
        assertEquals("a", cycleWritableCalendarId(calendars, "b", forward = false))
    }

    @Test
    fun `calendar cycling wraps both ways`() {
        assertEquals("a", cycleWritableCalendarId(calendars, "c", forward = true))
        assertEquals("c", cycleWritableCalendarId(calendars, "a", forward = false))
    }

    @Test
    fun `calendar cycling from an unknown id starts at the first writable calendar`() {
        assertEquals("b", cycleWritableCalendarId(calendars, "ro", forward = true))
    }

    @Test
    fun `calendar cycling returns null when nothing is writable`() {
        val readOnly = listOf(GoogleCalendar("ro", "Holidays", isPrimary = false, isWritable = false))

        assertNull(cycleWritableCalendarId(readOnly, "ro", forward = true))
        assertNull(cycleWritableCalendarId(emptyList(), "x", forward = false))
    }
    @Test
    fun keepInFlightTasks_keepsLocalCopyOfInFlightTask() {
        val fresh = listOf(list("a", task("1"), task("2")))
        val local = listOf(list("a", task("1", isCompleted = true), task("2")))
        val result = keepInFlightTasks(fresh, local, inFlightIds = setOf("1"))
        assertTrue(result[0].tasks.first { it.id == "1" }.isCompleted)
        assertEquals(listOf("1", "2"), result[0].tasks.map { it.id })
    }

    @Test
    fun keepInFlightTasks_takesServerVersionOfOtherTasks() {
        val fresh = listOf(list("a", task("1"), task("2", isCompleted = true)))
        val local = listOf(list("a", task("1"), task("2")))
        val result = keepInFlightTasks(fresh, local, inFlightIds = setOf("1"))
        assertTrue(result[0].tasks.first { it.id == "2" }.isCompleted)
    }

    @Test
    fun keepInFlightTasks_returnsFreshWhenNothingInFlight() {
        val fresh = listOf(list("a", task("1")))
        val local = listOf(list("a", task("1", isCompleted = true)))
        assertEquals(fresh, keepInFlightTasks(fresh, local, inFlightIds = emptySet()))
    }

    @Test
    fun keepInFlightTasks_keepsFetchedTaskWithNoLocalCopy() {
        val fresh = listOf(list("a", task("new")))
        val result = keepInFlightTasks(fresh, local = emptyList(), inFlightIds = setOf("new"))
        assertEquals(fresh, result)
    }
}
