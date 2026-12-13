package com.example.todowallapp.capture.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** The day plan may come back as one clarifying question instead of a plan. */
class ClaudeDayPlanQuestionTest {

    private val date = LocalDate.parse("2026-12-12")
    private val repository = ClaudeCaptureRepository()

    private val oneBlock = """
        {"title":"Wash the car","startTime":"10:00","endTime":"11:00","category":"PASSIVE",
         "isExistingEvent":false,"confidence":0.9,"flexibility":"FLEXIBLE"}
    """.trimIndent()

    private fun reply(question: String?, vararg blocks: String) = """
        {"question":${question?.let { "\"$it\"" }},"targetDate":"2026-12-12","confidence":0.8,
         "warning":null,"summary":"x","blocks":[${blocks.joinToString(",")}]}
    """.trimIndent()

    @Test
    fun `schema has a required nullable question`() {
        val schema = ClaudeCaptureRepository.DAY_PLAN_SCHEMA
        val question = schema.getAsJsonObject("properties").getAsJsonObject("question")
        val types = question.getAsJsonArray("type").map { it.asString }
        assertEquals(listOf("string", "null"), types)
        assertTrue(schema.getAsJsonArray("required").any { it.asString == "question" })
    }

    @Test
    fun `prompt says when to ask and that a question comes with no blocks`() {
        val prompt = createDayPlanClaudePrompt(
            rawTranscription = "some time on my car and a few chores",
            existingEvents = emptyList(),
            existingTasks = emptyList(),
            targetDate = date,
            currentTime = LocalTime.of(8, 0)
        )
        val system = prompt.systemInstruction
        assertTrue(system.contains("CLARIFYING QUESTION"))
        assertTrue(system.contains("set question to null"))
        assertTrue(system.contains("differ by hours"))
        assertTrue(system.contains("return blocks as an empty array"))
        assertTrue(system.contains("\"question\": null"))
        assertTrue("day plans cache their prompt", prompt.settings.promptCaching)
    }

    @Test
    fun `a question with no blocks is read as a question`() {
        val r = repository.parseDayPlanReply(
            reply("Full brake job or just a wash?"), date, emptyList(), allowQuestion = true
        )
        assertEquals(DayPlanReply.Question("Full brake job or just a wash?"), r)
    }

    @Test
    fun `a plan reply is read as a plan`() {
        val r = repository.parseDayPlanReply(reply(null, oneBlock), date, emptyList(), allowQuestion = true)
        r as DayPlanReply.Plan
        assertEquals(1, r.plan.blocks.size)
        assertEquals("Wash the car", r.plan.blocks[0].title)
    }

    @Test
    fun `a question is ignored when none is allowed`() {
        val r = repository.parseDayPlanReply(reply("Another one?"), date, emptyList(), allowQuestion = false)
        r as DayPlanReply.Plan
        assertTrue(r.plan.blocks.isEmpty())
    }

    @Test
    fun `a question that comes with blocks is read as the plan`() {
        val r = repository.parseDayPlanReply(reply("Which one?", oneBlock), date, emptyList(), allowQuestion = true)
        assertTrue(r is DayPlanReply.Plan)
    }

    @Test
    fun `a blank question is no question`() {
        val r = repository.parseDayPlanReply(reply("  ", oneBlock), date, emptyList(), allowQuestion = true)
        assertTrue(r is DayPlanReply.Plan)
    }
}
