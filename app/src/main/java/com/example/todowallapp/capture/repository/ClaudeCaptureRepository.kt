package com.example.todowallapp.capture.repository

import android.util.Base64
import android.util.Log
import com.example.todowallapp.capture.model.ParsedCapture
import com.example.todowallapp.data.model.BlockCategory
import com.example.todowallapp.data.model.DayPlan
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.Flexibility
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.data.model.RecurrenceFrequency
import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.data.model.validated
import com.example.todowallapp.util.suspendRunCatching
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Talks to Claude for photo capture, voice commands, day plans and the web lookup.
 *
 * Request and response types and the model ids are in `ClaudeModels.kt`, prompt text in
 * `ClaudePrompts.kt`, request bodies and reply reading in `ClaudeRequests.kt`, and the HTTP
 * client with its retry loop in `ClaudeHttpClient.kt`. This class picks the model (including
 * the voice fallback) and parses the responses.
 */
class ClaudeCaptureRepository(
    private val jsonParser: ClaudeJsonParser = ClaudeJsonParser(),
    private val gson: Gson = Gson(),
    private val apiClient: ClaudeApiClient = HttpClaudeApiClient(gson),
    private val imageEncoder: (ByteArray) -> String = { bytes ->
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    }
) {

    /**
     * Optional latency callback. Called after each Claude HTTP call completes.
     * First arg: call tag (e.g. "dayplan", "dayplan_multiturn"). Second arg: elapsed milliseconds.
     */
    @Volatile var latencyCallback: ((String, Long) -> Unit)? = null

    companion object {
        private const val TAG = "ClaudeCapture"
        private const val TAG_GROUNDING = "ClaudeGrounding"
        const val DAY_PLAN_MODEL = CLAUDE_MODEL_PRIMARY

        /** Intents whose `parentTaskId` is the parent of a new task, not the task acted on. */
        private val PARENT_ID_INTENTS = setOf(VoiceIntent.ADD, VoiceIntent.AMEND)

        /**
         * Day plans can take about 12 s with thinking on, so the read timeout leaves plenty of room.
         * The day organizer gives up after 60 s: the wait ends there and the request is closed, so the
         * 90 s read timeout only matters to a caller with no time limit of its own.
         */
        private val DAY_PLAN_CONFIG = ClaudeRequestConfig(
            model = DAY_PLAN_MODEL,
            connectTimeoutMs = 30_000,
            readTimeoutMs = 90_000
        )

        /** A photo plus up to 8000 answer tokens needs longer than a short voice reply. */
        private val CAPTURE_CONFIG = ClaudeRequestConfig(
            model = CLAUDE_MODEL_PRIMARY,
            connectTimeoutMs = 20_000,
            readTimeoutMs = 60_000
        )

        /** Two web searches can take a while; the answer is short, so only the wait is long. */
        private val GROUNDING_CONFIG = ClaudeRequestConfig(
            model = CLAUDE_MODEL_PRIMARY,
            connectTimeoutMs = 15_000,
            readTimeoutMs = 60_000
        )

        /** Plain text out, so no schema. */
        private val GROUNDING_SETTINGS = ClaudeCallSettings(
            thinking = ClaudeThinking.DISABLED,
            maxTokens = 4000
        )

        // ── Response schemas (JSON Schema, as Claude's structured output wants it) ──
        // Every object sets additionalProperties:false. No recursion, and no numeric or string
        // length limits, because Claude rejects those. A nullable field is a type list with "null".

        val DAY_PLAN_SCHEMA: JsonObject by lazy {
            JsonParser.parseString("""
            {
              "type": "object",
              "properties": {
                "question": { "type": ["string", "null"] },
                "targetDate": { "type": "string" },
                "confidence": { "type": "number" },
                "warning": { "type": ["string", "null"] },
                "summary": { "type": "string" },
                "blocks": {
                  "type": "array",
                  "items": {
                    "type": "object",
                    "properties": {
                      "title": { "type": "string" },
                      "startTime": { "type": "string" },
                      "endTime": { "type": "string" },
                      "category": { "type": "string" },
                      "isExistingEvent": { "type": "boolean" },
                      "existingEventId": { "type": ["string", "null"] },
                      "notes": { "type": ["string", "null"] },
                      "sourceTaskId": { "type": ["string", "null"] },
                      "sourceTaskListId": { "type": ["string", "null"] },
                      "confidence": { "type": "number" },
                      "flexibility": { "type": "string" }
                    },
                    "required": ["title", "startTime", "endTime", "category", "isExistingEvent"],
                    "additionalProperties": false
                  }
                }
              },
              "required": ["question", "targetDate", "confidence", "summary", "blocks"],
              "additionalProperties": false
            }
            """.trimIndent()).asJsonObject
        }

        val VOICE_RESPONSE_SCHEMA: JsonObject by lazy {
            JsonParser.parseString("""
            {
              "type": "object",
              "properties": {
                "intent": { "type": "string" },
                "tasks": {
                  "type": "array",
                  "items": {
                    "type": "object",
                    "properties": {
                      "title": { "type": "string" },
                      "dueDate": { "type": ["string", "null"] },
                      "preferredTime": { "type": ["string", "null"] },
                      "startTime": { "type": ["string", "null"] },
                      "targetListId": { "type": ["string", "null"] },
                      "newListName": { "type": ["string", "null"] },
                      "parentTaskId": { "type": ["string", "null"] },
                      "sharedParentName": { "type": ["string", "null"] },
                      "suggestedListName": { "type": ["string", "null"] },
                      "confidence": { "type": "number" },
                      "duplicateOf": { "type": ["string", "null"] },
                      "recurrence": {
                        "anyOf": [
                          {
                            "type": "object",
                            "properties": {
                              "frequency": { "type": "string" },
                              "interval": { "type": "integer" },
                              "anchor": { "type": ["string", "null"] }
                            },
                            "required": ["frequency", "interval"],
                            "additionalProperties": false
                          },
                          { "type": "null" }
                        ]
                      },
                      "priority": { "type": "string" }
                    },
                    "required": ["title", "confidence", "priority"],
                    "additionalProperties": false
                  }
                },
                "clarification": { "type": ["string", "null"] }
              },
              "required": ["intent", "tasks"],
              "additionalProperties": false
            }
            """.trimIndent()).asJsonObject
        }

        /**
         * Photo capture. Claude can't take a recursive schema, so subtasks go two levels deep
         * (task, then subtask, then a last level with no further subtasks). The parser flattens
         * anything deeper than that anyway.
         */
        val LIST_CAPTURE_SCHEMA: JsonObject by lazy {
            JsonParser.parseString("""
            {
              "type": "object",
              "properties": {
                "lists": {
                  "type": "array",
                  "items": {
                    "type": "object",
                    "properties": {
                      "name": { "type": "string" },
                      "target": { "type": "string" },
                      "existingListId": { "type": ["string", "null"] },
                      "tasks": {
                        "type": "array",
                        "items": {
                          "type": "object",
                          "properties": {
                            "title": { "type": "string" },
                            "dueDate": { "type": ["string", "null"] },
                            "subtasks": {
                              "type": "array",
                              "items": {
                                "type": "object",
                                "properties": {
                                  "title": { "type": "string" },
                                  "dueDate": { "type": ["string", "null"] },
                                  "subtasks": {
                                    "type": "array",
                                    "items": {
                                      "type": "object",
                                      "properties": {
                                        "title": { "type": "string" },
                                        "dueDate": { "type": ["string", "null"] }
                                      },
                                      "required": ["title"],
                                      "additionalProperties": false
                                    }
                                  }
                                },
                                "required": ["title"],
                                "additionalProperties": false
                              }
                            }
                          },
                          "required": ["title"],
                          "additionalProperties": false
                        }
                      }
                    },
                    "required": ["name", "target", "tasks"],
                    "additionalProperties": false
                  }
                }
              },
              "required": ["lists"],
              "additionalProperties": false
            }
            """.trimIndent()).asJsonObject
        }
    }

    // ── Request helpers ───────────────────────────────────────────────

    /** Sends [prompt] as one user turn (plus an optional photo) and returns the answer text. */
    private suspend fun sendPrompt(
        apiKey: String,
        prompt: ClaudePrompt,
        config: ClaudeRequestConfig = ClaudeRequestConfig(),
        imageBase64: String? = null
    ): String {
        val requestBody = buildClaudeRequestBody(
            model = config.model,
            system = prompt.systemInstruction,
            turns = listOf("user" to prompt.userContent),
            settings = prompt.settings,
            imageBase64 = imageBase64
        )
        return extractClaudeText(apiClient.sendMessage(apiKey, requestBody, config))
    }

    // ── Public API ────────────────────────────────────────────────────

    suspend fun validateApiKey(apiKey: String): Result<Unit> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val prompt = ClaudePrompt(
                systemInstruction = "Follow the user's instruction exactly.",
                userContent = "Respond with exactly OK.",
                settings = ClaudeCallSettings(thinking = ClaudeThinking.DISABLED, maxTokens = 16)
            )
            val text = sendPrompt(apiKey, prompt)
            if (!text.contains("OK", ignoreCase = true)) {
                error("Claude key validation failed")
            }
        }
    }

    suspend fun parseCapture(
        apiKey: String,
        imageJpegBytes: ByteArray,
        existingLists: List<ExistingListRef>,
        todayDate: LocalDate = LocalDate.now()
    ): Result<ParsedCapture> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val firstPrompt = buildCaptureClaudePrompt(existingLists, todayDate, malformedRetry = false)
            val firstAttemptText = callClaudeForJson(apiKey, firstPrompt, imageJpegBytes)
            val firstParse = jsonParser.parse(firstAttemptText)
            if (firstParse.isSuccess) {
                return@suspendRunCatching firstParse.getOrThrow()
            }

            val retryPrompt = buildCaptureClaudePrompt(existingLists, todayDate, malformedRetry = true)
            val secondAttemptText = callClaudeForJson(apiKey, retryPrompt, imageJpegBytes)
            jsonParser.parse(secondAttemptText).getOrThrow()
        }
    }

    suspend fun parseVoiceInputV2(
        apiKey: String,
        rawText: String,
        existingLists: List<ExistingListRef>,
        existingTasks: List<ExistingTaskRef> = emptyList(),
        todayDate: LocalDate = LocalDate.now(),
        currentTime: LocalTime = LocalTime.now(),
        calendarEvents: List<String> = emptyList(),
        weatherSummary: String? = null,
        wakeHour: Int = 7,
        sleepHour: Int = 23
    ): Result<ParsedVoiceResponse> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            withVoiceModelFallback { config ->
                val prompt = buildVoiceClaudePrompt(
                    rawText = rawText,
                    existingLists = existingLists,
                    existingTasks = existingTasks,
                    todayDate = todayDate,
                    currentTime = currentTime,
                    calendarEvents = calendarEvents,
                    weatherSummary = weatherSummary,
                    wakeHour = wakeHour,
                    sleepHour = sleepHour
                )
                val responseText = sendPrompt(apiKey, prompt, config)
                parseVoiceResponseJson(responseText, rawText, existingLists, existingTasks)
            }
        }
    }

    /**
     * Re-parse a RESCHEDULE utterance after the user indicated the first parse was wrong.
     * Bundles original transcript + first interpretation + clarification into one prompt.
     */
    suspend fun parseRescheduleRetry(
        apiKey: String,
        originalTranscript: String,
        targetTaskTitle: String,
        firstParsedDate: LocalDate?,
        clarificationTranscript: String,
        existingLists: List<ExistingListRef>,
        existingTasks: List<ExistingTaskRef>,
        todayDate: LocalDate = LocalDate.now()
    ): Result<ParsedVoiceResponse> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            withVoiceModelFallback { config ->
                val prompt = buildRescheduleRetryClaudePrompt(
                    originalTranscript = originalTranscript,
                    targetTaskTitle = targetTaskTitle,
                    firstParsedDate = firstParsedDate,
                    clarificationTranscript = clarificationTranscript,
                    existingLists = existingLists,
                    todayDate = todayDate
                )
                val responseText = sendPrompt(apiKey, prompt, config)
                parseVoiceResponseJson(responseText, clarificationTranscript, existingLists, existingTasks)
            }
        }
    }

    /**
     * Run [block] against the primary model. If the primary throws
     * [ClaudeError.Overloaded] (after its own retry loop), retry once
     * against the fallback model. All other [ClaudeError] subtypes propagate
     * immediately — switching models won't fix bad keys or malformed responses.
     *
     * If the fallback also fails, the PRIMARY error is rethrown — its message
     * mentions the user-visible model and is more recognizable in logs.
     */
    private suspend fun <T> withVoiceModelFallback(block: suspend (ClaudeRequestConfig) -> T): T {
        val primaryConfig = ClaudeRequestConfig(model = CLAUDE_MODEL_PRIMARY)
        return try {
            block(primaryConfig)
        } catch (primary: ClaudeError.Overloaded) {
            try {
                block(ClaudeRequestConfig(model = CLAUDE_MODEL_FALLBACK))
            } catch (_: ClaudeError) {
                throw primary
            }
        }
    }

    // ── Claude call helpers ───────────────────────────────────────────

    private suspend fun callClaudeForJson(
        apiKey: String,
        prompt: ClaudePrompt,
        imageJpegBytes: ByteArray
    ): String = sendPrompt(
        apiKey = apiKey,
        prompt = prompt,
        config = CAPTURE_CONFIG,
        imageBase64 = imageEncoder(imageJpegBytes)
    )

    // ── Day Organizer ───────────────────────────────────────────────────────────────────────────────────────────

    /** The prompt text lives in [createDayPlanClaudePrompt]; this stays because the day organizer calls it here. */
    fun buildDayPlanClaudePrompt(
        rawTranscription: String,
        existingEvents: List<String>,
        existingTasks: List<ExistingTaskRef>,
        targetDate: LocalDate,
        currentTime: LocalTime,
        weatherForecast: String? = null,
        wakeHour: Int = 7,
        sleepHour: Int = 23,
        focusedListTitle: String? = null,
        groundingContext: String? = null,
        energyProfile: EnergyProfile = EnergyProfile.BALANCED,
        purchaseContext: String? = null
    ): ClaudePrompt = createDayPlanClaudePrompt(
        rawTranscription = rawTranscription,
        existingEvents = existingEvents,
        existingTasks = existingTasks,
        targetDate = targetDate,
        currentTime = currentTime,
        weatherForecast = weatherForecast,
        wakeHour = wakeHour,
        sleepHour = sleepHour,
        focusedListTitle = focusedListTitle,
        groundingContext = groundingContext,
        energyProfile = energyProfile,
        purchaseContext = purchaseContext
    )

    /**
     * Turns the plan JSON Claude returned into a [DayPlan].
     *
     * [knownTasks] are the real Google Tasks the plan was built from. A block's `sourceTaskId` is
     * kept only if it matches one of them, and its list id is then taken from that task rather than
     * from the reply. An id Claude made up (or a task title put where an id belongs) is dropped, so
     * a plan block never points at a task that isn't there.
     */
    fun parseDayPlanResponse(
        responseJson: String,
        targetDate: LocalDate,
        knownTasks: List<ExistingTaskRef>
    ): DayPlan {
        val root = JsonParser.parseString(responseJson).asJsonObject
        val tasksById = knownTasks.associateBy { it.id }

        val parsedDate = try {
            LocalDate.parse(root.get("targetDate").asString)
        } catch (_: Exception) { targetDate }

        val confidence = runCatching { root.get("confidence")?.asFloat }.getOrNull() ?: 0.7f
        val warning = root.stringValue("warning")
        val summary = root.stringValue("summary") ?: "Plan ready"

        val blocksArray = root.getAsJsonArray("blocks")
        val blocks = (0 until blocksArray.size()).map { i ->
            val obj = blocksArray[i].asJsonObject
            val startTime = LocalTime.parse(obj.get("startTime").asString, DateTimeFormatter.ofPattern("HH:mm"))
            val endTime = LocalTime.parse(obj.get("endTime").asString, DateTimeFormatter.ofPattern("HH:mm"))
            // An id that is not a real task (invented, or a title put where an id belongs) links to nothing.
            val sourceTask = obj.stringValue("sourceTaskId")?.let { tasksById[it] }

            PlanBlock(
                title = obj.get("title").asString,
                startTime = parsedDate.atTime(startTime),
                endTime = parsedDate.atTime(endTime),
                category = try {
                    BlockCategory.valueOf(obj.get("category").asString)
                } catch (_: Exception) { BlockCategory.ACTIVE },
                isExistingEvent = runCatching { obj.get("isExistingEvent")?.asBoolean }.getOrNull() ?: false,
                existingEventId = obj.stringValue("existingEventId"),
                notes = obj.stringValue("notes"),
                sourceTaskId = sourceTask?.id,
                sourceTaskListId = sourceTask?.listId,
                confidence = runCatching { obj.get("confidence")?.asFloat }.getOrNull() ?: 1.0f,
                flexibility = try {
                    Flexibility.valueOf(obj.get("flexibility")?.asString ?: "FLEXIBLE")
                } catch (_: Exception) { Flexibility.FLEXIBLE }
            )
        }

        return DayPlan(
            targetDate = parsedDate,
            blocks = blocks.sortedBy { it.startTime },
            summary = summary,
            confidence = confidence,
            warning = warning
        ).validated()
    }

    /**
     * Reads a day plan reply that may be a clarifying question instead of a plan.
     *
     * It is a [DayPlanReply.Question] only when [allowQuestion] is true, the reply's `question` is
     * not blank and it has no blocks. Anything else is read as a plan by [parseDayPlanResponse],
     * so a question on a turn where none is allowed (the answer turn, an adjustment) is ignored.
     */
    fun parseDayPlanReply(
        responseJson: String,
        targetDate: LocalDate,
        knownTasks: List<ExistingTaskRef>,
        allowQuestion: Boolean
    ): DayPlanReply {
        if (allowQuestion) {
            val root = JsonParser.parseString(responseJson).asJsonObject
            val question = root.stringValue("question")?.trim()?.takeIf { it.isNotEmpty() }
            val blockCount = root.get("blocks")?.takeIf { it.isJsonArray }?.asJsonArray?.size() ?: 0
            if (question != null && blockCount == 0) return DayPlanReply.Question(question)
        }
        return DayPlanReply.Plan(parseDayPlanResponse(responseJson, targetDate, knownTasks))
    }

    /**
     * Call Claude for day planning using a structured [ClaudePrompt].
     * Returns the raw JSON text from the response.
     */
    suspend fun callClaudeForDayPlan(apiKey: String, prompt: ClaudePrompt): String = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val text = sendPrompt(apiKey, prompt, DAY_PLAN_CONFIG)
        val elapsed = System.currentTimeMillis() - start
        Log.d(TAG, "callClaudeForDayPlan latency: ${elapsed}ms")
        latencyCallback?.invoke("dayplan", elapsed)
        text
    }

    /**
     * Call Claude for day plan adjustments using multi-turn conversation.
     * Each turn is (role, text) with role "user" or "assistant". Returns the raw JSON text.
     * [settings] are the settings of the first plan; null means the standard day plan settings.
     */
    suspend fun callClaudeForDayPlanMultiTurn(
        apiKey: String,
        systemInstruction: String,
        turns: List<Pair<String, String>>,
        settings: ClaudeCallSettings? = null
    ): String = withContext(Dispatchers.IO) {
        val requestBody = buildClaudeRequestBody(
            model = DAY_PLAN_CONFIG.model,
            system = systemInstruction,
            turns = turns,
            settings = settings ?: DAY_PLAN_SETTINGS
        )
        val start = System.currentTimeMillis()
        val text = extractClaudeText(apiClient.sendMessage(apiKey, requestBody, DAY_PLAN_CONFIG))
        val elapsed = System.currentTimeMillis() - start
        Log.d(TAG, "callClaudeForDayPlanMultiTurn latency: ${elapsed}ms")
        latencyCallback?.invoke("dayplan_multiturn", elapsed)
        text
    }

    /**
     * Fetches real-time context (weather, local events, holidays) with Claude's web search tool.
     * Returns plain text on success, null on any failure (grounding failures are silent).
     *
     * Anthropic runs the search on its side: this is one request, with at most two searches.
     * It is a plain-text call on purpose, so it carries no output schema.
     */
    suspend fun fetchGroundingContext(
        apiKey: String,
        location: String?,
        date: LocalDate
    ): String? = withContext(Dispatchers.IO) {
        try {
            val dayOfWeek = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            val dateStr = date.format(DateTimeFormatter.ofPattern("MMMM d, yyyy"))

            val locationLine = if (!location.isNullOrBlank()) {
                "My location is: $location."
            } else {
                "Location not configured."
            }

            val userContent = buildString {
                appendLine("Today is $dayOfWeek, $dateStr. $locationLine")
                appendLine()
                appendLine("Please search the web and provide a concise plain-text summary (under 150 words) of:")
                if (!location.isNullOrBlank()) {
                    appendLine("1. Today's weather conditions and forecast for $location")
                    appendLine("2. Any noteworthy local events or activities happening today near $location")
                }
                appendLine("${if (!location.isNullOrBlank()) "3" else "1"}. Any national holidays, observances, or culturally significant events today")
                appendLine()
                appendLine("Plain text only. No markdown, no bullet points, no headers.")
            }

            val systemInstruction =
                "You are a helpful assistant. Use your web search tool to look up real-time information. " +
                "Summarize your findings concisely in plain prose."

            val tools = JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("type", CLAUDE_WEB_SEARCH_TOOL_TYPE)
                    addProperty("name", "web_search")
                    addProperty("max_uses", 2)
                })
            }
            val requestBody = buildClaudeRequestBody(
                model = GROUNDING_CONFIG.model,
                system = systemInstruction,
                turns = listOf("user" to userContent),
                settings = GROUNDING_SETTINGS,
                tools = tools
            )

            val start = System.currentTimeMillis()
            val responseJson = apiClient.sendMessage(apiKey, requestBody, GROUNDING_CONFIG)
            val elapsed = System.currentTimeMillis() - start

            Log.d(TAG_GROUNDING, "Grounding context fetched in ${elapsed}ms")
            this@ClaudeCaptureRepository.latencyCallback?.invoke("grounding", elapsed)

            val text = extractClaudeText(responseJson)
            if (text.isBlank()) null else text
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG_GROUNDING, "Grounding context fetch failed: ${e.message}")
            null
        }
    }

    // ── Response parsers ──────────────────────────────────────────────

    /**
     * Reads a voice reply. Text that is not the JSON object asked for is a [ClaudeError.BadResponse],
     * like a reply that stopped on max_tokens, so the user reads "Claude sent something
     * unexpected" and not "Couldn't reach Claude".
     */
    private fun parseVoiceResponseJson(
        rawJson: String,
        rawTranscript: String,
        existingLists: List<ExistingListRef>,
        existingTasks: List<ExistingTaskRef>
    ): ParsedVoiceResponse = try {
        readVoiceResponseJson(rawJson, rawTranscript, existingLists, existingTasks)
    } catch (e: ClaudeError) {
        throw e
    } catch (e: RuntimeException) {
        throw ClaudeError.BadResponse("Voice reply was not usable JSON: ${e.message}")
    }

    private fun readVoiceResponseJson(
        rawJson: String,
        rawTranscript: String,
        existingLists: List<ExistingListRef>,
        existingTasks: List<ExistingTaskRef>
    ): ParsedVoiceResponse {
        val root = JsonParser.parseString(rawJson).asJsonObject

        val intentStr = root.stringValue("intent") ?: "add"
        var intentFallbackMessage: String? = null
        val intent = try {
            VoiceIntent.valueOf(intentStr.uppercase())
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Unknown voice intent '$intentStr', defaulting to ADD", e)
            intentFallbackMessage =
                "I wasn't sure what you meant — treating this as a new task. You can edit or cancel before confirming."
            VoiceIntent.ADD
        }

        val clarification = root.stringValue("clarification") ?: intentFallbackMessage

        val tasksArray = root.getAsJsonArray("tasks")
        val tasks = if (tasksArray != null && tasksArray.size() > 0) {
            tasksArray.map { element ->
                val obj = element.asJsonObject
                val title = obj.stringValue("title")?.trim()?.takeIf { it.isNotEmpty() } ?: ""
                val dueDate = obj.stringValue("dueDate")?.let { raw ->
                    runCatching { LocalDate.parse(raw) }.getOrNull()
                }
                val preferredTime = obj.stringValue("preferredTime")?.let { raw ->
                    runCatching { PreferredTime.valueOf(raw.uppercase()) }.getOrNull()
                }
                val targetListId = obj.stringValue("targetListId")
                    ?.takeIf { candidateId -> existingLists.any { it.id == candidateId } }
                val newListName = obj.stringValue("newListName")
                // For add and amend this id is the parent of a new task, and Google Tasks has
                // only one level, so a subtask is no use there. For the other intents it is the
                // task acted on, and a subtask is a fair target.
                val parentTaskId = obj.stringValue("parentTaskId")
                    ?.takeIf { pId ->
                        existingTasks.any {
                            it.id == pId && (it.parentId == null || intent !in PARENT_ID_INTENTS)
                        }
                    }
                val confidence = try {
                    obj.get("confidence")?.asFloat ?: 0.5f
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to parse confidence for task '$title', defaulting to 0.5", e)
                    0.5f
                }
                val duplicateOf = obj.stringValue("duplicateOf")
                    ?.takeIf { dId -> existingTasks.any { it.id == dId } }

                val recurrenceRule = runCatching {
                    val rec = obj.getAsJsonObject("recurrence")
                    if (rec == null || rec.isJsonNull) null
                    else {
                        val freqStr = rec.stringValue("frequency") ?: return@runCatching null
                        val freq = RecurrenceFrequency.valueOf(freqStr.uppercase())
                        val interval = rec.get("interval")?.asInt ?: 1
                        val anchor = rec.stringValue("anchor")
                        RecurrenceRule(freq, interval, anchor)
                    }
                }.getOrNull()

                val priority = obj.stringValue("priority")?.let { raw ->
                    try {
                        TaskPriority.valueOf(raw.uppercase())
                    } catch (e: IllegalArgumentException) {
                        Log.w(TAG, "Unknown priority '$raw' for task '$title', defaulting to NORMAL", e)
                        null
                    }
                } ?: TaskPriority.NORMAL

                val sharedParentName = obj.stringValue("sharedParentName")
                val suggestedListName = obj.stringValue("suggestedListName")
                    ?.trim()?.takeIf { it.isNotEmpty() }
                val startTime = obj.stringValue("startTime")?.let { raw ->
                    runCatching { LocalTime.parse(raw.trim()) }.getOrNull()
                }

                ParsedVoiceTaskItem(
                    title = title,
                    dueDate = dueDate,
                    preferredTime = preferredTime,
                    targetListId = targetListId,
                    newListName = newListName,
                    parentTaskId = parentTaskId,
                    confidence = confidence.coerceIn(0f, 1f),
                    duplicateOf = duplicateOf,
                    recurrenceRule = recurrenceRule,
                    priority = priority,
                    sharedParentName = sharedParentName,
                    startTime = startTime,
                    suggestedListName = suggestedListName
                )
            }
        } else {
            emptyList()
        }

        // ADD and AMEND save by title, so a task with no title can never be saved. If Claude
        // returned none with a title, keep the words as spoken rather than showing an empty
        // draft whose Confirm saves nothing.
        if (intent == VoiceIntent.ADD || intent == VoiceIntent.AMEND) {
            val titled = tasks.filter { it.title.isNotBlank() }
            if (titled.isEmpty() && rawTranscript.isNotBlank()) {
                return ParsedVoiceResponse(
                    intent = intent,
                    tasks = listOf(
                        ParsedVoiceTaskItem(
                            title = rawTranscript.trim(),
                            dueDate = null,
                            preferredTime = null,
                            targetListId = null,
                            newListName = null,
                            parentTaskId = null,
                            confidence = 0.3f,
                            duplicateOf = null
                        )
                    ),
                    clarification = clarification
                        ?: "I couldn't split that into tasks, so here it is as you said it.",
                    rawTranscript = rawTranscript
                )
            }
            return ParsedVoiceResponse(intent, titled, clarification, rawTranscript)
        }

        return ParsedVoiceResponse(
            intent = intent,
            tasks = tasks,
            clarification = clarification,
            rawTranscript = rawTranscript
        )
    }

    private fun JsonObject.stringValue(key: String): String? {
        if (!has(key)) return null
        val element = get(key) ?: return null
        if (element.isJsonNull) return null
        val raw = element.asString.trim()
        return raw.takeUnless { it.isEmpty() || it.equals("null", ignoreCase = true) }
    }
}
