package com.example.todowallapp.capture.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class ClaudeVoicePromptTest {

    private fun prompt(dayPlanAvailable: Boolean) = buildVoiceClaudePrompt(
        rawText = "today I want to do laundry call mom go to Driftwood bar with Austin and Nathan at 4",
        existingLists = emptyList(),
        existingTasks = emptyList(),
        todayDate = LocalDate.parse("2026-12-13"),
        currentTime = LocalTime.of(8, 55),
        dayPlanAvailable = dayPlanAvailable
    ).systemInstruction

    @Test
    fun `the wall still offers day planning`() {
        val text = prompt(dayPlanAvailable = true)
        assertTrue(text.contains("\"day_plan\" — the user wants to plan"))
        assertFalse(text.contains("NOT available on this device"))
    }

    @Test
    fun `the phone is told to turn a spoken list into tasks, not a day plan`() {
        val text = prompt(dayPlanAvailable = false)
        assertTrue(text.contains("\"day_plan\" is NOT available on this device. Never return it."))
        assertFalse(text.contains("\"day_plan\" — the user wants to plan"))
    }

    @Test
    fun `both modes get the subtask rules and neither is told to fold a trip into one task`() {
        for (available in listOf(true, false)) {
            val text = prompt(available)
            assertTrue(text.contains("SUBTASK GROUPING"))
            assertFalse(text.contains("THIS DEVICE HAS NO SUBTASKS"))
        }
    }

    @Test
    fun `a long spoken list must come back as one task per item`() {
        for (available in listOf(true, false)) {
            val text = prompt(available)
            assertTrue(text.contains("LONG SPOKEN LISTS"))
            assertTrue(text.contains("Return EVERY item as its own task."))
            assertTrue(text.contains("A clarification never replaces tasks."))
        }
    }

    @Test
    fun `a spoken clock time goes in startTime and the item is headed for the calendar`() {
        val text = prompt(dayPlanAvailable = false)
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
        for (available in listOf(true, false)) {
            val text = prompt(available)
            assertTrue(text.contains("SUGGESTED LIST: set suggestedListName only"))
            assertTrue(text.contains("at least two other tasks in this request"))
            assertTrue(text.contains("\"suggestedListName\": \"string|null\""))
        }
    }
}
