package com.example.todowallapp.capture.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class ClaudeVoicePromptTest {

    private fun prompt() = buildVoiceClaudePrompt(
        rawText = "today I want to do laundry call mom go to Driftwood bar with Austin and Nathan at 4",
        existingLists = emptyList(),
        existingTasks = emptyList(),
        todayDate = LocalDate.parse("2026-12-13"),
        currentTime = LocalTime.of(8, 55)
    ).systemInstruction

    @Test
    fun `both modes are offered day planning with the same prompt`() {
        val text = prompt()
        assertTrue(text.contains("\"day_plan\" — ONLY when the user explicitly asks you to plan"))
        assertFalse(text.contains("NOT available on this device"))
    }

    @Test
    fun `subtasks are listed with their parent and the prompt says to act on the subtask`() {
        val text = buildVoiceClaudePrompt(
            rawText = "mark buy wood screws as done",
            existingLists = emptyList(),
            existingTasks = listOf(
                ExistingTaskRef("p", "Go to hardware store", "l1"),
                ExistingTaskRef("k", "Buy wood screws", "l1", parentId = "p", parentTitle = "Go to hardware store")
            ),
            todayDate = LocalDate.parse("2026-12-13"),
            currentTime = LocalTime.of(8, 55)
        )
        assertTrue(text.userContent.contains("- Task: Go to hardware store [id=p] in listId=l1"))
        assertTrue(
            text.userContent.contains(
                "- Subtask: Buy wood screws [id=k] of \"Go to hardware store\" [id=p] in listId=l1"
            )
        )
        assertTrue(text.systemInstruction.contains("use the SUBTASK's own ID, never its parent's"))
    }

    @Test
    fun `a plain spoken list is an add and the day plan example is not a list`() {
        val text = prompt()
        // The list the old prompt gave as its day_plan example is now named as an add.
        assertTrue(
            text.contains(
                "(\"I need to exercise, have a meeting at 2, and do groceries\"), is NOT a day plan: " +
                    "it is \"add\", one task per item."
            )
        )
        assertTrue(text.contains("A spoken list is \"add\", never \"day_plan\""))
        // The example must not appear in the list of day_plan examples.
        val examples = text.substringAfter("Examples: ").substringBefore(". A plain list")
        assertFalse(examples.contains("exercise"))
    }

    @Test
    fun `both modes get the subtask rules and neither is told to fold a trip into one task`() {
        run {
            val text = prompt()
            assertTrue(text.contains("SUBTASK GROUPING"))
            assertFalse(text.contains("THIS DEVICE HAS NO SUBTASKS"))
        }
    }

    @Test
    fun `a long spoken list must come back as one task per item`() {
        run {
            val text = prompt()
            assertTrue(text.contains("LONG SPOKEN LISTS"))
            assertTrue(text.contains("Return EVERY item as its own task."))
            assertTrue(text.contains("A clarification never replaces tasks."))
        }
    }

    @Test
    fun `a spoken clock time goes in startTime and the item is headed for the calendar`() {
        val text = prompt()
        assertTrue(text.contains("put it\n   in startTime as 24-hour \"HH:mm\" and leave it OUT of the title"))
        assertTrue(text.contains("\"startTime\": \"HH:mm|null\""))
        assertTrue(text.contains("title \"Book ferry for Friday\""))
    }

    @Test
    fun `startTime is read from the reply and a bad one is dropped`() {
        fun parse(startTime: String) = kotlinx.coroutines.runBlocking {
            ClaudeCaptureRepository(
                apiClient = object : ClaudeApiClient {
                    override suspend fun sendMessage(
                        apiKey: String,
                        requestBody: com.google.gson.JsonObject,
                        config: ClaudeRequestConfig
                    ): String = claudeTextResponse(
                        """{"intent":"add","tasks":[{"title":"Driftwood bar","dueDate":"2026-12-13",
                           "startTime":$startTime,"confidence":0.9,"priority":"normal"}],"clarification":null}"""
                    )
                }
            ).parseVoiceInputV2(
                apiKey = "k",
                rawText = "driftwood bar at 4",
                existingLists = emptyList(),
                todayDate = LocalDate.parse("2026-12-13"),
                currentTime = LocalTime.of(8, 55)
            ).getOrThrow().tasks.single().startTime
        }

        assertEquals(LocalTime.of(16, 0), parse("\"16:00\""))
        assertNull(parse("\"four-ish\""))
        assertNull(parse("null"))
    }

    @Test
    fun `both modes get the short suggested list rule and the field in the reply format`() {
        run {
            val text = prompt()
            assertTrue(text.contains("SUGGESTED LIST: set suggestedListName only"))
            assertTrue(text.contains("at least two other tasks in this request"))
            assertTrue(text.contains("\"suggestedListName\": \"string|null\""))
        }
    }
}
