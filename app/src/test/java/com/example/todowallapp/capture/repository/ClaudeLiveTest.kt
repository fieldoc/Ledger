package com.example.todowallapp.capture.repository

import com.example.todowallapp.data.model.DayPlan
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runners.MethodSorters
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import javax.imageio.ImageIO

/**
 * Real calls to the Claude API, one per kind of request the app makes. Skipped unless the
 * environment has TODOWALL_LIVE_TEST=1 and TODOWALL_CLAUDE_KEY. A few cents per full run.
 *
 * It runs the real [ClaudeCaptureRepository] and the real [HttpClaudeApiClient] on the JVM
 * (the Android classes they touch are stubbed by the unit-test setup, and the photo is encoded
 * with java.util.Base64 instead of android.util.Base64). The key is read from the environment
 * and never printed or written anywhere. Latencies go to build/live-check.txt.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ClaudeLiveTest {

    private lateinit var apiKey: String
    private lateinit var repository: ClaudeCaptureRepository

    /** The real HTTP client, plus a copy of the last raw reply so a test can look inside it. */
    private val recordingClient = object : ClaudeApiClient {
        private val real = HttpClaudeApiClient(com.google.gson.Gson())
        @Volatile var lastReply: String = ""
        override suspend fun sendMessage(apiKey: String, requestBody: com.google.gson.JsonObject, config: ClaudeRequestConfig): String =
            real.sendMessage(apiKey, requestBody, config).also { lastReply = it }
    }

    @Before
    fun setUp() {
        assumeTrue("set TODOWALL_LIVE_TEST=1 to run the live check", System.getenv("TODOWALL_LIVE_TEST") == "1")
        val key = System.getenv("TODOWALL_CLAUDE_KEY")
        assumeNotNull(key)
        assumeTrue(!key.isNullOrBlank())
        apiKey = key!!
        repository = ClaudeCaptureRepository(
            apiClient = recordingClient,
            imageEncoder = { bytes -> java.util.Base64.getEncoder().encodeToString(bytes) }
        )
    }

    private val today = LocalDate.parse("2026-12-14") // a Monday
    private val lists = listOf(ExistingListRef("list-home", "House"), ExistingListRef("list-shop", "Groceries"))
    private val tasks = listOf(
        ExistingTaskRef(id = "task-bank-001", title = "Call the bank", listId = "list-home", listTitle = "House"),
        ExistingTaskRef(id = "task-paint-002", title = "Buy paint", listId = "list-home", listTitle = "House"),
        ExistingTaskRef(id = "task-milk-003", title = "Buy milk", listId = "list-shop", listTitle = "Groceries")
    )

    private fun record(kind: String, ms: Long, detail: String) {
        val line = "$kind | ${ms}ms | $detail"
        println("LIVE $line")
        File("build/live-check.txt").appendText(line + "\n")
    }

    private fun <T> timed(kind: String, detail: (T) -> String, block: () -> T): T {
        val start = System.currentTimeMillis()
        val result = block()
        record(kind, System.currentTimeMillis() - start, detail(result))
        return result
    }

    @Test
    fun a_keyIsAccepted() = runBlocking {
        val result = timed("validateApiKey", { "ok=${it.isSuccess}" }) { runBlocking { repository.validateApiKey(apiKey) } }
        assertTrue("validate failed: ${result.exceptionOrNull()}", result.isSuccess)
    }

    @Test
    fun b_voiceCommandParses() = runBlocking {
        val result = timed("voice command", { r -> r.getOrNull()?.let { "intent=${it.intent} tasks=${it.tasks.size}" } ?: "FAILED ${r.exceptionOrNull()}" }) {
            runBlocking {
                repository.parseVoiceInputV2(
                    apiKey = apiKey,
                    rawText = "remind me tomorrow to buy milk and call the dentist",
                    existingLists = lists,
                    existingTasks = tasks,
                    todayDate = today,
                    currentTime = LocalTime.of(9, 30)
                )
            }
        }
        val parsed = result.getOrThrow()
        assertEquals(VoiceIntent.ADD, parsed.intent)
        assertTrue("expected two tasks, got ${parsed.tasks.size}", parsed.tasks.size >= 2)
        assertTrue(parsed.tasks.all { it.title.isNotBlank() })
        assertEquals("tomorrow resolves to the next day", today.plusDays(1), parsed.tasks.first().dueDate)
    }

    @Test
    fun c_rescheduleRetryParses() = runBlocking {
        val result = timed("reschedule retry", { r -> r.getOrNull()?.let { "intent=${it.intent} due=${it.tasks.firstOrNull()?.dueDate}" } ?: "FAILED ${r.exceptionOrNull()}" }) {
            runBlocking {
                repository.parseRescheduleRetry(
                    apiKey = apiKey,
                    originalTranscript = "move the paint to next week",
                    targetTaskTitle = "Buy paint",
                    firstParsedDate = today.plusDays(7),
                    clarificationTranscript = "no, I meant this Friday",
                    existingLists = lists,
                    existingTasks = tasks,
                    todayDate = today
                )
            }
        }
        val parsed = result.getOrThrow()
        assertEquals(VoiceIntent.RESCHEDULE, parsed.intent)
        assertEquals("this Friday from Monday 2026-12-14", LocalDate.parse("2026-12-18"), parsed.tasks.first().dueDate)
    }

    private var plan: DayPlan? = null
    private var planJson: String? = null
    private var planPrompt: ClaudePrompt? = null

    /** The day plan and its adjustment share one conversation, so they run in one test. */
    @Test
    fun d_dayPlanAndAdjustment() = runBlocking {
        val prompt = repository.buildDayPlanClaudePrompt(
            rawTranscription = "I need to call the bank, buy paint, go for a run and have a long lunch",
            existingEvents = listOf("14:00-15:00 Dentist (id=evt-1)"),
            existingTasks = tasks,
            targetDate = today,
            currentTime = LocalTime.of(8, 0)
        )
        val json = timed("day plan", { "chars=${it.length}" }) { runBlocking { repository.callClaudeForDayPlan(apiKey, prompt) } }
        val parsedPlan = repository.parseDayPlanResponse(json, today, tasks)
        assertTrue("plan has no blocks", parsedPlan.blocks.isNotEmpty())
        val linked = parsedPlan.blocks.filter { it.sourceTaskId != null }
        record("day plan result", 0, "blocks=${parsedPlan.blocks.size} linkedToRealTasks=${linked.size}")
        assertTrue("no block linked to a real task", linked.isNotEmpty())
        linked.forEach { block ->
            val real = tasks.single { it.id == block.sourceTaskId }
            assertEquals(real.listId, block.sourceTaskListId)
        }

        // Adjustment: same conversation, one more user turn. Roles are user/assistant.
        val turns = listOf(
            "user" to prompt.userContent,
            "assistant" to json,
            "user" to "Adjust the plan: move lunch an hour later"
        )
        val json2 = timed("plan adjustment", { "chars=${it.length}" }) {
            runBlocking { repository.callClaudeForDayPlanMultiTurn(apiKey, prompt.systemInstruction, turns, prompt.settings) }
        }
        val adjusted = repository.parseDayPlanResponse(json2, today, tasks)
        assertTrue("adjusted plan has no blocks", adjusted.blocks.isNotEmpty())
        record("plan adjustment result", 0, "blocks=${adjusted.blocks.size}")
    }

    @Test
    fun e_photoCaptureParses() = runBlocking {
        val result = timed("photo capture", { r -> r.getOrNull()?.let { "lists=${it.lists.size} tasks=${it.lists.sumOf { l -> l.tasks.size }}" } ?: "FAILED ${r.exceptionOrNull()}" }) {
            runBlocking { repository.parseCapture(apiKey, listJpeg(), lists, today) }
        }
        val parsed = result.getOrThrow()
        val titles = parsed.lists.flatMap { l -> l.tasks.flatMap { listOf(it.title) + it.subtasks.map { s -> s.title } } }
        assertTrue("expected the written items, got $titles", titles.any { it.contains("milk", ignoreCase = true) })
        assertTrue(titles.any { it.contains("eggs", ignoreCase = true) })
    }

    @Test
    fun f_webLookupReturnsText() = runBlocking {
        val text = timed("web lookup", { "chars=${it?.length}" }) {
            runBlocking { repository.fetchGroundingContext(apiKey, "Victoria, BC", today) }
        }
        assertNotNull("web lookup returned null (it fails silently, so check the log line above)", text)
        assertFalse(text!!.isBlank())

        // Prove the search really ran on Anthropic's side, not just that some text came back.
        val reply = com.google.gson.JsonParser.parseString(recordingClient.lastReply).asJsonObject
        val types = reply.getAsJsonArray("content").map { it.asJsonObject.get("type").asString }
        val searches = reply.getAsJsonObject("usage").getAsJsonObject("server_tool_use")?.get("web_search_requests")?.asInt ?: 0
        record("web lookup detail", 0, "stop_reason=${reply.get("stop_reason").asString} blocks=${types.groupingBy { it }.eachCount()} searches=$searches")
        assertTrue("no server_tool_use block: $types", "server_tool_use" in types)
        assertTrue("no web_search_tool_result block: $types", "web_search_tool_result" in types)
        assertTrue("searches=$searches", searches in 1..2)
    }

    /** A small white JPEG with a heading and three items in black text. */
    private fun listJpeg(): ByteArray {
        System.setProperty("java.awt.headless", "true")
        val image = BufferedImage(640, 360, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color.WHITE
        g.fillRect(0, 0, image.width, image.height)
        g.color = Color.BLACK
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 44)
        g.drawString("Groceries", 200, 70)
        g.drawLine(200, 82, 440, 82)
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 38)
        g.drawString("- milk", 80, 150)
        g.drawString("- eggs", 80, 210)
        g.drawString("- bread", 80, 270)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(image, "jpg", out)
        return out.toByteArray()
    }
}
