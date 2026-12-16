package com.example.todowallapp.capture

import android.accounts.Account
import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.ExistingTaskRef
import com.example.todowallapp.capture.repository.NewListOffer
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.ParsedVoiceTaskItem
import com.example.todowallapp.capture.repository.PreferredTime
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.RecurrenceFrequency
import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskMetadata
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.data.repository.CalendarRepository
import com.example.todowallapp.data.repository.TasksRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class VoiceCommandExecutorTest {

    private val tasks = FakeTasksRepository()
    private val executor = VoiceCommandExecutor(tasks)

    private fun item(
        title: String,
        targetListId: String? = null,
        newListName: String? = null,
        parentTaskId: String? = null,
        sharedParentName: String? = null,
        priority: TaskPriority = TaskPriority.NORMAL,
    ) = ParsedVoiceTaskItem(
        title = title,
        dueDate = null,
        preferredTime = null,
        targetListId = targetListId,
        newListName = newListName,
        parentTaskId = parentTaskId,
        confidence = 1f,
        duplicateOf = null,
        priority = priority,
        sharedParentName = sharedParentName
    )

    private fun response(intent: VoiceIntent, vararg items: ParsedVoiceTaskItem) =
        ParsedVoiceResponse(intent, items.toList(), clarification = null, rawTranscript = "")

    private fun options(
        override: String? = null,
        default: String? = "default",
        known: Set<String> = setOf("work", "default"),
        openTasks: List<ExistingTaskRef> = emptyList(),
    ) = VoiceAddOptions(
        overrideListId = override,
        defaultListId = default,
        resolveKnownListId = { id -> id?.takeIf { it in known } },
        openTasks = openTasks
    )

    private fun open(id: String, title: String, listId: String) = ExistingTaskRef(id, title, listId)

    @Test
    fun `add to an existing list creates no list`() = runTest {
        val outcome = executor.add(
            response(VoiceIntent.ADD, item("Milk", targetListId = "work")),
            options()
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertTrue(tasks.createdLists.isEmpty())
        assertEquals(listOf("work" to "Milk"), tasks.createdTasks.map { it.listId to it.title })
    }

    @Test
    fun `add with a new list name creates the list once, then the tasks and subtasks under it`() = runTest {
        val outcome = executor.add(
            response(
                VoiceIntent.ADD,
                item("Buy tent", newListName = "Camping"),
                item("Buy stove", newListName = "Camping", parentTaskId = "parent-1"),
            ),
            options()
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(listOf("Camping"), tasks.createdLists)
        assertEquals(
            listOf(
                Triple("list-Camping", "Buy tent", null),
                Triple("list-Camping", "Buy stove", "parent-1"),
            ),
            tasks.createdTasks.map { Triple(it.listId, it.title, it.parentId) }
        )
    }

    @Test
    fun `add prefers the override list, then the target list, then the default`() = runTest {
        executor.add(
            response(VoiceIntent.ADD, item("A", targetListId = "work")),
            options(override = "default")
        )
        executor.add(
            response(VoiceIntent.ADD, item("B", targetListId = "work")),
            options()
        )
        executor.add(
            response(VoiceIntent.ADD, item("C", targetListId = "unknown")),
            options()
        )

        assertEquals(listOf("default", "work", "default"), tasks.createdTasks.map { it.listId })
    }

    @Test
    fun `add skips blank titles and tasks with no list`() = runTest {
        val outcome = executor.add(
            response(VoiceIntent.ADD, item("  "), item("Orphan")),
            options(default = null)
        )

        // Nothing was saved, so this must not look like a success.
        assertEquals(VoiceOutcome.NothingToDo, outcome)
        assertTrue(tasks.createdTasks.isEmpty())
    }

    @Test
    fun `add that saves one task and skips a blank one is done`() = runTest {
        val outcome = executor.add(
            response(VoiceIntent.ADD, item("  "), item("Milk", targetListId = "work")),
            options()
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(listOf("Milk"), tasks.createdTasks.map { it.title })
    }

    @Test
    fun `add reports a failed list creation but still saves to the default list`() = runTest {
        tasks.failCreateList = IOException("no list")

        val outcome = executor.add(
            response(VoiceIntent.ADD, item("Milk", newListName = "Groceries")),
            options()
        )

        assertTrue(outcome is VoiceOutcome.Failed)
        assertSame(tasks.failCreateList, (outcome as VoiceOutcome.Failed).error)
        assertEquals(listOf("default"), tasks.createdTasks.map { it.listId })
    }

    @Test
    fun `add reports a failed task creation`() = runTest {
        tasks.failCreateTask = IOException("offline")

        val outcome = executor.add(
            response(VoiceIntent.ADD, item("Milk", targetListId = "work")),
            options()
        )

        outcome as VoiceOutcome.Failed
        assertSame(tasks.failCreateTask, outcome.error)
        assertEquals(listOf("Milk"), outcome.unsaved.map { it.title })
    }

    @Test
    fun `a failed add hands back its unsaved tasks pinned to their list and parent`() = runTest {
        tasks.failCreateTask = IOException("offline")

        val outcome = executor.add(
            response(VoiceIntent.ADD, item("Buy stove", newListName = "Camping", parentTaskId = "parent-1")),
            options()
        ) as VoiceOutcome.Failed

        val retry = outcome.unsaved.single()
        assertEquals("list-Camping", retry.targetListId)
        assertEquals(null, retry.newListName)
        assertEquals("parent-1", retry.parentTaskId)
    }

    @Test
    fun `add groups shared-parent tasks under one new parent`() = runTest {
        executor.add(
            response(
                VoiceIntent.ADD,
                item("Socks", targetListId = "work", sharedParentName = "Packing"),
                item("Shirts", targetListId = "work", sharedParentName = "Packing"),
            ),
            options()
        )

        assertEquals(listOf("Packing", "Socks", "Shirts"), tasks.createdTasks.map { it.title })
        assertEquals(listOf(null, "task-1", "task-1"), tasks.createdTasks.map { it.parentId })
    }

    @Test
    fun `add puts children under the parent entry Claude returned instead of making a second one`() = runTest {
        executor.add(
            response(
                VoiceIntent.ADD,
                item("Buy bananas", targetListId = "work", sharedParentName = "Go to grocery store"),
                item("Go to grocery store", targetListId = "work"),
                item("Buy apples", targetListId = "work", sharedParentName = "go to grocery store!"),
            ),
            options()
        )

        assertEquals(
            listOf("Go to grocery store", "Buy bananas", "Buy apples"),
            tasks.createdTasks.map { it.title }
        )
        assertEquals(listOf(null, "task-1", "task-1"), tasks.createdTasks.map { it.parentId })
    }

    @Test
    fun `a parent entry that already exists as an open task is not made again`() = runTest {
        val outcome = executor.add(
            response(
                VoiceIntent.ADD,
                item("Renovation", targetListId = "work"),
                item("Buy paint", targetListId = "work", sharedParentName = "Renovation"),
                item("Get brushes", targetListId = "work", sharedParentName = "Renovation"),
            ),
            options(openTasks = listOf(open("existing", "Renovation", "home")))
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(listOf("Buy paint", "Get brushes"), tasks.createdTasks.map { it.title })
        assertEquals(listOf("existing", "existing"), tasks.createdTasks.map { it.parentId })
        assertEquals(listOf("home", "home"), tasks.createdTasks.map { it.listId })
    }

    @Test
    fun `parent lookup 1 - an exact title match reuses the open task`() = runTest {
        executor.add(
            response(VoiceIntent.ADD, item("Socks", targetListId = "work", sharedParentName = "packing")),
            options(openTasks = listOf(open("existing", "Packing", "work")))
        )

        assertEquals(listOf("Socks"), tasks.createdTasks.map { it.title })
        assertEquals("existing", tasks.createdTasks.single().parentId)
    }

    @Test
    fun `parent lookup 2 - a title that contains the name matches when only one does`() = runTest {
        executor.add(
            response(VoiceIntent.ADD, item("Socks", targetListId = "work", sharedParentName = "Packing")),
            options(openTasks = listOf(
                open("trip", "Packing for the cabin trip", "work"),
                open("other", "Call the dentist", "work"),
            ))
        )

        assertEquals(listOf("Socks"), tasks.createdTasks.map { it.title })
        assertEquals("trip", tasks.createdTasks.single().parentId)
    }

    @Test
    fun `parent lookup 3 - two titles that both contain the name match nothing, so the parent is made`() = runTest {
        executor.add(
            response(VoiceIntent.ADD, item("Socks", targetListId = "work", sharedParentName = "Packing")),
            options(openTasks = listOf(
                open("a", "Packing for the cabin", "work"),
                open("b", "Packing for the move", "default"),
            ))
        )

        assertEquals(listOf("Packing", "Socks"), tasks.createdTasks.map { it.title })
        assertEquals(listOf(null, "task-1"), tasks.createdTasks.map { it.parentId })
    }

    @Test
    fun `parent lookup 4 - a parent in another list takes the child into that list`() = runTest {
        executor.add(
            response(VoiceIntent.ADD, item("Socks", targetListId = "work", sharedParentName = "Packing")),
            options(openTasks = listOf(open("existing", "Packing", "default")))
        )

        val saved = tasks.createdTasks.single()
        assertEquals("existing", saved.parentId)
        assertEquals("default", saved.listId)
    }

    @Test
    fun `parent lookup - the id Claude gave moves the child into that task's list too`() = runTest {
        executor.add(
            response(VoiceIntent.ADD, item("Socks", targetListId = "work", parentTaskId = "existing")),
            options(openTasks = listOf(open("existing", "Packing", "default")))
        )

        val saved = tasks.createdTasks.single()
        assertEquals("existing", saved.parentId)
        assertEquals("default", saved.listId)
    }

    @Test
    fun `add always writes metadata notes`() = runTest {
        executor.add(
            response(
                VoiceIntent.ADD, item("Call", targetListId = "work", priority = TaskPriority.HIGH)
            ),
            options()
        )

        assertEquals("||PRIORITY:high||", tasks.createdTasks.single().notes)
    }

    @Test
    fun `complete and delete hit the target ids`() = runTest {
        val target = executor.resolveTarget(
            response(VoiceIntent.COMPLETE, item("Milk", parentTaskId = "t1"))
        ) { "list-of-$it" }!!

        assertEquals(VoiceTarget("t1", "list-of-t1"), target)
        assertTrue(executor.complete(target).isSuccess)
        assertEquals(VoiceOutcome.Done, executor.delete(target))
        assertEquals(listOf("list-of-t1" to "t1"), tasks.completed)
        assertEquals(listOf("list-of-t1" to "t1"), tasks.deleted)
    }

    @Test
    fun `resolveTarget finds nothing without a task, an id or a list`() {
        val noTasks = response(VoiceIntent.COMPLETE)
        val noId = response(VoiceIntent.COMPLETE, item("Milk"))
        val withId = response(VoiceIntent.COMPLETE, item("Milk", parentTaskId = "t1"))

        assertNull(executor.resolveTarget(noTasks) { "list" })
        assertNull(executor.resolveTarget(noId) { "list" })
        assertNull(executor.resolveTarget(withId) { null })
    }

    @Test
    fun `complete and delete failures come back as failed outcomes`() = runTest {
        val target = VoiceTarget("t1", "work")
        tasks.failComplete = IOException("complete")
        tasks.failDelete = IOException("delete")

        assertSame(tasks.failComplete, executor.complete(target).exceptionOrNull())
        assertEquals(VoiceOutcome.Failed(tasks.failDelete), executor.delete(target))
    }

    @Test
    fun `reschedule sets the due date of the target and reports a failure`() = runTest {
        val target = VoiceTarget("t1", "work")
        val friday = LocalDate.parse("2026-12-18")

        assertEquals(VoiceOutcome.Done, executor.reschedule(target, friday))
        assertEquals(listOf(Triple("work", "t1", friday)), tasks.dueDateUpdates)
        assertEquals("Moved to Fri Dec 18", voiceRescheduleMessage(friday))
        assertEquals("Due date cleared", voiceRescheduleMessage(null))

        tasks.failUpdateDueDate = IOException("offline")
        assertEquals(VoiceOutcome.Failed(tasks.failUpdateDueDate), executor.reschedule(target, friday))
    }

    @Test
    fun `amend saves one task and ignores a failed list creation`() = runTest {
        tasks.failCreateList = IOException("no list")

        val outcome = executor.amend(
            response(VoiceIntent.AMEND, item("Milk", newListName = "Groceries", parentTaskId = "p")),
            options()
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(listOf("default" to "p"), tasks.createdTasks.map { it.listId to it.parentId })
    }

    @Test
    fun `a new list named Ledger log is never created and the task goes to the default list`() = runTest {
        val outcome = executor.add(
            response(VoiceIntent.ADD, item("Milk", newListName = " ledger LOG ")),
            options()
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertTrue(tasks.createdLists.isEmpty())
        assertEquals(listOf("default" to "Milk"), tasks.createdTasks.map { it.listId to it.title })
    }

    @Test
    fun `an amend naming Ledger log creates no list and saves to the default list`() = runTest {
        val outcome = executor.amend(
            response(VoiceIntent.AMEND, item("Milk", newListName = "Ledger log")),
            options()
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertTrue(tasks.createdLists.isEmpty())
        assertEquals(listOf("default"), tasks.createdTasks.map { it.listId })
    }

    @Test
    fun `amend with nothing usable makes no calls`() = runTest {
        assertEquals(VoiceOutcome.NothingToDo, executor.amend(response(VoiceIntent.AMEND), options()))
        assertEquals(
            VoiceOutcome.NothingToDo,
            executor.amend(response(VoiceIntent.AMEND, item(" ")), options())
        )
        assertEquals(
            VoiceOutcome.NothingToDo,
            executor.amend(response(VoiceIntent.AMEND, item("Milk")), options(default = null))
        )
        assertTrue(tasks.createdTasks.isEmpty())
    }

    @Test
    fun `amend failure comes back as a failed outcome`() = runTest {
        tasks.failCreateTask = IOException("offline")

        val outcome = executor.amend(response(VoiceIntent.AMEND, item("Milk")), options())

        assertEquals(VoiceOutcome.Failed(tasks.failCreateTask), outcome)
    }

    // ── Amending the task the last capture saved ─────────────────────

    private val friday = LocalDate.parse("2026-12-18")

    private fun saved(id: String = "t1", listId: String = "work") =
        ExistingTaskRef(id = id, title = "Dentist", listId = listId)

    @Test
    fun `amend with a saved task changes its due date in place and creates nothing`() = runTest {
        tasks.existing["work"] = listOf(Task(id = "t1", title = "Dentist", dueDate = today))

        val outcome = executor.amend(
            response(VoiceIntent.AMEND, item("Dentist").copy(dueDate = friday)),
            options(),
            lastSaved = saved()
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(listOf(Triple("work", "t1", friday)), tasks.dueDateUpdates)
        assertTrue(tasks.createdTasks.isEmpty())
        assertTrue(tasks.notesUpdates.isEmpty())
    }

    @Test
    fun `amend leaves a due date that is unchanged or not given alone`() = runTest {
        tasks.existing["work"] = listOf(Task(id = "t1", title = "Dentist", dueDate = friday))

        executor.amend(
            response(VoiceIntent.AMEND, item("Dentist").copy(dueDate = friday)),
            options(),
            lastSaved = saved()
        )
        executor.amend(response(VoiceIntent.AMEND, item("Dentist")), options(), lastSaved = saved())

        assertTrue(tasks.dueDateUpdates.isEmpty())
    }

    @Test
    fun `amend writes recurrence, priority and preferred time into the notes and keeps the user's notes`() = runTest {
        val weekly = RecurrenceRule(RecurrenceFrequency.WEEKLY, 1, "TUESDAY")
        tasks.existing["work"] = listOf(
            Task(
                id = "t1",
                title = "Dentist",
                notes = TaskMetadata.encode("bring forms", null, TaskPriority.NORMAL),
                cleanNotes = "bring forms"
            )
        )

        val outcome = executor.amend(
            response(
                VoiceIntent.AMEND,
                item("Dentist", priority = TaskPriority.HIGH)
                    .copy(recurrenceRule = weekly, preferredTime = PreferredTime.MORNING)
            ),
            options(),
            lastSaved = saved()
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(
            listOf(
                Triple(
                    "work",
                    "t1",
                    "||RECUR:weekly:1:TUESDAY||||PRIORITY:high||||PREFERRED:morning||bring forms"
                )
            ),
            tasks.notesUpdates
        )
    }

    @Test
    fun `amend keeps what the amendment does not carry`() = runTest {
        val monthly = RecurrenceRule(RecurrenceFrequency.MONTHLY, 1, "15")
        tasks.existing["work"] = listOf(
            Task(
                id = "t1",
                title = "Rent",
                notes = TaskMetadata.encode(null, monthly, TaskPriority.HIGH, "evening"),
                recurrenceRule = monthly,
                priority = TaskPriority.HIGH,
                preferredTime = "evening"
            )
        )

        executor.amend(
            response(VoiceIntent.AMEND, item("Rent").copy(dueDate = friday)),
            options(),
            lastSaved = saved()
        )

        // The notes already say the same thing, so only the due date is written.
        assertEquals(listOf(Triple("work", "t1", friday)), tasks.dueDateUpdates)
        assertTrue(tasks.notesUpdates.isEmpty())
    }

    @Test
    fun `amend creates a new task when the saved one is gone or already completed`() = runTest {
        tasks.existing["work"] = listOf(Task(id = "t1", title = "Dentist", isCompleted = true))

        val outcome = executor.amend(
            response(VoiceIntent.AMEND, item("Dentist")),
            options(),
            lastSaved = saved()
        )
        val missing = executor.amend(
            response(VoiceIntent.AMEND, item("Dentist")),
            options(),
            lastSaved = saved(id = "other")
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(VoiceOutcome.Done, missing)
        assertEquals(listOf("default", "default"), tasks.createdTasks.map { it.listId })
    }

    @Test
    fun `amend in place reports a failed read or write and creates nothing`() = runTest {
        tasks.existing["work"] = listOf(Task(id = "t1", title = "Dentist"))
        val amended = response(VoiceIntent.AMEND, item("Dentist").copy(dueDate = friday))

        tasks.failGetTasks = IOException("offline")
        assertEquals(
            VoiceOutcome.Failed(tasks.failGetTasks),
            executor.amend(amended, options(), lastSaved = saved())
        )

        tasks.failGetTasks = null
        tasks.failUpdateDueDate = IOException("offline")
        assertEquals(
            VoiceOutcome.Failed(tasks.failUpdateDueDate),
            executor.amend(amended, options(), lastSaved = saved())
        )
        assertTrue(tasks.createdTasks.isEmpty())
    }

    @Test
    fun `amend renames the saved task when the title changed`() = runTest {
        tasks.existing["work"] = listOf(Task(id = "t1", title = "Dentist"))
        var kept: ExistingTaskRef? = null

        val outcome = executor.amend(
            response(VoiceIntent.AMEND, item("Dentist checkup")),
            options(),
            lastSaved = saved(),
            onSaved = { kept = it }
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(listOf(Triple("work", "t1", "Dentist checkup")), tasks.titleUpdates)
        assertTrue(tasks.createdTasks.isEmpty())
        assertEquals("Dentist checkup", kept?.title)
        assertEquals("t1", kept?.id)
    }

    @Test
    fun `amend leaves an unchanged title alone`() = runTest {
        tasks.existing["work"] = listOf(Task(id = "t1", title = "Dentist"))

        executor.amend(response(VoiceIntent.AMEND, item(" Dentist ")), options(), lastSaved = saved())

        assertTrue(tasks.titleUpdates.isEmpty())
    }

    @Test
    fun `amend moves the saved task to a different known list and hands back its new id`() = runTest {
        tasks.existing["work"] = listOf(Task(id = "t1", title = "Dentist"))
        var kept: ExistingTaskRef? = null

        val outcome = executor.amend(
            response(VoiceIntent.AMEND, item("Dentist", targetListId = "default")),
            options(),
            lastSaved = saved(),
            onSaved = { kept = it }
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(listOf(Triple("work", "t1", "default")), tasks.moves)
        assertEquals("t1-moved", kept?.id)
        assertEquals("default", kept?.listId)
        assertTrue(tasks.createdTasks.isEmpty())
    }

    @Test
    fun `a voice move writes the manual flag on the moved task and keeps its notes`() = runTest {
        tasks.existing["work"] = listOf(Task(id = "t1", title = "Dentist"))
        tasks.notesAfterMove = "||CAT:Hardware||Ask about the quote"

        val outcome = executor.amend(
            response(VoiceIntent.AMEND, item("Dentist", targetListId = "default")),
            options(),
            lastSaved = saved()
        )

        assertEquals(VoiceOutcome.Done, outcome)
        val write = tasks.notesUpdates.last()
        assertEquals("default", write.first)
        assertEquals("t1-moved", write.second)
        val decoded = TaskMetadata.decode(write.third)
        assertTrue(decoded.purchase.manuallySet)
        assertEquals("Hardware", decoded.purchase.category)
        assertEquals("Ask about the quote", decoded.cleanNotes)
    }

    @Test
    fun `a voice move of an already flagged task writes no second time`() = runTest {
        tasks.existing["work"] = listOf(Task(id = "t1", title = "Dentist"))
        tasks.notesAfterMove = "||MANUAL:1||"

        executor.amend(
            response(VoiceIntent.AMEND, item("Dentist", targetListId = "default")),
            options(),
            lastSaved = saved()
        )

        assertTrue(tasks.notesUpdates.none { it.second == "t1-moved" })
    }

    @Test
    fun `a voice move stays done when the flag write fails`() = runTest {
        tasks.existing["work"] = listOf(Task(id = "t1", title = "Dentist"))
        var kept: ExistingTaskRef? = null
        tasks.failUpdateNotes = IOException("offline")

        val outcome = executor.amend(
            response(VoiceIntent.AMEND, item("Dentist", targetListId = "default")),
            options(),
            lastSaved = saved(),
            onSaved = { kept = it }
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(1, tasks.moves.size)
        assertEquals("t1-moved", kept?.id)
    }

    @Test
    fun `amend does not move to the same list, an unknown list or a subtask`() = runTest {
        tasks.existing["work"] = listOf(Task(id = "t1", title = "Dentist"))

        executor.amend(response(VoiceIntent.AMEND, item("Dentist", targetListId = "work")), options(), lastSaved = saved())
        executor.amend(response(VoiceIntent.AMEND, item("Dentist", targetListId = "nowhere")), options(), lastSaved = saved())
        executor.amend(
            response(VoiceIntent.AMEND, item("Dentist", targetListId = "default")),
            options(),
            lastSaved = saved().copy(parentId = "p1")
        )

        assertTrue(tasks.moves.isEmpty())
    }

    @Test
    fun `amend reports a failed move`() = runTest {
        tasks.existing["work"] = listOf(Task(id = "t1", title = "Dentist"))
        tasks.failMove = IOException("offline")

        val outcome = executor.amend(
            response(VoiceIntent.AMEND, item("Dentist", targetListId = "default")),
            options(),
            lastSaved = saved()
        )

        assertEquals(VoiceOutcome.Failed(tasks.failMove), outcome)
        assertTrue(tasks.createdTasks.isEmpty())
    }

    @Test
    fun `amend without a saved task hands back the new task`() = runTest {
        var kept: ExistingTaskRef? = null

        executor.amend(response(VoiceIntent.AMEND, item("Milk")), options(), onSaved = { kept = it })

        assertEquals("task-1", kept?.id)
        assertEquals("default", kept?.listId)
    }

    // ── Items with a clock time ──────────────────────────────────────

    private val calendar = FakeCalendarRepository()
    private val calendarExecutor = VoiceCommandExecutor(tasks, calendar)
    private val today = LocalDate.parse("2026-12-13")

    private fun timed(title: String) =
        item(title).copy(dueDate = today, startTime = LocalTime.of(16, 0))

    @Test
    fun `add saves an item with a clock time as a one hour calendar event, not a task`() = runTest {
        val outcome = calendarExecutor.add(
            response(VoiceIntent.ADD, timed("Driftwood bar with Austin and Nathan"), item("Do laundry")),
            options().copy(calendarAvailable = true)
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(
            listOf(
                FakeCalendarRepository.Created(
                    "Driftwood bar with Austin and Nathan",
                    today.atTime(16, 0),
                    today.atTime(17, 0)
                )
            ),
            calendar.created
        )
        assertEquals(listOf("Do laundry"), tasks.createdTasks.map { it.title })
    }

    @Test
    fun `the summary says where each saved item went`() = runTest {
        val summary = VoiceAddSummary()

        calendarExecutor.add(
            response(
                VoiceIntent.ADD,
                item("Milk", targetListId = "work"),
                item("Eggs", targetListId = "work"),
                item("Call mom"),
                timed("Dentist")
            ),
            options().copy(calendarAvailable = true),
            summary
        )

        val titles = mapOf("work" to "Errands", "default" to "Home")
        assertEquals("Added 2 to Errands, 1 to Home, 1 to calendar", voiceAddMessage(summary) { titles[it] })
    }

    @Test
    fun `the summary keeps each saved task with its real id, and no event`() = runTest {
        val summary = VoiceAddSummary()

        calendarExecutor.add(
            response(VoiceIntent.ADD, item("Milk", targetListId = "work"), item("Call mom"), timed("Dentist")),
            options().copy(calendarAvailable = true),
            summary
        )

        assertEquals(listOf("Milk", "Call mom"), summary.savedTasks.map { it.title })
        assertEquals(listOf("work", "default"), summary.savedTasks.map { it.listId })
        assertEquals(listOf("task-1", "task-2"), summary.savedTasks.map { it.id })
    }

    @Test
    fun `the summary counts a new list by its name and leaves out what failed`() = runTest {
        val summary = VoiceAddSummary()
        tasks.failCreateTask = IOException("offline")

        executor.add(response(VoiceIntent.ADD, item("Milk", newListName = "Camping")), options(), summary)
        assertNull(voiceAddMessage(summary) { null })

        tasks.failCreateTask = null
        executor.add(response(VoiceIntent.ADD, item("Tent", newListName = "Camping")), options(), summary)
        assertEquals("Added 1 to Camping", voiceAddMessage(summary) { null })
    }

    @Test
    fun `the message is shortened when items went to more than three places`() {
        val summary = VoiceAddSummary().apply {
            tasksPerList["a"] = 2
            tasksPerList["b"] = 1
            tasksPerList["c"] = 1
            events = 1
        }
        assertEquals("Added 5 across 4 places", voiceAddMessage(summary) { it })
    }

    @Test
    fun `an event goes to the calendar in the options, and to primary when none is given`() = runTest {
        calendarExecutor.add(
            response(VoiceIntent.ADD, timed("Dentist")),
            options().copy(calendarAvailable = true, calendarId = "wall-cal")
        )
        calendarExecutor.add(
            response(VoiceIntent.ADD, timed("Haircut")),
            options().copy(calendarAvailable = true)
        )

        assertEquals(listOf("wall-cal", "primary"), calendar.created.map { it.calendarId })
    }

    @Test
    fun `a timed item with a repeat becomes a repeating event that starts on a day the rule allows`() = runTest {
        val everyTuesday = RecurrenceRule(RecurrenceFrequency.WEEKLY, 1, "TUESDAY")

        val outcome = calendarExecutor.add(
            // 2026-12-13 is a Sunday, so the first Tuesday is the 15th.
            response(VoiceIntent.ADD, timed("Dentist").copy(recurrenceRule = everyTuesday)),
            options().copy(calendarAvailable = true)
        )

        assertEquals(VoiceOutcome.Done, outcome)
        val event = calendar.created.single()
        assertEquals(LocalDate.parse("2026-12-15").atTime(16, 0), event.start)
        assertEquals(LocalDate.parse("2026-12-15").atTime(17, 0), event.end)
        assertEquals(listOf("RRULE:FREQ=WEEKLY;BYDAY=TU"), event.recurrence)
    }

    @Test
    fun `a repeat that cannot be written safely gives a single event`() = runTest {
        calendarExecutor.add(
            response(
                VoiceIntent.ADD,
                timed("Dentist").copy(recurrenceRule = RecurrenceRule(RecurrenceFrequency.DAILY, 0, null))
            ),
            options().copy(calendarAvailable = true)
        )

        val event = calendar.created.single()
        assertNull(event.recurrence)
        assertEquals(today.atTime(16, 0), event.start)
    }

    @Test
    fun `without calendar access a timed item is saved as a task that keeps its time`() = runTest {
        val outcome = calendarExecutor.add(
            response(VoiceIntent.ADD, timed("Driftwood bar with Austin and Nathan")),
            options().copy(calendarAvailable = false)
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertTrue(calendar.created.isEmpty())
        assertEquals(
            listOf("Driftwood bar with Austin and Nathan 4 pm"),
            tasks.createdTasks.map { it.title }
        )
    }

    @Test
    fun `a calendar event that fails to save is handed back for a retry`() = runTest {
        calendar.failCreate = IOException("offline")
        val event = timed("Driftwood bar with Austin and Nathan")

        val outcome = calendarExecutor.add(
            response(VoiceIntent.ADD, event, item("Do laundry")),
            options().copy(calendarAvailable = true)
        )

        assertEquals(VoiceOutcome.Failed(calendar.failCreate, listOf(event)), outcome)
        assertEquals(listOf("Do laundry"), tasks.createdTasks.map { it.title })
    }

    @Test
    fun `time label drops the minutes on the hour`() {
        assertEquals("4 pm", item("x").copy(startTime = LocalTime.of(16, 0)).timeLabel())
        assertEquals("9:30 am", item("x").copy(startTime = LocalTime.of(9, 30)).timeLabel())
        assertNull(item("x").timeLabel())
    }

    private class FakeCalendarRepository : CalendarRepository {
        data class Created(
            val title: String,
            val start: LocalDateTime,
            val end: LocalDateTime,
            val calendarId: String = "primary",
            val recurrence: List<String>? = null
        )

        val created = mutableListOf<Created>()
        var failCreate: Throwable? = null

        override fun initialize(account: Account?) = Unit

        override suspend fun getCalendars(): Result<List<GoogleCalendar>> = Result.success(emptyList())

        override suspend fun getEventsForDateRange(
            startDate: LocalDate,
            endDateInclusive: LocalDate,
            calendarId: String
        ): Result<Map<LocalDate, List<CalendarEvent>>> = Result.success(emptyMap())

        override suspend fun createEvent(
            task: Task,
            startDateTime: LocalDateTime,
            endDateTime: LocalDateTime,
            calendarId: String
        ): Result<CalendarEvent> = error("voice never promotes an existing task")

        override suspend fun createEvent(
            title: String,
            startDateTime: LocalDateTime,
            endDateTime: LocalDateTime,
            calendarId: String,
            description: String?,
            recurrence: List<String>?
        ): Result<CalendarEvent> {
            failCreate?.let { return Result.failure(it) }
            created += Created(title, startDateTime, endDateTime, calendarId, recurrence)
            return Result.success(CalendarEvent(id = "e${created.size}", title = title))
        }

        override suspend fun deleteEvent(calendarId: String, eventId: String): Result<Unit> =
            Result.success(Unit)
    }

    private fun withOffer(vararg items: ParsedVoiceTaskItem, enabled: Boolean = true) = response(
        VoiceIntent.ADD, *items
    ).copy(newListOffer = NewListOffer("Camping trip", enabled))

    @Test
    fun `an offer left on makes the list once and saves the group and its subtasks in it`() = runTest {
        val outcome = executor.add(
            withOffer(
                item("Call mom", targetListId = "work"),
                item("Pack the car").copy(suggestedListName = "Camping trip"),
                item("Sleeping bags", sharedParentName = "Pack the car").copy(suggestedListName = "Camping trip"),
                item("Book site").copy(suggestedListName = "Camping trip"),
                item("Buy tent", targetListId = "work").copy(suggestedListName = "Camping trip")
            ),
            options()
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(listOf("Camping trip"), tasks.createdLists)
        assertEquals(
            // A parent is saved before the tasks that name it.
            listOf(
                "list-Camping trip" to "Pack the car",
                "work" to "Call mom",
                "list-Camping trip" to "Sleeping bags",
                "list-Camping trip" to "Book site",
                "list-Camping trip" to "Buy tent"
            ),
            tasks.createdTasks.map { it.listId to it.title }
        )
        assertEquals("task-1", tasks.createdTasks[2].parentId)
    }

    @Test
    fun `an offer switched off saves the group as it would have been`() = runTest {
        executor.add(
            withOffer(
                item("Tent").copy(suggestedListName = "Camping trip"),
                item("Stove").copy(suggestedListName = "Camping trip"),
                item("Site").copy(suggestedListName = "Camping trip"),
                enabled = false
            ),
            options()
        )

        assertTrue(tasks.createdLists.isEmpty())
        assertEquals(listOf("default", "default", "default"), tasks.createdTasks.map { it.listId })
    }

    // ---- spoken purchases ----

    private fun purchaseDraft(
        sentence: String = "I need to buy 2 brake pads",
        existingListId: String? = "purchases",
        enabled: Boolean = true,
    ): ParsedVoiceResponse {
        val capture = detectPurchase(sentence)!!.copy(enabled = enabled)
        val lists = listOfNotNull(existingListId?.let { ExistingListRef(it, "Purchases") })
        return buildPurchaseDraft(capture, lists, sentence)
    }

    private fun purchaseOptions(
        override: String? = null,
        purchasesListId: String? = "purchases",
        known: Set<String> = setOf("work", "default", "purchases"),
    ) = VoiceAddOptions(
        overrideListId = override,
        defaultListId = "default",
        resolveKnownListId = { id -> id?.takeIf { it in known } },
        purchasesListId = purchasesListId
    )

    @Test
    fun `a purchase on is saved in the Purchases list as an unsorted item with its quantity`() = runTest {
        val summary = VoiceAddSummary()
        val outcome = executor.add(purchaseDraft(), purchaseOptions(), summary)

        assertEquals(VoiceOutcome.Done, outcome)
        val saved = tasks.createdTasks.single()
        assertEquals("purchases", saved.listId)
        assertEquals("Brake pads", saved.title)
        // Unsorted: a quantity tag and nothing else, so no processed, category, link or wish mark.
        assertEquals("||QTY:2||", saved.notes)
        val info = TaskMetadata.decode(saved.notes).purchase
        assertEquals(2, info.quantity)
        assertEquals(PurchaseInfo(quantity = 2), info)
        assertTrue(tasks.createdLists.isEmpty())
        assertEquals("Added 1 to Purchases", voiceAddMessage(summary) { if (it == "purchases") "Purchases" else null })
    }

    @Test
    fun `a purchase with no quantity has no notes at all`() = runTest {
        executor.add(purchaseDraft("buy milk"), purchaseOptions())

        val saved = tasks.createdTasks.single()
        assertEquals("Milk", saved.title)
        assertNull(saved.notes)
        assertEquals("purchases", saved.listId)
    }

    @Test
    fun `with no Purchases list the save makes it once and the item goes in it`() = runTest {
        val summary = VoiceAddSummary()
        val outcome = executor.add(
            purchaseDraft(existingListId = null),
            purchaseOptions(purchasesListId = null),
            summary
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertEquals(listOf("Purchases"), tasks.createdLists)
        val saved = tasks.createdTasks.single()
        assertEquals("list-Purchases", saved.listId)
        assertEquals("Brake pads", saved.title)
        assertEquals("||QTY:2||", saved.notes)
        assertEquals("Added 1 to Purchases", voiceAddMessage(summary) { null })
    }

    @Test
    fun `a Purchases list that exists but had not loaded into the draft is not made twice`() = runTest {
        tasks.existingLists = listOf(TaskList(id = "purchases", title = "purchases "))
        val outcome = executor.add(
            purchaseDraft(existingListId = null),
            purchaseOptions(purchasesListId = null)
        )

        assertEquals(VoiceOutcome.Done, outcome)
        assertTrue(tasks.createdLists.isEmpty())
        assertEquals("purchases", tasks.createdTasks.single().listId)
    }

    @Test
    fun `a purchase switched off is an ordinary task with the full sentence in the default list`() = runTest {
        val summary = VoiceAddSummary()
        executor.add(purchaseDraft(enabled = false), purchaseOptions(), summary)

        val saved = tasks.createdTasks.single()
        assertEquals("default", saved.listId)
        assertEquals("I need to buy 2 brake pads", saved.title)
        assertNull(saved.notes)
        assertTrue(tasks.createdLists.isEmpty())
        assertEquals("Added 1 to Home", voiceAddMessage(summary) { if (it == "default") "Home" else null })
    }

    @Test
    fun `a purchase switched off with no Purchases list makes no list`() = runTest {
        executor.add(
            purchaseDraft(existingListId = null, enabled = false),
            purchaseOptions(purchasesListId = null)
        )

        assertTrue(tasks.createdLists.isEmpty())
        val saved = tasks.createdTasks.single()
        assertEquals("default", saved.listId)
        assertEquals("I need to buy 2 brake pads", saved.title)
    }

    @Test
    fun `picking another list on the phone saves an ordinary task there`() = runTest {
        executor.add(purchaseDraft(), purchaseOptions(override = "work"))

        val saved = tasks.createdTasks.single()
        assertEquals("work", saved.listId)
        assertEquals("I need to buy 2 brake pads", saved.title)
        assertNull(saved.notes)
    }

    @Test
    fun `picking the Purchases list itself keeps it a purchase`() = runTest {
        executor.add(purchaseDraft(), purchaseOptions(override = "purchases"))

        val saved = tasks.createdTasks.single()
        assertEquals("purchases", saved.listId)
        assertEquals("Brake pads", saved.title)
        assertEquals("||QTY:2||", saved.notes)
    }

    @Test
    fun `picking another list when no Purchases list exists makes no list`() = runTest {
        executor.add(
            purchaseDraft(existingListId = null),
            purchaseOptions(override = "work", purchasesListId = null)
        )

        assertTrue(tasks.createdLists.isEmpty())
        assertEquals("work", tasks.createdTasks.single().listId)
        assertEquals("I need to buy 2 brake pads", tasks.createdTasks.single().title)
    }

    @Test
    fun `a failed purchase save comes back still a purchase for the retry`() = runTest {
        tasks.failCreateTask = IOException("offline")
        val outcome = executor.add(purchaseDraft(), purchaseOptions())

        val unsaved = (outcome as VoiceOutcome.Failed).unsaved.single()
        assertEquals("purchases", unsaved.targetListId)
        assertEquals(2, unsaved.purchase?.quantity)

        tasks.failCreateTask = null
        executor.add(response(VoiceIntent.ADD, unsaved), purchaseOptions())
        assertEquals("||QTY:2||", tasks.createdTasks.single().notes)
    }

    @Test
    fun `the draft sheet and the executor agree on where a purchase goes`() = runTest {
        val home = TaskListWithTasks(TaskList("home", "Home"))
        val errands = TaskListWithTasks(TaskList("errands", "Errands"))
        val purchases = TaskListWithTasks(TaskList("purchases", "Purchases"))
        val lists = listOf(home, errands, purchases)
        for (enabled in listOf(true, false)) {
            for (override in listOf(null, "errands", "purchases")) {
                val fresh = FakeTasksRepository()
                val draft = purchaseDraft(enabled = enabled)
                val shown = draftDestinations(draft, lists, calendarAvailable = false, overrideListId = override)
                val options = buildVoiceAddOptions(
                    lists = lists, onScreenListId = null, overrideListId = override, calendarAvailable = false
                )
                VoiceCommandExecutor(fresh).add(draft, options)
                assertEquals(
                    "enabled=$enabled override=$override",
                    (shown.getValue(0) as DraftDestination.ExistingList).id,
                    fresh.createdTasks.single().listId
                )
            }
        }
    }

    private class FakeTasksRepository : TasksRepository {
        data class Created(
            val listId: String,
            val title: String,
            val parentId: String?,
            val notes: String?,
        )

        val createdLists = mutableListOf<String>()
        val createdTasks = mutableListOf<Created>()
        val completed = mutableListOf<Pair<String, String>>()
        val deleted = mutableListOf<Pair<String, String>>()
        var failCreateList: Throwable? = null
        var failCreateTask: Throwable? = null
        var failUpdateDueDate: Throwable? = null
        val dueDateUpdates = mutableListOf<Triple<String, String, LocalDate?>>()
        var failComplete: Throwable? = null
        var failDelete: Throwable? = null
        /** What [getTasks] returns, by list id. */
        val existing = mutableMapOf<String, List<Task>>()
        var failGetTasks: Throwable? = null
        var failUpdateNotes: Throwable? = null
        val notesUpdates = mutableListOf<Triple<String, String, String>>()

        override fun initialize(account: Account?) = Unit

        var existingLists: List<TaskList> = emptyList()

        override suspend fun getTaskLists(): Result<List<TaskList>> = Result.success(existingLists)

        override suspend fun getTasks(taskListId: String): Result<List<Task>> {
            failGetTasks?.let { return Result.failure(it) }
            return Result.success(existing[taskListId].orEmpty())
        }

        override suspend fun completeTask(taskListId: String, taskId: String): Result<Task> {
            failComplete?.let { return Result.failure(it) }
            completed += taskListId to taskId
            return Result.success(Task(id = taskId, title = ""))
        }

        override suspend fun uncompleteTask(taskListId: String, taskId: String): Result<Task> =
            Result.success(Task(id = taskId, title = ""))

        override suspend fun updateTaskDueDate(
            taskListId: String,
            taskId: String,
            dueDate: LocalDate?
        ): Result<Task> {
            failUpdateDueDate?.let { return Result.failure(it) }
            dueDateUpdates += Triple(taskListId, taskId, dueDate)
            return Result.success(Task(id = taskId, title = ""))
        }

        override suspend fun deleteTask(taskListId: String, taskId: String): Result<Unit> {
            failDelete?.let { return Result.failure(it) }
            deleted += taskListId to taskId
            return Result.success(Unit)
        }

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
        ): Result<Task> {
            failCreateTask?.let { return Result.failure(it) }
            createdTasks += Created(taskListId, title, parentId, notes)
            return Result.success(Task(id = "task-${createdTasks.size}", title = title))
        }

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
        ): Result<Task> {
            failUpdateNotes?.let { return Result.failure(it) }
            notesUpdates += Triple(taskListId, taskId, notes)
            return Result.success(Task(id = taskId, title = ""))
        }

        val titleUpdates = mutableListOf<Triple<String, String, String>>()
        val moves = mutableListOf<Triple<String, String, String>>()
        var failMove: Throwable? = null
        /** The raw notes Google hands back with a moved task. */
        var notesAfterMove: String? = null

        override suspend fun updateTaskTitle(
            taskListId: String,
            taskId: String,
            title: String
        ): Result<Task> {
            titleUpdates += Triple(taskListId, taskId, title)
            return Result.success(Task(id = taskId, title = title))
        }

        override suspend fun moveTaskToList(
            fromListId: String,
            taskId: String,
            toListId: String
        ): Result<Task> {
            failMove?.let { return Result.failure(it) }
            moves += Triple(fromListId, taskId, toListId)
            val decoded = TaskMetadata.decode(notesAfterMove)
            return Result.success(
                Task(
                    id = "$taskId-moved",
                    title = "",
                    notes = notesAfterMove,
                    recurrenceRule = decoded.recurrenceRule,
                    priority = decoded.priority,
                    cleanNotes = decoded.cleanNotes,
                    preferredTime = decoded.preferredTime,
                    purchase = decoded.purchase
                )
            )
        }
    }
}
