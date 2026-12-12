package com.example.todowallapp.capture.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** A plan block may only link to a Google Task that really exists. */
class ClaudeDayPlanTaskLinkTest {

    private val tasks = listOf(
        ExistingTaskRef(id = "task-abc", title = "Call the bank", listId = "list-1", listTitle = "Errands"),
        ExistingTaskRef(id = "task-xyz", title = "Buy paint", listId = "list-2", listTitle = "House")
    )
    private val date = LocalDate.parse("2026-12-12")
    private val repository = ClaudeCaptureRepository()

    private fun prompt() = createDayPlanClaudePrompt(
        rawTranscription = "call the bank and buy paint",
        existingEvents = emptyList(),
        existingTasks = tasks,
        targetDate = date,
        currentTime = LocalTime.of(8, 0)
    )

    private fun planJson(vararg blocks: String) = """
        {"targetDate":"2026-12-12","confidence":0.9,"warning":null,"summary":"x",
         "blocks":[${blocks.joinToString(",")}]}
    """.trimIndent()

    private fun block(title: String, start: String, end: String, taskId: String?, listId: String?) = """
        {"title":"$title","startTime":"$start","endTime":"$end","category":"ERRAND","isExistingEvent":false,
         "existingEventId":null,"notes":null,
         "sourceTaskId":${taskId?.let { "\"$it\"" }},"sourceTaskListId":${listId?.let { "\"$it\"" }},
         "confidence":0.9,"flexibility":"FLEXIBLE"}
    """.trimIndent()

    // ── The prompt carries the ids ────────────────────────────────────

    @Test
    fun `each task line in the prompt shows its task id and list id`() {
        val user = prompt().userContent
        assertTrue(user, user.contains("- Call the bank [id=task-abc, listId=list-1] (list: Errands)"))
        assertTrue(user, user.contains("- Buy paint [id=task-xyz, listId=list-2] (list: House)"))
    }

    @Test
    fun `rule 7 tells the model to copy the ids and never invent them`() {
        val system = prompt().systemInstruction
        assertTrue(system.contains("[id=..., listId=...]"))
        assertTrue(system.contains("never invent one"))
    }

    // ── The parser does not trust the ids ─────────────────────────────

    @Test
    fun `a real task id is kept and its list id comes from the task`() {
        val plan = repository.parseDayPlanResponse(
            planJson(block("Call the bank", "09:00", "09:30", "task-abc", "list-WRONG")),
            date,
            tasks
        )
        assertEquals("task-abc", plan.blocks.single().sourceTaskId)
        assertEquals("list-1", plan.blocks.single().sourceTaskListId)
    }

    @Test
    fun `a task title where the id belongs is dropped, with its list id`() {
        val plan = repository.parseDayPlanResponse(
            planJson(block("Call the bank", "09:00", "09:30", "Call the bank", "list-1")),
            date,
            tasks
        )
        assertNull(plan.blocks.single().sourceTaskId)
        assertNull(plan.blocks.single().sourceTaskListId)
    }

    @Test
    fun `an invented id is dropped and a block with no id stays unlinked`() {
        val plan = repository.parseDayPlanResponse(
            planJson(
                block("Buy paint", "10:00", "10:45", "task-does-not-exist", "list-2"),
                block("Walk the dog", "11:00", "11:30", null, "list-2")
            ),
            date,
            tasks
        )
        plan.blocks.forEach {
            assertNull(it.sourceTaskId)
            assertNull(it.sourceTaskListId)
        }
        assertEquals(2, plan.blocks.size)
    }

    @Test
    fun `with no known tasks every link is dropped`() {
        val plan = repository.parseDayPlanResponse(
            planJson(block("Call the bank", "09:00", "09:30", "task-abc", "list-1")),
            date,
            emptyList()
        )
        assertNull(plan.blocks.single().sourceTaskId)
    }
}
