package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ExistingTaskRef
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.ParsedVoiceTaskItem
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.capture.repository.createDayPlanClaudePrompt
import com.example.todowallapp.data.model.PurchaseCount
import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.PurchaseLink
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class SaveAndPlanTest {

    private val today = LocalDate.parse("2026-12-14")
    private val tomorrow = today.plusDays(1)

    private fun item(
        title: String,
        dueDate: LocalDate? = today,
        startTime: LocalTime? = null,
        sharedParentName: String? = null,
        parentTaskId: String? = null,
    ) = ParsedVoiceTaskItem(
        title = title,
        dueDate = dueDate,
        preferredTime = null,
        targetListId = null,
        newListName = null,
        parentTaskId = parentTaskId,
        confidence = 1f,
        duplicateOf = null,
        sharedParentName = sharedParentName,
        startTime = startTime
    )

    private fun response(intent: VoiceIntent, vararg items: ParsedVoiceTaskItem, said: String = "") =
        ParsedVoiceResponse(intent, items.toList(), clarification = null, rawTranscript = said)

    // ── When the offer shows ──────────────────────────────────────────

    @Test
    fun `two things for today with no time are offered`() {
        assertTrue(offersSaveAndPlan(response(VoiceIntent.ADD, item("Groceries"), item("Gym")), today))
    }

    @Test
    fun `one thing for today is not enough`() {
        assertFalse(offersSaveAndPlan(response(VoiceIntent.ADD, item("Groceries")), today))
    }

    @Test
    fun `items with a clock time, another day or no date do not count`() {
        val draft = response(
            VoiceIntent.ADD,
            item("Groceries"),
            item("Dentist", startTime = LocalTime.of(14, 0)),
            item("Taxes", dueDate = tomorrow),
            item("Someday", dueDate = null)
        )
        assertFalse(offersSaveAndPlan(draft, today))
    }

    @Test
    fun `subtasks do not count, since the planner only sees top-level tasks`() {
        val draft = response(
            VoiceIntent.ADD,
            item("Groceries"),
            item("Milk", sharedParentName = "Groceries"),
            item("Paint", parentTaskId = "existing")
        )
        assertFalse(offersSaveAndPlan(draft, today))
    }

    @Test
    fun `only an add is offered`() {
        for (intent in VoiceIntent.values().filter { it != VoiceIntent.ADD }) {
            assertFalse(intent.name, offersSaveAndPlan(response(intent, item("A"), item("B")), today))
        }
    }

    @Test
    fun `blank titles do not count`() {
        assertFalse(offersSaveAndPlan(response(VoiceIntent.ADD, item("Groceries"), item("  ")), today))
    }

    // ── What the planner is told ──────────────────────────────────────

    @Test
    fun `the request names the saved tasks and asks for each block to be linked`() {
        val text = saveAndPlanRequestText(
            response(VoiceIntent.ADD, item("Groceries"), item("Gym"), said = "groceries and gym today"),
            today,
            eventsOnCalendar = true
        )
        assertTrue(text, text.startsWith("Plan my day. I just saved these as tasks for today: Groceries, Gym."))
        assertTrue(text, text.contains("link each block to its task"))
        assertFalse(text, text.contains("calendar"))
        assertFalse(text, text.contains("another day"))
        // The spoken words are not repeated: they can name items for other days.
        assertFalse(text, text.contains("groceries and gym today"))
    }

    private val mixedDraft = response(
        VoiceIntent.ADD,
        item("Groceries"),
        item("Gym"),
        item("Dentist", startTime = LocalTime.of(14, 0)),
        item("Taxes", dueDate = tomorrow),
        item("Haircut", dueDate = tomorrow, startTime = LocalTime.of(10, 0)),
        item("Someday", dueDate = null),
        said = "groceries, gym, dentist at 2, taxes tomorrow, haircut tomorrow at 10"
    )

    @Test
    fun `a mixed draft asks to schedule only today's untimed items`() {
        val text = saveAndPlanRequestText(mixedDraft, today, eventsOnCalendar = true)
        assertTrue(text, text.contains("for today: Groceries, Gym. Schedule each of them"))
    }

    @Test
    fun `a mixed draft lists only today's timed items as already on the calendar`() {
        val text = saveAndPlanRequestText(mixedDraft, today, eventsOnCalendar = true)
        assertTrue(text, text.contains("do not schedule them a second time: Dentist at 14:00."))
        assertFalse(text, text.contains("Haircut at"))
    }

    @Test
    fun `a mixed draft names other days' items as not to be scheduled today`() {
        val text = saveAndPlanRequestText(mixedDraft, today, eventsOnCalendar = true)
        assertTrue(text, text.endsWith("Do not schedule them today: Taxes, Haircut, Someday."))
        assertFalse(text, text.contains("taxes tomorrow"))
    }

    @Test
    fun `a timed item with no date lands on today`() {
        val text = saveAndPlanRequestText(
            response(VoiceIntent.ADD, item("Groceries"), item("Gym"), item("Drinks", dueDate = null, startTime = LocalTime.of(18, 0))),
            today,
            eventsOnCalendar = true
        )
        assertTrue(text, text.contains("a second time: Drinks at 18:00."))
        assertFalse(text, text.contains("another day"))
    }

    @Test
    fun `without the calendar a mixed draft places only today's timed items`() {
        val text = saveAndPlanRequestText(mixedDraft, today, eventsOnCalendar = false)
        assertTrue(text, text.contains("Schedule each one at that time: Dentist at 14:00."))
        assertFalse(text, text.contains("Haircut at"))
    }

    // ── When the planner opens ────────────────────────────────────────

    @Test
    fun `the planner opens only after a full save while he is still on the draft`() {
        assertTrue(plansAfterSave(VoiceOutcome.Done))
        assertFalse(plansAfterSave(VoiceOutcome.Done, leftTheDraft = true))
        assertFalse(plansAfterSave(VoiceOutcome.NothingToDo))
        assertFalse(plansAfterSave(VoiceOutcome.Failed(RuntimeException("x"), unsaved = listOf(item("Gym")))))
        // Every task saved but a new list could not be made: still not a full save.
        assertFalse(plansAfterSave(VoiceOutcome.Failed(null, unsaved = emptyList())))
    }

    @Test
    fun `timed items already on the calendar must not be scheduled again`() {
        val text = saveAndPlanRequestText(
            response(VoiceIntent.ADD, item("Groceries"), item("Gym"), item("Dentist", startTime = LocalTime.of(14, 0))),
            today,
            eventsOnCalendar = true
        )
        assertTrue(text, text.contains("already in EXISTING CALENDAR EVENTS"))
        assertTrue(text, text.contains("do not schedule them a second time: Dentist at 14:00."))
        assertFalse(text, text.contains("for today: Groceries, Gym, Dentist"))
    }

    @Test
    fun `without the calendar timed items are tasks to place at their time`() {
        val text = saveAndPlanRequestText(
            response(VoiceIntent.ADD, item("Groceries"), item("Gym"), item("Dentist", startTime = LocalTime.of(9, 30))),
            today,
            eventsOnCalendar = false
        )
        assertTrue(text, text.contains("saved as tasks with the time in the title"))
        assertTrue(text, text.contains("Dentist at 09:30"))
        assertFalse(text, text.contains("EXISTING CALENDAR EVENTS"))
    }

    // ── Which tasks the planner sees ──────────────────────────────────

    private fun ref(id: String, due: LocalDate? = null, parentId: String? = null) =
        ExistingTaskRef(id = id, title = id, listId = "l", dueDate = due, parentId = parentId)

    @Test
    fun `tasks due today come first, each group keeping its order`() {
        val open = listOf(ref("a"), ref("b", today), ref("c", tomorrow), ref("d", today), ref("e", today.minusDays(3)))
        assertEquals(listOf("b", "d", "a", "c", "e"), orderTasksForPlan(open, today).map { it.id })
    }

    @Test
    fun `just-saved tasks come before everything, once, even if the refresh missed them`() {
        val open = listOf(ref("a"), ref("b", today), ref("new1", today))
        val saved = listOf(ref("new1", today), ref("new2", today), ref("child", today, parentId = "new1"))
        assertEquals(
            listOf("new1", "new2", "b", "a"),
            orderTasksForPlan(open, today, saved).map { it.id }
        )
    }

    @Test
    fun `tasks just saved for another day or with no date are not put first`() {
        val open = listOf(ref("a"), ref("b", today), ref("taxes", tomorrow), ref("someday"))
        val saved = listOf(ref("groceries", today), ref("taxes", tomorrow), ref("someday"))
        assertEquals(
            listOf("groceries", "b", "a", "taxes", "someday"),
            orderTasksForPlan(open, today, saved).map { it.id }
        )
    }

    private fun task(id: String, due: LocalDate? = null, done: Boolean = false, parentId: String? = null) =
        Task(id = id, title = id, dueDate = due, isCompleted = done, parentId = parentId)

    @Test
    fun `the cap cannot cut off today's tasks or the ones just saved`() {
        val many = (1..50).map { task("old$it") }
        val lists = listOf(
            TaskListWithTasks(TaskList("home", "Home"), many + task("todayTask", today)),
            TaskListWithTasks(TaskList("errands", "Errands"), listOf(task("done", today, done = true), task("sub", today, parentId = "old1")))
        )
        val justSaved = listOf(ExistingTaskRef(id = "fresh", title = "Groceries", listId = "errands", dueDate = today))

        val refs = dayPlanTaskRefs(lists, today, justSaved)

        assertEquals(DAY_PLAN_TASK_LIMIT, refs.size)
        assertEquals(listOf("fresh", "todayTask"), refs.take(2).map { it.id })
        assertEquals("Errands", refs.first().listTitle)
        assertEquals("Home", refs[1].listTitle)
        assertFalse(refs.any { it.id == "done" || it.id == "sub" })
    }

    // ── Purchases and the planner ─────────────────────────────────────

    private fun purchase(
        id: String,
        link: PurchaseLink?,
        ordered: Boolean = false,
        kind: PurchaseKind = PurchaseKind.NEED,
        done: Boolean = false,
        due: LocalDate? = null
    ) = Task(
        id = id,
        title = "Item $id",
        dueDate = due,
        isCompleted = done,
        purchase = PurchaseInfo(link = link, ordered = ordered, kind = kind)
    )

    private fun purchasesList(vararg items: Task) =
        TaskListWithTasks(TaskList("purchases", "Purchases"), items.toList())

    @Test
    fun `the planner is never shown an item of the Purchases list`() {
        val lists = listOf(
            TaskListWithTasks(TaskList("car", "Car repair"), listOf(task("pads", today))),
            purchasesList(
                purchase("p1", PurchaseLink.ToTask("car", "pads", "Pads"), due = today),
                purchase("p2", null, due = today)
            )
        )
        val justSaved = listOf(ExistingTaskRef(id = "p3", title = "Wiper blades", listId = "purchases", dueDate = today))

        val refs = dayPlanTaskRefs(lists, today, justSaved)

        assertEquals(listOf("pads"), refs.map { it.id })
    }

    @Test
    fun `a task waiting on parts carries the counts of its own links only`() {
        val lists = listOf(
            TaskListWithTasks(
                TaskList("car", "Car repair"),
                listOf(task("pads", today), task("mechanic", today))
            ),
            TaskListWithTasks(TaskList("home", "Home"), listOf(task("shelf", today), task("laundry", today))),
            purchasesList(
                purchase("a", PurchaseLink.ToTask("car", "pads", "Pads")),
                purchase("b", PurchaseLink.ToTask("car", "pads", "Pads"), ordered = true),
                purchase("c", PurchaseLink.ToList("car", "Car repair")),
                purchase("d", PurchaseLink.ToTask("home", "shelf", "Shelf"), ordered = true),
                purchase("e", PurchaseLink.ToTask("home", "laundry", "Laundry"), kind = PurchaseKind.WISH),
                purchase("f", PurchaseLink.ToTask("home", "laundry", "Laundry"), done = true)
            )
        )

        val refs = dayPlanTaskRefs(lists, today).associateBy { it.id }

        assertEquals(PurchaseCount(toBuy = 1, ordered = 1), refs.getValue("pads").waitingOn)
        assertEquals(PurchaseCount(toBuy = 0, ordered = 1), refs.getValue("shelf").waitingOn)
        // A wish and a bought item hold nothing up.
        assertNull(refs.getValue("laundry").waitingOn)
    }

    @Test
    fun `a purchase linked to a whole list leaves that list's tasks unmarked`() {
        val lists = listOf(
            TaskListWithTasks(TaskList("car", "Car repair"), listOf(task("pads", today), task("mechanic", today))),
            purchasesList(purchase("c", PurchaseLink.ToList("car", "Car repair")))
        )

        val refs = dayPlanTaskRefs(lists, today)

        assertEquals(setOf("pads", "mechanic"), refs.map { it.id }.toSet())
        assertTrue(refs.all { it.waitingOn == null })
    }

    // ── The planner prompt ────────────────────────────────────────────

    @Test
    fun `the plan prompt schedules today's tasks by default and others only when mentioned`() {
        val prompt = createDayPlanClaudePrompt(
            rawTranscription = "plan my day",
            existingEvents = emptyList(),
            existingTasks = listOf(ref("a", today)),
            targetDate = today,
            currentTime = LocalTime.of(8, 0)
        )
        val system = prompt.systemInstruction
        assertTrue(system, system.contains("every task in EXISTING GOOGLE TASKS that is due on the TARGET DATE"))
        assertTrue(system, system.contains("Schedule an overdue task, a task with no due date or a task due later only when the user mentions it."))
        assertTrue(system, system.contains("one due on the TARGET DATE that you are scheduling"))
        assertTrue(prompt.userContent, prompt.userContent.contains("those due on the target date are scheduled by default"))
    }

    @Test
    fun `the plan prompt shows tasks in the order it is given, up to the cap`() {
        val refs = (1..45).map { ref("t$it") }
        val user = createDayPlanClaudePrompt(
            rawTranscription = "plan my day",
            existingEvents = emptyList(),
            existingTasks = refs,
            targetDate = today,
            currentTime = LocalTime.of(8, 0)
        ).userContent
        assertTrue(user.contains("[id=t40,"))
        assertFalse(user.contains("[id=t41,"))
    }
}
