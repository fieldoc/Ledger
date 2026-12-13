package com.example.todowallapp.capture

import android.accounts.Account
import com.example.todowallapp.capture.repository.ClaudeApiClient
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository
import com.example.todowallapp.capture.repository.ClaudeRequestConfig
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.repository.CalendarRepository
import com.example.todowallapp.security.ClaudeKeyStore
import com.example.todowallapp.security.KeyValueStore
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The day planner asks at most one question, and the answer leads to a plan. */
class DayOrganizerCoordinatorTest {

    /** Hands back queued replies in order and keeps every request body it was sent. */
    private class FakeClaude(vararg replies: String) : ClaudeApiClient {
        private val queue = ArrayDeque(replies.toList())
        val requests = mutableListOf<JsonObject>()

        override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String {
            requests += requestBody
            val text = queue.removeFirst()
            return JsonObject().apply {
                addProperty("stop_reason", "end_turn")
                add("content", JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("type", "text")
                        addProperty("text", text)
                    })
                })
            }.toString()
        }
    }

    private class MemoryStore : KeyValueStore {
        private val map = mutableMapOf("claude_api_key" to "test-key")
        override fun getString(key: String) = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    private object NoCalendar : CalendarRepository {
        override fun initialize(account: Account?) = Unit
        override suspend fun getCalendars(): Result<List<GoogleCalendar>> = Result.success(emptyList())
        override suspend fun getEventsForDateRange(startDate: LocalDate, endDateInclusive: LocalDate, calendarId: String) =
            Result.success(emptyMap<LocalDate, List<CalendarEvent>>())
        override suspend fun createEvent(task: Task, startDateTime: LocalDateTime, endDateTime: LocalDateTime, calendarId: String) =
            Result.failure<CalendarEvent>(UnsupportedOperationException())
        override suspend fun createEvent(title: String, startDateTime: LocalDateTime, endDateTime: LocalDateTime, calendarId: String, description: String?) =
            Result.failure<CalendarEvent>(UnsupportedOperationException())
        override suspend fun deleteEvent(calendarId: String, eventId: String) = Result.success(Unit)
    }

    private val block = """
        {"title":"Wash the car","startTime":"10:00","endTime":"11:00","category":"PASSIVE",
         "isExistingEvent":false,"confidence":0.9,"flexibility":"FLEXIBLE"}
    """.trimIndent()

    private fun reply(question: String?, withBlock: Boolean) = """
        {"question":${question?.let { "\"$it\"" }},"targetDate":"${LocalDate.now()}","confidence":0.8,
         "warning":null,"summary":"x","blocks":[${if (withBlock) block else ""}]}
    """.trimIndent()

    private fun coordinator(claude: FakeClaude) = DayOrganizerCoordinator(
        claudeCaptureRepository = ClaudeCaptureRepository(apiClient = claude),
        claudeKeyStore = ClaudeKeyStore(MemoryStore()),
        calendarRepository = NoCalendar
    )

    private fun DayOrganizerCoordinator.start(scope: CoroutineScope) = generatePlan(
        transcription = "plan my day, some time on my car and a few chores",
        scope = scope,
        listProvider = { emptyList() },
        taskProvider = { emptyList() },
        eventsProvider = { emptyList() }
    )

    private suspend inline fun <reified T : DayOrganizerState> DayOrganizerCoordinator.awaitState(): T =
        withTimeout(10_000) { state.first { it is T || it is DayOrganizerState.Error && T::class != DayOrganizerState.Error::class } } as? T
            ?: throw AssertionError("expected ${T::class.simpleName}, got ${state.value}")

    private fun JsonObject.lastUserText(): String =
        getAsJsonArray("messages").last().asJsonObject.get("content").asString

    @Test
    fun `a vague request asks, the answer leads to a plan`() = runBlocking {
        val claude = FakeClaude(reply("Full brake job or just a wash?", false), reply(null, true))
        val c = coordinator(claude)
        c.start(this)

        val asked = c.awaitState<DayOrganizerState.AwaitingAnswer>()
        assertEquals("Full brake job or just a wash?", asked.question)

        c.answerQuestion("just a wash")
        val ready = c.awaitState<DayOrganizerState.PlanReady>()
        assertEquals("Wash the car", ready.plan.blocks.single().title)

        val answerRequest = claude.requests[1]
        assertEquals(3, answerRequest.getAsJsonArray("messages").size())
        assertTrue(answerRequest.lastUserText().contains("just a wash"))
        assertTrue(answerRequest.lastUserText().contains("Do not ask another question"))
        assertEquals(claude.requests[0].get("system"), answerRequest.get("system"))
        claude.requests.forEach { assertEquals("ephemeral", it.getAsJsonObject("cache_control").get("type").asString) }
    }

    @Test
    fun `a clear request plans straight away`() = runBlocking {
        val claude = FakeClaude(reply(null, true))
        val c = coordinator(claude)
        c.start(this)
        c.awaitState<DayOrganizerState.PlanReady>()
        assertEquals(1, claude.requests.size)
    }

    @Test
    fun `just plan it sends no preference as the answer`() = runBlocking {
        val claude = FakeClaude(reply("Which chores?", false), reply(null, true))
        val c = coordinator(claude)
        c.start(this)
        c.awaitState<DayOrganizerState.AwaitingAnswer>()
        c.planWithoutAnswer()
        c.awaitState<DayOrganizerState.PlanReady>()
        assertTrue(claude.requests[1].lastUserText().contains(DayOrganizerCoordinator.NO_PREFERENCE_ANSWER))
    }

    @Test
    fun `a second question alongside a plan is ignored`() = runBlocking {
        val claude = FakeClaude(reply("Which chores?", false), reply("And the car?", true))
        val c = coordinator(claude)
        c.start(this)
        c.awaitState<DayOrganizerState.AwaitingAnswer>()
        c.answerQuestion("laundry")
        val ready = c.awaitState<DayOrganizerState.PlanReady>()
        assertEquals(1, ready.plan.blocks.size)
    }

    @Test
    fun `a second question with no plan is a retryable error, never shown`() = runBlocking {
        val claude = FakeClaude(reply("Which chores?", false), reply("And the car?", false))
        val c = coordinator(claude)
        c.start(this)
        c.awaitState<DayOrganizerState.AwaitingAnswer>()
        c.answerQuestion("laundry")
        val error = c.awaitState<DayOrganizerState.Error>()
        assertTrue(error.canRetry)
    }

    @Test
    fun `an adjustment after the answer never asks again`() = runBlocking {
        val claude = FakeClaude(reply("Which chores?", false), reply(null, true), reply("Again?", true))
        val c = coordinator(claude)
        c.start(this)
        c.awaitState<DayOrganizerState.AwaitingAnswer>()
        c.answerQuestion("laundry")
        c.awaitState<DayOrganizerState.PlanReady>()
        c.adjustPlan("move it later")
        withTimeout(10_000) { c.state.first { it is DayOrganizerState.PlanReady && claude.requests.size == 3 } }
        assertTrue(c.state.value is DayOrganizerState.PlanReady)
        assertEquals(5, claude.requests[2].getAsJsonArray("messages").size())
    }

    @Test
    fun `focus in the question stays on its three rows`() = runBlocking {
        val c = coordinator(FakeClaude(reply("Which chores?", false)))
        c.start(this)
        c.awaitState<DayOrganizerState.AwaitingAnswer>()
        c.setFocusedIndex(7)
        assertEquals(DayOrganizerState.AwaitingAnswer.ROW_CANCEL, (c.state.value as DayOrganizerState.AwaitingAnswer).focusedIndex)
        c.setFocusedIndex(-1)
        assertEquals(DayOrganizerState.AwaitingAnswer.ROW_ANSWER, (c.state.value as DayOrganizerState.AwaitingAnswer).focusedIndex)
        c.cancel()
    }
}
