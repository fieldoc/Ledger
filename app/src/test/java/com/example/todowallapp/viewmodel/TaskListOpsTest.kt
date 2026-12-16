package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.RecurrenceFrequency
import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskFilter
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.data.model.orderPurchasesForDisplay
import com.example.todowallapp.data.model.sortTasksForDisplay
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
    fun `auto sync delay doubles with each failure but never passes ten minutes`() {
        val fiveMinutes = 5 * 60_000L

        assertEquals(fiveMinutes, nextAutoSyncDelayMillis(5, 0))
        assertEquals(fiveMinutes * 2, nextAutoSyncDelayMillis(5, 1))
        assertEquals(10 * 60_000L, nextAutoSyncDelayMillis(5, 2))
        assertEquals(10 * 60_000L, nextAutoSyncDelayMillis(5, 3))
        assertEquals(10 * 60_000L, nextAutoSyncDelayMillis(5, 10))
    }

    @Test
    fun `auto sync delay keeps a user interval that is already longer than the cap`() {
        assertEquals(15 * 60_000L, nextAutoSyncDelayMillis(15, 0))
        assertEquals(15 * 60_000L, nextAutoSyncDelayMillis(15, 3))
        assertEquals(30 * 60_000L, nextAutoSyncDelayMillis(30, 2))
    }

    @Test
    fun `auto sync delay with a short interval backs off to eight times and stops there`() {
        assertEquals(8 * 60_000L, nextAutoSyncDelayMillis(1, 3))
        assertEquals(8 * 60_000L, nextAutoSyncDelayMillis(1, 9))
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

    // ── A list whose fetch failed keeps its last good tasks ──────────────────

    private fun fetched(id: String, tasks: List<Task>?) =
        FetchedList(TaskList(id = id, title = "List $id", updatedAt = noon), tasks)

    @Test
    fun `a failed list keeps the tasks it had on the wall`() {
        val local = listOf(list("a", task("1"), task("2")), list("b", task("3")))
        val result = mergeFetchedLists(
            fetched = listOf(fetched("a", null), fetched("b", listOf(task("3"), task("4")))),
            local = local
        )
        assertEquals(listOf("a", "b"), ids(result))
        assertEquals(listOf("1", "2"), result[0].tasks.map { it.id })
        assertEquals(listOf("3", "4"), result[1].tasks.map { it.id })
    }

    @Test
    fun `a failed list with nothing to keep is left out, not shown empty`() {
        val result = mergeFetchedLists(
            fetched = listOf(fetched("a", null), fetched("b", listOf(task("3")))),
            local = emptyList()
        )
        assertEquals(listOf("b"), ids(result))
    }

    @Test
    fun `a list that loaded with no tasks is shown empty`() {
        val local = listOf(list("a", task("1")))
        val result = mergeFetchedLists(listOf(fetched("a", emptyList())), local)
        assertEquals(1, result.size)
        assertTrue(result[0].tasks.isEmpty())
    }

    @Test
    fun `a failed list takes the new list title but keeps its tasks`() {
        val local = listOf(list("a", task("1")))
        val renamed = FetchedList(TaskList(id = "a", title = "Renamed", updatedAt = noon), null)
        val result = mergeFetchedLists(listOf(renamed), local)
        assertEquals("Renamed", result[0].taskList.title)
        assertEquals(listOf("1"), result[0].tasks.map { it.id })
    }

    // ── A sync does not bring back what the user deleted ─────────────────────

    @Test
    fun `dropRemovedTasks takes a protected task that is gone locally out of the fetched lists`() {
        val fresh = listOf(list("a", task("1"), task("2")))
        val local = listOf(list("a", task("2")))
        val result = dropRemovedTasks(fresh, local, protectedIds = setOf("1"))
        assertEquals(listOf("2"), result[0].tasks.map { it.id })
    }

    @Test
    fun `dropRemovedTasks keeps a protected task that is still on the wall`() {
        val fresh = listOf(list("a", task("1"), task("2")))
        val local = listOf(list("a", task("1"), task("2")))
        assertEquals(fresh, dropRemovedTasks(fresh, local, protectedIds = setOf("1")))
    }

    @Test
    fun `dropRemovedTasks ignores order keys and leaves unprotected tasks alone`() {
        val fresh = listOf(list("a", task("1"), task("2")))
        val local = listOf(list("a", task("2")))
        assertEquals(fresh, dropRemovedTasks(fresh, local, protectedIds = setOf(orderKey("a"))))
        assertEquals(fresh, dropRemovedTasks(fresh, local, protectedIds = emptySet()))
    }

    // ── A reorder in progress keeps its order through a sync ─────────────────

    @Test
    fun `preserveLocalOrder uses fetched versions in the order on the wall`() {
        val fresh = listOf(task("1"), task("2", isCompleted = true), task("3"))
        val local = listOf(task("3"), task("1"), task("2"))
        val result = preserveLocalOrder(fresh, local)
        assertEquals(listOf("3", "1", "2"), result.map { it.id })
        assertTrue(result.first { it.id == "2" }.isCompleted)
    }

    @Test
    fun `preserveLocalOrder drops tasks gone from the server and appends new ones`() {
        val fresh = listOf(task("1"), task("9"))
        val local = listOf(task("2"), task("1"))
        assertEquals(listOf("1", "9"), preserveLocalOrder(fresh, local).map { it.id })
    }

    @Test
    fun `preserveLocalOrder keeps the local position of a task still being reordered`() {
        val fresh = listOf(task("1").copy(position = "01"), task("2").copy(position = "02"))
        val local = listOf(task("2").copy(position = "01"), task("1").copy(position = "02"))
        val result = preserveLocalOrder(fresh, local)
        assertEquals(listOf("2" to "01", "1" to "02"), result.map { it.id to it.position })
    }

    // ── Reorder mode ─────────────────────────────────────────────────────────

    private fun at(id: String, position: String, parentId: String? = null, isCompleted: Boolean = false) =
        task(id, isCompleted = isCompleted).copy(position = position, parentId = parentId)

    /** The open top-level order the wall shows, as buildPendingTaskGroups sorts it. */
    private fun shownTopLevel(tasks: List<Task>): List<String> =
        sortTasksForDisplay(tasks.filter { !it.isCompleted && it.parentId == null }, today).map { it.id }

    @Test
    fun `a reorder step moves the task on screen by trading positions with its neighbour`() {
        // Was the tablet bug: the list slots were swapped, but the wall sorts by position, so
        // nothing moved on screen.
        val tasks = listOf(at("a", "01"), at("b", "02"), at("c", "03"))
        val down = moveTaskOneStep(tasks, "a", 1, today)
        assertNotNull(down)
        assertEquals(listOf("b", "a", "c"), shownTopLevel(down!!))
        val downAgain = moveTaskOneStep(down, "a", 1, today)
        assertEquals(listOf("b", "c", "a"), shownTopLevel(downAgain!!))
        val up = moveTaskOneStep(downAgain, "a", -1, today)
        assertEquals(listOf("b", "a", "c"), shownTopLevel(up!!))
    }

    @Test
    fun `a reorder step stops at either end`() {
        val tasks = listOf(at("a", "01"), at("b", "02"))
        assertNull(moveTaskOneStep(tasks, "a", -1, today))
        assertNull(moveTaskOneStep(tasks, "b", 1, today))
    }

    @Test
    fun `a reorder step never passes a task the wall puts ahead for urgency or priority`() {
        val urgent = task("u", dueDate = today).copy(position = "02")
        val high = task("h", priority = TaskPriority.HIGH).copy(position = "03")
        val plain = at("p", "01")
        val tasks = listOf(urgent, high, plain)
        assertEquals(listOf("u", "h", "p"), shownTopLevel(tasks))
        assertNull(moveTaskOneStep(tasks, "p", -1, today))
        assertNull(moveTaskOneStep(tasks, "h", -1, today))
    }

    @Test
    fun `a reorder step skips completed tasks and moves a subtask only among its siblings`() {
        val tasks = listOf(
            at("p", "01"),
            at("p1", "01", parentId = "p"),
            at("p2", "02", parentId = "p"),
            at("done", "02", isCompleted = true),
            at("q", "03")
        )
        // The parent moves past "done" (hidden in Completed) straight below "q".
        val parentDown = moveTaskOneStep(tasks, "p", 1, today)
        assertEquals(listOf("q", "p"), shownTopLevel(parentDown!!))
        // A subtask trades places with its sibling, and its parent stays put.
        val childDown = moveTaskOneStep(tasks, "p1", 1, today)!!
        assertEquals(
            listOf("p2", "p1"),
            childDown.filter { it.parentId == "p" }.sortedBy { it.position }.map { it.id }
        )
        assertEquals(listOf("p", "q"), shownTopLevel(childDown))
        // The last subtask cannot leave its parent.
        assertNull(moveTaskOneStep(tasks, "p2", 1, today))
    }

    @Test
    fun `in the Purchases list a reorder step keeps needs above wishes`() {
        // Purchases sort needs first, then wishes, then by position. By position alone "w" would
        // sit between the two needs, so a plain step would swap "n1" with the wish.
        val wish = PurchaseInfo(kind = PurchaseKind.WISH)
        val tasks = listOf(at("n1", "01"), at("w", "02").copy(purchase = wish), at("n2", "03"))
        val shown = { list: List<Task> ->
            orderPurchasesForDisplay(list.filter { !it.isCompleted && it.parentId == null }, today).map { it.id }
        }
        assertEquals(listOf("n1", "n2", "w"), shown(tasks))

        val down = moveTaskOneStep(tasks, "n1", 1, today, isPurchasesList = true)
        assertEquals(listOf("n2", "n1", "w"), shown(down!!))
        // The last need cannot pass the wish.
        assertNull(moveTaskOneStep(down, "n1", 1, today, isPurchasesList = true))
    }

    @Test
    fun `a reorder step does nothing when the two tasks have no positions to trade`() {
        assertNull(moveTaskOneStep(listOf(at("a", ""), at("b", "")), "a", 1, today))
    }

    @Test
    fun `the saved move goes after the open sibling now above the task`() {
        val moved = listOf(
            at("b", "01"),
            at("done", "015", isCompleted = true),
            at("a", "02"),
            at("c", "03"),
            at("b1", "01", parentId = "b")
        )
        assertEquals("b", previousOpenSibling(moved, "a"))
        assertNull(previousOpenSibling(moved, "b"))
        assertNull(previousOpenSibling(moved, "b1"))
        assertEquals("a", previousOpenSibling(moved, "c"))
    }

    // ── "Scheduled" marks follow the calendar ────────────────────────────────

    private fun marks(vararg entries: Triple<String, String, LocalDateTime>) = ScheduledMarks(
        eventIds = entries.associate { it.first to it.second },
        startTimes = entries.associate { it.first to it.third }
    )

    @Test
    fun `a mark whose event is missing from a load that covers its day is dropped`() {
        val current = marks(Triple("t1", "e1", LocalDateTime.of(2026, 3, 29, 10, 0)))
        val result = reconcileScheduledMarks(
            current = current,
            loaded = ScheduledMarks(emptyMap(), emptyMap()),
            rangeStart = LocalDate.of(2026, 3, 29),
            rangeEnd = LocalDate.of(2026, 3, 31)
        )
        assertTrue(result.eventIds.isEmpty())
        assertTrue(result.startTimes.isEmpty())
    }

    @Test
    fun `a mark whose event is in another calendar than the one loaded is kept`() {
        // Scheduled into Personal; the wall has since switched to Work and loaded that.
        val current = ScheduledMarks(
            eventIds = mapOf("t1" to "e1"),
            startTimes = mapOf("t1" to LocalDateTime.of(2026, 3, 29, 10, 0)),
            calendarIds = mapOf("t1" to "personal")
        )
        val result = reconcileScheduledMarks(
            current = current,
            loaded = ScheduledMarks(emptyMap(), emptyMap()),
            rangeStart = LocalDate.of(2026, 3, 29),
            rangeEnd = LocalDate.of(2026, 3, 31),
            loadedCalendarId = "work"
        )
        assertEquals(mapOf("t1" to "e1"), result.eventIds)
        assertEquals(mapOf("t1" to "personal"), result.calendarIds)
    }

    @Test
    fun `a mark whose event is in the loaded calendar and missing from it is dropped`() {
        val current = ScheduledMarks(
            eventIds = mapOf("t1" to "e1"),
            startTimes = mapOf("t1" to LocalDateTime.of(2026, 3, 29, 10, 0)),
            calendarIds = mapOf("t1" to "personal")
        )
        val result = reconcileScheduledMarks(
            current = current,
            loaded = ScheduledMarks(emptyMap(), emptyMap()),
            rangeStart = LocalDate.of(2026, 3, 29),
            rangeEnd = LocalDate.of(2026, 3, 31),
            loadedCalendarId = "personal"
        )
        assertTrue(result.eventIds.isEmpty())
        assertTrue(result.calendarIds.isEmpty())
    }

    @Test
    fun `a mark outside the loaded range is kept`() {
        val current = marks(Triple("t1", "e1", LocalDateTime.of(2026, 4, 20, 10, 0)))
        val result = reconcileScheduledMarks(
            current = current,
            loaded = ScheduledMarks(emptyMap(), emptyMap()),
            rangeStart = LocalDate.of(2026, 3, 29),
            rangeEnd = LocalDate.of(2026, 3, 31)
        )
        assertEquals(mapOf("t1" to "e1"), result.eventIds)
    }

    @Test
    fun `a mark whose event is in the load is kept and takes the new time`() {
        val current = marks(Triple("t1", "e1", LocalDateTime.of(2026, 3, 29, 10, 0)))
        val moved = marks(Triple("t1", "e1", LocalDateTime.of(2026, 3, 30, 14, 0)))
        val result = reconcileScheduledMarks(
            current = current,
            loaded = moved,
            rangeStart = LocalDate.of(2026, 3, 29),
            rangeEnd = LocalDate.of(2026, 3, 31)
        )
        assertEquals(LocalDateTime.of(2026, 3, 30, 14, 0), result.startTimes["t1"])
    }

    @Test
    fun `new marks from a load are added`() {
        val loaded = marks(Triple("t2", "e2", LocalDateTime.of(2026, 3, 29, 9, 0)))
        val result = reconcileScheduledMarks(
            current = ScheduledMarks(emptyMap(), emptyMap()),
            loaded = loaded,
            rangeStart = LocalDate.of(2026, 3, 29),
            rangeEnd = LocalDate.of(2026, 3, 29)
        )
        assertEquals(mapOf("t2" to "e2"), result.eventIds)
    }

    // ── A filter chip narrows the list ───────────────────────────────────────

    @Test
    fun `narrowTaskListsToMatches keeps only the matching tasks and drops empty lists`() {
        val lists = listOf(
            list("a", task("1", dueDate = today.minusDays(2)), task("2")),
            list("b", task("3"))
        )
        val matches = filterTasks(lists, null, setOf(TaskFilter.OVERDUE), today)
        val result = narrowTaskListsToMatches(lists, matches)
        assertEquals(listOf("a"), ids(result))
        assertEquals(listOf("1"), result[0].tasks.map { it.id })
    }

    // ── The Purchases list sorts last and keeps its own order ────────────────

    private fun purchasesList(
        vararg tasks: Task,
        updatedAt: LocalDateTime = noon.plusDays(30)
    ) = TaskListWithTasks(
        taskList = TaskList(id = "purchases", title = "Purchases", updatedAt = updatedAt),
        tasks = tasks.toList()
    )

    private fun purchase(
        id: String,
        ordered: Boolean = false,
        kind: PurchaseKind = PurchaseKind.NEED,
        isCompleted: Boolean = false,
        dueDate: LocalDate? = null
    ) = task(id, dueDate = dueDate, isCompleted = isCompleted)
        .copy(position = id, purchase = PurchaseInfo(ordered = ordered, kind = kind))

    @Test
    fun `the Purchases list sorts after every other list whatever its due dates`() {
        val purchases = purchasesList(purchase("p1", dueDate = today.minusDays(10)))
        val dated = list("dated", task("a", dueDate = today.plusDays(30)))
        val undated = list("undated", task("b"))

        assertEquals(
            listOf("dated", "undated", "purchases"),
            ids(sortTaskListsByNearestDueDate(listOf(purchases, dated, undated)))
        )
    }

    @Test
    fun `the Purchases list sorts last even when it was updated most recently`() {
        val purchases = purchasesList(purchase("p1"), updatedAt = noon.plusDays(90))
        val other = list("other", task("a"))

        assertEquals(
            listOf("other", "purchases"),
            ids(normalizeTaskLists(listOf(purchases, other), today))
        )
    }

    @Test
    fun `other lists keep their due date order ahead of Purchases`() {
        val late = list("late", task("a", dueDate = today.plusDays(9)))
        val soon = list("soon", task("b", dueDate = today.plusDays(1)))
        val purchases = purchasesList(purchase("p1"))

        assertEquals(
            listOf("soon", "late", "purchases"),
            ids(normalizeTaskLists(listOf(purchases, late, soon), today))
        )
    }

    @Test
    fun `tasks in the Purchases list use the purchase order`() {
        val purchases = purchasesList(
            purchase("bought", isCompleted = true),
            purchase("wish", kind = PurchaseKind.WISH),
            purchase("ordered", ordered = true),
            purchase("need")
        )

        val sorted = normalizeTaskLists(listOf(purchases), today).single()

        assertEquals(listOf("need", "ordered", "wish", "bought"), sorted.tasks.map { it.id })
    }

    @Test
    fun `ticking a purchase keeps the Purchases order`() {
        val purchases = purchasesList(purchase("need1"), purchase("need2"), purchase("wish", kind = PurchaseKind.WISH))

        val updated = updateTaskAcrossLists(listOf(purchases), "need1", today) { it.copy(isCompleted = true) }!!

        assertEquals(listOf("need2", "wish", "need1"), updated.single().tasks.map { it.id })
    }

    @Test
    fun `marking a purchase ordered moves it behind the ones not ordered`() {
        val purchases = purchasesList(purchase("need1"), purchase("need2"))

        val updated = updateTaskAcrossLists(listOf(purchases), "need1", today) {
            it.copy(purchase = it.purchase.copy(ordered = true))
        }!!

        assertEquals(listOf("need2", "need1"), updated.single().tasks.map { it.id })
    }

    @Test
    fun `an ordinary list is not given the purchase order`() {
        val plain = list("plain", task("a", priority = TaskPriority.NORMAL), task("b", priority = TaskPriority.HIGH))

        val sorted = normalizeTaskLists(listOf(plain), today).single()

        assertEquals(listOf("b", "a"), sorted.tasks.map { it.id })
    }

    @Test
    fun `mergeFetchedLists reuses the wall's task object when the fetched one is equal`() {
        val onWall = task("a", dueDate = today)
        val changed = task("b", dueDate = today)
        val local = listOf(list("L", onWall, changed))
        val fetched = listOf(
            FetchedList(
                TaskList("L", "List L", noon),
                listOf(onWall.copy(), changed.copy(title = "renamed"))
            )
        )
        val merged = mergeFetchedLists(fetched, local).single().tasks
        assertTrue(merged[0] === onWall)
        assertEquals("renamed", merged[1].title)
    }

    @Test
    fun `buildSyncedLists hands back the wall's own list when a sync changed nothing`() {
        val local = listOf(
            list("L", task("a", dueDate = today), task("b", dueDate = today.plusDays(1)))
        )
        val fetched = listOf(
            FetchedList(local[0].taskList.copy(), local[0].tasks.map { it.copy() })
        )
        val built = buildSyncedLists(fetched, local, emptySet(), null, today)
        assertTrue(built[0] === local[0])
    }

    @Test
    fun `a reorder step holds through a sync that still has the old positions`() {
        val server = listOf(at("a", "01"), at("b", "02"), at("c", "03"))
        val moved = moveTaskOneStep(server, "a", 1, today)!!
        val local = listOf(list("L", *moved.toTypedArray()))
        val fetched = listOf(FetchedList(local[0].taskList.copy(), server.map { it.copy() }))

        // Reorder mode still open, and then the move still saving.
        val whileReordering = buildSyncedLists(fetched, local, emptySet(), "a", today)
        assertEquals(listOf("b", "a", "c"), shownTopLevel(whileReordering.single().tasks))
        val whileSaving = buildSyncedLists(fetched, local, setOf(orderKey("L")), null, today)
        assertEquals(listOf("b", "a", "c"), shownTopLevel(whileSaving.single().tasks))
    }
}
