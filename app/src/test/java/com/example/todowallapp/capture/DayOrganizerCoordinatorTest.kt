package com.example.todowallapp.capture

import android.accounts.Account
import com.example.todowallapp.capture.repository.ClaudeApiClient
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository
import com.example.todowallapp.capture.repository.ClaudeError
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
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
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

    /**
     * Hands back queued replies in order and keeps every request body it was sent. A queued
     * Throwable fails that call instead.
     */
    private class FakeClaude(vararg replies: Any) : ClaudeApiClient {
        private val queue = ArrayDeque(replies.toList())
        val requests = mutableListOf<JsonObject>()

        override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String {
            requests += requestBody
            val next = queue.removeFirst()
            if (next is Throwable) throw next
            if (next === Hang) kotlinx.coroutines.awaitCancellation()
            val text = next as String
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

    /** Event writes fail unless [writesWork]; [failFrom] lets the first few writes through. */
    private class FakeCalendar(var writesWork: Boolean = false, private val failFrom: Int = 0) : CalendarRepository {
        private var written = 0
        var createDelayMs = 0L
        val created get() = written
        override fun initialize(account: Account?) = Unit
        override suspend fun getCalendars(): Result<List<GoogleCalendar>> = Result.success(emptyList())
        override suspend fun getEventsForDateRange(startDate: LocalDate, endDateInclusive: LocalDate, calendarId: String) =
            Result.success(emptyMap<LocalDate, List<CalendarEvent>>())
        override suspend fun createEvent(task: Task, startDateTime: LocalDateTime, endDateTime: LocalDateTime, calendarId: String) =
            Result.failure<CalendarEvent>(UnsupportedOperationException())
        override suspend fun createEvent(title: String, startDateTime: LocalDateTime, endDateTime: LocalDateTime, calendarId: String, description: String?, recurrence: List<String>?): Result<CalendarEvent> {
            written++
            if (createDelayMs > 0) delay(createDelayMs)
            return if (writesWork && (failFrom == 0 || written < failFrom)) {
                Result.success(CalendarEvent(id = "event-$written", title = title))
            } else {
                Result.failure(IllegalStateException("write failed"))
            }
        }
        override suspend fun deleteEvent(calendarId: String, eventId: String) = Result.success(Unit)
    }

    /** Queue this to make a call wait until it is cancelled, like a slow reply. */
    private object Hang

    private val block = """
        {"title":"Wash the car","startTime":"10:00","endTime":"11:00","category":"PASSIVE",
         "isExistingEvent":false,"confidence":0.9,"flexibility":"FLEXIBLE"}
    """.trimIndent()

    private fun reply(question: String?, withBlock: Boolean) = """
        {"question":${question?.let { "\"$it\"" }},"targetDate":"${LocalDate.now()}","confidence":0.8,
         "warning":null,"summary":"x","blocks":[${if (withBlock) block else ""}]}
    """.trimIndent()

    private fun coordinator(claude: FakeClaude, calendar: CalendarRepository = FakeCalendar()) = DayOrganizerCoordinator(
        claudeCaptureRepository = ClaudeCaptureRepository(apiClient = claude),
        claudeKeyStore = ClaudeKeyStore(MemoryStore()),
        calendarRepository = calendar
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

    /** Waits until Claude has been sent [count] requests, so a cancel really lands mid-request. */
    private suspend fun waitForRequests(claude: FakeClaude, count: Int) =
        withTimeout(10_000) { while (claude.requests.size < count) delay(10) }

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
    fun `the purchase block is in the first system prompt only and an adjustment keeps it unchanged`() = runBlocking {
        val claude = FakeClaude(reply(null, true), reply(null, true))
        val c = coordinator(claude)
        c.generatePlan(
            transcription = "plan my day",
            scope = this,
            listProvider = { emptyList() },
            taskProvider = { emptyList() },
            eventsProvider = { emptyList() },
            purchaseContext = "Things to buy: Hardware 4."
        )
        c.awaitState<DayOrganizerState.PlanReady>()
        c.adjustPlan("move it later")
        c.awaitState<DayOrganizerState.PlanReady>()

        assertEquals(2, claude.requests.size)
        val first = claude.requests[0].get("system").toString()
        assertTrue(first, first.contains("Things to buy: Hardware 4."))
        assertEquals(first, claude.requests[1].get("system").toString())
        claude.requests.forEach { assertEquals(1, Regex("Things to buy: Hardware 4\\.").findAll(it.toString()).count()) }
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

    // ── Error cards, Retry and the change limit ───────────────────────

    @Test
    fun `a failed request says it in a plain sentence and Try again sends it again`() = runBlocking {
        val claude = FakeClaude(ClaudeError.NoNetwork("java.net.SocketTimeoutException: raw detail"), reply(null, true))
        val c = coordinator(claude)
        c.start(this)

        val error = c.awaitState<DayOrganizerState.Error>()
        assertTrue(error.canRetry)
        assertEquals(PlannerRetry.REQUEST, error.retry)
        assertEquals("Couldn't reach Claude. Check the connection and try again.", error.message)
        assertTrue(!error.message.contains("java"))

        c.retryFailedStep()
        val ready = c.awaitState<DayOrganizerState.PlanReady>()
        assertEquals("Wash the car", ready.plan.blocks.single().title)
        // The same words went again; the owner did not have to say them twice.
        assertEquals(2, claude.requests.size)
    }

    @Test
    fun `a failed answer is sent again by Try again`() = runBlocking {
        val claude = FakeClaude(reply("Which chores?", false), ClaudeError.Overloaded(529, "overloaded"), reply(null, true))
        val c = coordinator(claude)
        c.start(this)
        c.awaitState<DayOrganizerState.AwaitingAnswer>()
        c.answerQuestion("laundry")

        val error = c.awaitState<DayOrganizerState.Error>()
        assertEquals(PlannerRetry.ANSWER, error.retry)
        assertEquals("Claude is busy. Try again in a minute.", error.message)

        c.retryFailedStep()
        c.awaitState<DayOrganizerState.PlanReady>()
        // The failed attempt left nothing behind: still one question turn and one answer turn.
        assertEquals(3, claude.requests[2].getAsJsonArray("messages").size())
    }

    @Test
    fun `a missing key has no Try again`() = runBlocking {
        val claude = FakeClaude(ClaudeError.BadApiKey("403"))
        val c = coordinator(claude)
        c.start(this)
        val error = c.awaitState<DayOrganizerState.Error>()
        assertTrue(!error.canRetry)
        assertEquals(listOf(PlannerErrorRow.DISMISS), error.rows)
    }

    @Test
    fun `the tenth change returns to the plan with a message and keeps the plan`() = runBlocking {
        val replies = mutableListOf<Any>(reply(null, true))
        repeat(9) { replies += reply(null, true) }
        val claude = FakeClaude(*replies.toTypedArray())
        val c = coordinator(claude)
        c.start(this)
        c.awaitState<DayOrganizerState.PlanReady>()

        // Nine changes are allowed.
        repeat(9) { i ->
            c.adjustPlan("change number ${i + 1}")
            withTimeout(10_000) { c.state.first { it is DayOrganizerState.PlanReady && claude.requests.size == i + 2 } }
        }
        val notices = mutableListOf<String>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) { c.adjustmentErrors.collect { notices += it } }
        c.adjustPlan("one change too many")
        yield()

        val state = c.state.value
        assertTrue("still on the plan, got $state", state is DayOrganizerState.PlanReady)
        assertEquals("Wash the car", (state as DayOrganizerState.PlanReady).plan.blocks.single().title)
        assertEquals(listOf(DayOrganizerCoordinator.ADJUSTMENT_LIMIT_MESSAGE), notices)
        // The limit refused it before asking Claude again.
        assertEquals(10, claude.requests.size)
        collector.cancel()
    }

    @Test
    fun `a failed change does not use up the allowance and says why in a plain sentence`() = runBlocking {
        val claude = FakeClaude(reply(null, true), ClaudeError.NoNetwork("raw"), reply(null, true))
        val c = coordinator(claude)
        c.start(this)
        c.awaitState<DayOrganizerState.PlanReady>()
        val notices = mutableListOf<String>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) { c.adjustmentErrors.collect { notices += it } }

        c.adjustPlan("move it later")
        withTimeout(10_000) { c.state.first { it is DayOrganizerState.PlanReady && claude.requests.size == 2 } }
        yield()

        assertEquals(listOf("Couldn't change the plan. Couldn't reach Claude. Check the connection and try again."), notices)
        collector.cancel()
    }

    @Test
    fun `when every write fails the plan is kept and Retry writes it again`() = runBlocking {
        val calendar = FakeCalendar(writesWork = false)
        val c = coordinator(FakeClaude(reply(null, true)), calendar)
        c.start(this)
        c.awaitState<DayOrganizerState.PlanReady>()

        assertTrue(c.acceptPlan().isFailure)

        val error = c.state.value as DayOrganizerState.Error
        assertEquals(PlannerRetry.WRITE_EVENTS, error.retry)
        assertTrue(error.canRetry)
        // The plan was not thrown away, so Retry only has to write it again.
        assertEquals("Wash the car", c.currentPlan?.blocks?.single()?.title)

        calendar.writesWork = true
        assertTrue(c.acceptPlan().isSuccess)
        assertEquals(DayOrganizerState.Idle, c.state.value)
        assertEquals(listOf("event-2"), c.getLastCreatedEventIds())
    }

    @Test
    fun `a retry that fails again keeps the blocks for the next retry`() = runBlocking {
        val c = coordinator(FakeClaude(reply(null, true)), FakeCalendar(writesWork = false))
        c.start(this)
        val plan = c.awaitState<DayOrganizerState.PlanReady>().plan

        assertTrue(c.retryFailedBlocks(plan.blocks).isFailure)

        val error = c.state.value as DayOrganizerState.Error
        assertEquals(PlannerRetry.WRITE_FAILED_BLOCKS, error.retry)
        assertEquals(plan.blocks, error.failedBlocks)
    }

    @Test
    fun `focus on the partial and error cards stays on their rows`() = runBlocking {
        val laterBlock = block.replace("10:00", "13:00").replace("11:00", "14:00").replace("Wash the car", "Mow the lawn")
        val twoBlocks = reply(null, true).replace("\"blocks\":[", "\"blocks\":[$laterBlock,")
        val c = coordinator(FakeClaude(twoBlocks), FakeCalendar(writesWork = true, failFrom = 2))
        c.start(this)
        c.awaitState<DayOrganizerState.PlanReady>()
        c.acceptPlan()
        assertTrue(c.state.value is DayOrganizerState.PartialSuccess)
        c.setFocusedIndex(9)
        assertEquals(DayOrganizerState.PartialSuccess.ROW_DISMISS, (c.state.value as DayOrganizerState.PartialSuccess).focusedIndex)
        c.setFocusedIndex(-3)
        assertEquals(DayOrganizerState.PartialSuccess.ROW_RETRY, (c.state.value as DayOrganizerState.PartialSuccess).focusedIndex)
        c.cancel()
    }

    // ── Cancel while Claude is thinking ───────────────────────────────

    @Test
    fun `cancel on the first plan closes the planner and stops the wait`() = runBlocking {
        val hang = FakeClaude(Hang)
        val c = coordinator(hang)
        c.start(this)
        c.awaitState<DayOrganizerState.Processing>()
        waitForRequests(hang, 1)

        assertTrue(c.cancelProcessing())

        assertEquals(DayOrganizerState.Idle, c.state.value)
    }

    @Test
    fun `cancel on a change goes back to the plan and the change is forgotten`() = runBlocking {
        val claude = FakeClaude(reply(null, true), Hang, reply(null, true))
        val c = coordinator(claude)
        c.start(this)
        val plan = c.awaitState<DayOrganizerState.PlanReady>().plan
        c.adjustPlan("move it later")
        c.awaitState<DayOrganizerState.Processing>()
        waitForRequests(claude, 2)

        assertTrue(c.cancelProcessing())

        assertEquals(plan, (c.state.value as DayOrganizerState.PlanReady).plan)
        // The cancelled change is not in the conversation, and did not use up an allowance.
        c.adjustPlan("move it earlier")
        withTimeout(10_000) { c.state.first { it is DayOrganizerState.PlanReady && claude.requests.size == 3 } }
        assertEquals(3, claude.requests[2].getAsJsonArray("messages").size())
    }

    @Test
    fun `cancel on an answer goes back to the question`() = runBlocking {
        val claude = FakeClaude(reply("Which chores?", false), Hang)
        val c = coordinator(claude)
        c.start(this)
        c.awaitState<DayOrganizerState.AwaitingAnswer>()
        c.answerQuestion("laundry")
        c.awaitState<DayOrganizerState.Processing>()
        waitForRequests(claude, 2)

        assertTrue(c.cancelProcessing())

        assertEquals("Which chores?", (c.state.value as DayOrganizerState.AwaitingAnswer).question)
        c.cancel()
    }

    @Test
    fun `cancel does nothing when Claude is not being waited on`() = runBlocking {
        val c = coordinator(FakeClaude(reply(null, true)))
        c.start(this)
        c.awaitState<DayOrganizerState.PlanReady>()
        assertEquals(false, c.cancelProcessing())
        assertTrue(c.state.value is DayOrganizerState.PlanReady)
    }

    // ── A calendar that could not be read ─────────────────────────────

    private fun DayOrganizerCoordinator.startWith(scope: CoroutineScope, events: suspend (LocalDate) -> List<String>) = generatePlan(
        transcription = "plan my day, some time on my car and a few chores",
        scope = scope,
        listProvider = { emptyList() },
        taskProvider = { emptyList() },
        eventsProvider = events
    )

    @Test
    fun `an unreadable calendar stops the planner with a choice, and Claude is not asked`() = runBlocking {
        val claude = FakeClaude(reply(null, true))
        val c = coordinator(claude)
        c.startWith(this) { throw CalendarReadFailed() }

        val error = c.awaitState<DayOrganizerState.Error>()
        assertEquals("Couldn't read your calendar", error.message)
        assertEquals(PlannerRetry.CALENDAR_READ, error.retry)
        assertEquals(
            listOf(PlannerErrorRow.RETRY, PlannerErrorRow.PLAN_ANYWAY, PlannerErrorRow.DISMISS),
            error.rows
        )
        assertEquals(0, claude.requests.size)
    }

    @Test
    fun `Try again reads the calendar again`() = runBlocking {
        var reads = 0
        val c = coordinator(FakeClaude(reply(null, true)))
        c.startWith(this) { if (reads++ == 0) throw CalendarReadFailed() else listOf("09:00-10:00 Dentist") }
        c.awaitState<DayOrganizerState.Error>()

        c.retryFailedStep()

        c.awaitState<DayOrganizerState.PlanReady>()
        assertEquals(2, reads)
    }

    @Test
    fun `Plan anyway plans without the calendar and tells Claude it is unknown`() = runBlocking {
        val claude = FakeClaude(reply(null, true))
        val c = coordinator(claude)
        c.startWith(this) { throw CalendarReadFailed() }
        c.awaitState<DayOrganizerState.Error>()

        c.planAnyway()

        c.awaitState<DayOrganizerState.PlanReady>()
        val sent = claude.requests.single().toString()
        assertTrue(sent.contains("calendar could not be read"))
        assertTrue(!sent.contains("No existing events"))
    }

    // ── Planning another day ──────────────────────────────────────────

    private class Seen {
        val taskDates = mutableListOf<LocalDate>()
        val eventDates = mutableListOf<LocalDate>()
        val weatherDates = mutableListOf<LocalDate>()
    }

    private fun DayOrganizerCoordinator.startWords(scope: CoroutineScope, words: String, seen: Seen, fixed: LocalDate? = null) =
        generatePlan(
            transcription = words,
            scope = scope,
            listProvider = { emptyList() },
            taskProvider = { date -> seen.taskDates += date; emptyList() },
            eventsProvider = { date -> seen.eventDates += date; emptyList() },
            weatherProvider = { date -> seen.weatherDates += date; null },
            targetDate = fixed
        )

    private fun planFor(date: LocalDate) = reply(null, true).replace("\"targetDate\":\"${LocalDate.now()}\"", "\"targetDate\":\"$date\"")

    @Test
    fun `plan my day tomorrow reads tomorrow's tasks, events and weather and plans tomorrow`() = runBlocking {
        val tomorrow = LocalDate.now().plusDays(1)
        val claude = FakeClaude(reply(null, true))
        val seen = Seen()
        val c = coordinator(claude)
        c.startWords(this, "plan my day tomorrow", seen)

        val ready = c.awaitState<DayOrganizerState.PlanReady>()
        assertEquals(listOf(tomorrow), seen.taskDates)
        assertEquals(listOf(tomorrow), seen.eventDates)
        assertEquals(listOf(tomorrow), seen.weatherDates)
        assertTrue(claude.requests.single().toString().contains("TARGET DATE: $tomorrow"))
        assertEquals(tomorrow, ready.plan.targetDate)
        assertTrue(ready.plan.blocks.all { it.startTime.toLocalDate() == tomorrow })
    }

    @Test
    fun `a plain plan my day plans today`() = runBlocking {
        val today = LocalDate.now()
        val claude = FakeClaude(reply(null, true))
        val seen = Seen()
        val c = coordinator(claude)
        c.startWords(this, "plan my day", seen)

        val ready = c.awaitState<DayOrganizerState.PlanReady>()
        assertEquals(listOf(today), seen.eventDates)
        assertEquals(listOf(today), seen.taskDates)
        assertEquals(today, ready.plan.targetDate)
    }

    @Test
    fun `a model reply that names another date does not move the plan`() = runBlocking {
        val tomorrow = LocalDate.now().plusDays(1)
        val claude = FakeClaude(planFor(LocalDate.now().minusDays(3)))
        val c = coordinator(claude)
        c.startWords(this, "plan my day tomorrow", Seen())

        assertEquals(tomorrow, c.awaitState<DayOrganizerState.PlanReady>().plan.targetDate)
    }

    @Test
    fun `an answer and a change keep the day, and the system prompt stays the same`() = runBlocking {
        val friday = LocalDate.now().plusDays(3)
        val claude = FakeClaude(reply("Full brake job or a wash?", false), reply(null, true), reply(null, true))
        val c = coordinator(claude)
        c.startWords(this, "plan my day in 3 days, work on the car", Seen())
        c.awaitState<DayOrganizerState.AwaitingAnswer>()

        c.answerQuestion("a wash")
        val afterAnswer = c.awaitState<DayOrganizerState.PlanReady>()
        assertEquals(friday, afterAnswer.plan.targetDate)

        c.adjustPlan("move the wash later")
        withTimeout(10_000) { while (claude.requests.size < 3) delay(10) }
        val adjusted = withTimeout(10_000) { c.state.first { it is DayOrganizerState.PlanReady && it.plan !== afterAnswer.plan } } as DayOrganizerState.PlanReady
        assertEquals(friday, adjusted.plan.targetDate)
        assertEquals(claude.requests[0].get("system").toString(), claude.requests[2].get("system").toString())
    }

    @Test
    fun `Try again keeps the day`() = runBlocking {
        val tomorrow = LocalDate.now().plusDays(1)
        val seen = Seen()
        val c = coordinator(FakeClaude(ClaudeError.NoNetwork("down"), reply(null, true)))
        c.startWords(this, "plan tomorrow", seen)
        c.awaitState<DayOrganizerState.Error>()

        c.retryFailedStep()

        assertEquals(tomorrow, c.awaitState<DayOrganizerState.PlanReady>().plan.targetDate)
        assertEquals(listOf(tomorrow, tomorrow), seen.eventDates)
    }

    @Test
    fun `a day fixed by the caller wins over words in the request`() = runBlocking {
        val today = LocalDate.now()
        val seen = Seen()
        val c = coordinator(FakeClaude(reply(null, true)))
        c.startWords(this, "Plan my day. I just saved these as tasks for today: Pack for tomorrow", seen, fixed = today)

        assertEquals(today, c.awaitState<DayOrganizerState.PlanReady>().plan.targetDate)
        assertEquals(listOf(today), seen.eventDates)
    }

    // ── A second click on Accept ──────────────────────────────────────

    @Test
    fun `a second Accept while the first is writing adds nothing twice`() = runBlocking {
        val calendar = FakeCalendar(writesWork = true).apply { createDelayMs = 200 }
        val c = coordinator(FakeClaude(reply(null, true)), calendar)
        c.start(this)
        c.awaitState<DayOrganizerState.PlanReady>()

        val first = async { c.acceptPlan() }
        yield() // the first Accept is now mid-write
        val second = c.acceptPlan()

        assertTrue(second.exceptionOrNull() is AlreadyWriting)
        assertTrue(first.await().isSuccess)
        assertEquals(1, calendar.created)
        assertEquals(1, c.getLastCreatedEventIds().size)
    }
}
