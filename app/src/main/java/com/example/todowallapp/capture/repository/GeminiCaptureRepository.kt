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

/** Free-tier preview model with most generous limits (15 RPM / 500 RPD). */
internal const val GEMINI_MODEL_PRIMARY = "gemini-3.1-flash-lite-preview"
/** Stable free-tier fallback used when primary returns Overloaded. */
internal const val GEMINI_MODEL_FALLBACK = "gemini-2.5-flash"

/**
 * Talks to Gemini for photo capture, voice commands and day plans.
 *
 * Request and response types are in `GeminiModels.kt`, prompt text in
 * `GeminiPrompts.kt`, and the HTTP client with its retry loop in
 * `GeminiHttpClient.kt`. This class builds request bodies, picks the model
 * (including the voice fallback) and parses the responses.
 */
class GeminiCaptureRepository(
    private val jsonParser: GeminiJsonParser = GeminiJsonParser(),
    private val gson: Gson = Gson(),
    private val apiClient: GeminiApiClient = HttpGeminiApiClient(gson),
    private val imageEncoder: (ByteArray) -> String = { bytes ->
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    }
) {

    /**
     * Optional latency callback. Called after each Gemini HTTP call completes.
     * First arg: call tag (e.g. "dayplan", "dayplan_multiturn"). Second arg: elapsed milliseconds.
     */
    @Volatile var latencyCallback: ((String, Long) -> Unit)? = null

    companion object {
        private const val TAG = "GeminiCapture"
        private const val TAG_GROUNDING = "GeminiGrounding"
        const val DAY_PLAN_MODEL = GEMINI_MODEL_PRIMARY

        // ── Response schemas ─────────────────────────────────────────────

        val DAY_PLAN_SCHEMA: JsonObject by lazy {
            JsonParser.parseString("""
            {
              "type": "OBJECT",
              "properties": {
                "targetDate": { "type": "STRING" },
                "confidence": { "type": "NUMBER" },
                "warning": { "type": "STRING", "nullable": true },
                "summary": { "type": "STRING" },
                "blocks": {
                  "type": "ARRAY",
                  "items": {
                    "type": "OBJECT",
                    "properties": {
                      "title": { "type": "STRING" },
                      "startTime": { "type": "STRING" },
                      "endTime": { "type": "STRING" },
                      "category": { "type": "STRING" },
                      "isExistingEvent": { "type": "BOOLEAN" },
                      "existingEventId": { "type": "STRING", "nullable": true },
                      "notes": { "type": "STRING", "nullable": true },
                      "sourceTaskId": { "type": "STRING", "nullable": true },
                      "sourceTaskListId": { "type": "STRING", "nullable": true },
                      "confidence": { "type": "NUMBER" },
                      "flexibility": { "type": "STRING" }
                    },
                    "required": ["title", "startTime", "endTime", "category", "isExistingEvent"]
                  }
                }
              },
              "required": ["targetDate", "confidence", "summary", "blocks"]
            }
            """.trimIndent()).asJsonObject
        }

        val VOICE_RESPONSE_SCHEMA: JsonObject by lazy {
            JsonParser.parseString("""
            {
              "type": "OBJECT",
              "properties": {
                "intent": { "type": "STRING" },
                "tasks": {
                  "type": "ARRAY",
                  "items": {
                    "type": "OBJECT",
                    "properties": {
                      "title": { "type": "STRING" },
                      "dueDate": { "type": "STRING", "nullable": true },
                      "preferredTime": { "type": "STRING", "nullable": true },
                      "targetListId": { "type": "STRING", "nullable": true },
                      "newListName": { "type": "STRING", "nullable": true },
                      "parentTaskId": { "type": "STRING", "nullable": true },
                      "sharedParentName": { "type": "STRING", "nullable": true },
                      "confidence": { "type": "NUMBER" },
                      "duplicateOf": { "type": "STRING", "nullable": true },
                      "recurrence": {
                        "type": "OBJECT",
                        "nullable": true,
                        "properties": {
                          "frequency": { "type": "STRING" },
                          "interval": { "type": "INTEGER" },
                          "anchor": { "type": "STRING", "nullable": true }
                        },
                        "required": ["frequency", "interval"]
                      },
                      "priority": { "type": "STRING" }
                    },
                    "required": ["title", "confidence", "priority"]
                  }
                },
                "clarification": { "type": "STRING", "nullable": true }
              },
              "required": ["intent", "tasks"]
            }
            """.trimIndent()).asJsonObject
        }

        val LIST_CAPTURE_SCHEMA: JsonObject by lazy {
            JsonParser.parseString("""
            {
              "type": "OBJECT",
              "properties": {
                "lists": {
                  "type": "ARRAY",
                  "items": {
                    "type": "OBJECT",
                    "properties": {
                      "name": { "type": "STRING" },
                      "target": { "type": "STRING" },
                      "existingListId": { "type": "STRING", "nullable": true },
                      "tasks": {
                        "type": "ARRAY",
                        "items": {
                          "type": "OBJECT",
                          "properties": {
                            "title": { "type": "STRING" },
                            "dueDate": { "type": "STRING", "nullable": true },
                            "subtasks": { "type": "ARRAY" }
                          },
                          "required": ["title"]
                        }
                      }
                    },
                    "required": ["name", "target", "tasks"]
                  }
                }
              },
              "required": ["lists"]
            }
            """.trimIndent()).asJsonObject
        }

        /**
         * Build a Gemini generationConfig JSON object with given temperature and
         * optional response schema. Always sets responseMimeType to application/json.
         */
        fun buildGenerationConfig(
            temperature: Double = 0.1,
            responseSchema: JsonObject? = null
        ): JsonObject = JsonObject().apply {
            addProperty("temperature", temperature)
            addProperty("responseMimeType", "application/json")
            if (responseSchema != null) {
                add("responseSchema", responseSchema)
            }
        }
    }

    // ── Request body builders ─────────────────────────────────────────

    private fun systemInstructionJson(text: String): JsonObject = JsonObject().apply {
        add("parts", JsonArray().apply {
            add(JsonObject().apply { addProperty("text", text) })
        })
    }

    /**
     * Construct a Gemini API request body from a GeminiPrompt, with optional
     * extra parts (e.g., inline image data) appended to the user content parts.
     */
    private fun buildRequestBody(
        prompt: GeminiPrompt,
        extraParts: List<JsonObject> = emptyList()
    ): JsonObject = JsonObject().apply {
        add("systemInstruction", systemInstructionJson(prompt.systemInstruction))
        // contents (user role)
        add("contents", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("role", "user")
                add("parts", JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("text", prompt.userContent)
                    })
                    extraParts.forEach { add(it) }
                })
            })
        })
        // generationConfig
        prompt.generationConfig?.let { add("generationConfig", it) }
    }

    /**
     * Build a multi-turn request body for conversational Gemini use (e.g., plan adjustments).
     * Each turn is a pair of (role, content). The list alternates user/model entries and must end with a user entry.
     */
    fun buildMultiTurnRequestBody(
        systemInstruction: String,
        turns: List<Pair<String, String>>,
        generationConfig: JsonObject? = null
    ): JsonObject = JsonObject().apply {
        add("systemInstruction", systemInstructionJson(systemInstruction))
        add("contents", JsonArray().apply {
            for ((role, content) in turns) {
                add(JsonObject().apply {
                    addProperty("role", role)
                    add("parts", JsonArray().apply {
                        add(JsonObject().apply { addProperty("text", content) })
                    })
                })
            }
        })
        generationConfig?.let { add("generationConfig", it) }
    }

    /**
     * Like buildRequestBody() but adds googleSearch grounding tool.
     * IMPORTANT: Must NOT include responseSchema — mutually exclusive with grounding in the Gemini API.
     */
    private fun buildGroundingRequestBody(
        systemInstruction: String,
        userContent: String
    ): JsonObject = JsonObject().apply {
        add("systemInstruction", systemInstructionJson(systemInstruction))
        add("contents", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("role", "user")
                add("parts", JsonArray().apply {
                    add(JsonObject().apply { addProperty("text", userContent) })
                })
            })
        })
        // googleSearch grounding tool — incompatible with responseSchema/responseMimeType
        add("tools", JsonArray().apply {
            add(JsonObject().apply {
                add("googleSearch", JsonObject())
            })
        })
        // Only temperature — no responseSchema or responseMimeType
        add("generationConfig", JsonObject().apply {
            addProperty("temperature", 0.1)
        })
    }

    // ── Public API ────────────────────────────────────────────────────

    suspend fun validateApiKey(apiKey: String): Result<Unit> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val requestBody = JsonObject().apply {
                add("contents", JsonArray().apply {
                    add(JsonObject().apply {
                        add("parts", JsonArray().apply {
                            add(JsonObject().apply {
                                addProperty("text", "Respond with exactly OK.")
                            })
                        })
                    })
                })
            }

            val response = apiClient.generateContent(
                apiKey = apiKey,
                requestBody = requestBody
            )
            val text = extractTextFromGeminiResponse(response)
            if (!text.contains("OK", ignoreCase = true)) {
                error("Gemini key validation failed")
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
            val firstPrompt = buildCaptureGeminiPrompt(existingLists, todayDate, malformedRetry = false)
            val firstAttemptText = callGeminiForJson(apiKey, firstPrompt, imageJpegBytes)
            val firstParse = jsonParser.parse(firstAttemptText)
            if (firstParse.isSuccess) {
                return@suspendRunCatching firstParse.getOrThrow()
            }

            val retryPrompt = buildCaptureGeminiPrompt(existingLists, todayDate, malformedRetry = true)
            val secondAttemptText = callGeminiForJson(apiKey, retryPrompt, imageJpegBytes)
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
                val prompt = buildVoiceGeminiPrompt(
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
                val requestBody = buildRequestBody(prompt)
                val response = apiClient.generateContent(
                    apiKey = apiKey,
                    requestBody = requestBody,
                    config = config
                )
                val responseText = extractTextFromGeminiResponse(response)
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
                val prompt = buildRescheduleRetryGeminiPrompt(
                    originalTranscript = originalTranscript,
                    targetTaskTitle = targetTaskTitle,
                    firstParsedDate = firstParsedDate,
                    clarificationTranscript = clarificationTranscript,
                    existingLists = existingLists,
                    todayDate = todayDate
                )
                val requestBody = buildRequestBody(prompt)
                val response = apiClient.generateContent(
                    apiKey = apiKey,
                    requestBody = requestBody,
                    config = config
                )
                val responseText = extractTextFromGeminiResponse(response)
                parseVoiceResponseJson(responseText, clarificationTranscript, existingLists, existingTasks)
            }
        }
    }

    /**
     * Run [block] against the primary model. If the primary throws
     * [GeminiError.Overloaded] (after its own retry loop), retry once
     * against the fallback model. All other [GeminiError] subtypes propagate
     * immediately — switching models won't fix bad keys or malformed responses.
     *
     * If the fallback also fails, the PRIMARY error is rethrown — its message
     * mentions the user-visible model and is more recognizable in logs.
     */
    private suspend fun <T> withVoiceModelFallback(block: suspend (GeminiRequestConfig) -> T): T {
        val primaryConfig = GeminiRequestConfig(model = GEMINI_MODEL_PRIMARY)
        return try {
            block(primaryConfig)
        } catch (primary: GeminiError.Overloaded) {
            try {
                block(GeminiRequestConfig(model = GEMINI_MODEL_FALLBACK))
            } catch (_: GeminiError) {
                throw primary
            }
        }
    }

    // ── Gemini call helpers ───────────────────────────────────────────

    private suspend fun callGeminiForJson(
        apiKey: String,
        prompt: GeminiPrompt,
        imageJpegBytes: ByteArray
    ): String {
        val encodedImage = imageEncoder(imageJpegBytes)
        val imagePart = JsonObject().apply {
            add("inlineData", JsonObject().apply {
                addProperty("mimeType", "image/jpeg")
                addProperty("data", encodedImage)
            })
        }
        val requestBody = buildRequestBody(prompt, extraParts = listOf(imagePart))
        val response = apiClient.generateContent(
            apiKey = apiKey,
            requestBody = requestBody
        )
        return extractTextFromGeminiResponse(response)
    }

    private fun extractTextFromGeminiResponse(responseBody: String): String {
        val root = JsonParser.parseString(responseBody).asJsonObject
        return root.getAsJsonArray("candidates")
            ?.firstOrNull()
            ?.asJsonObject
            ?.getAsJsonObject("content")
            ?.getAsJsonArray("parts")
            ?.firstOrNull()
            ?.asJsonObject
            ?.get("text")
            ?.asString
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: error("Gemini did not return text content")
    }

    // ── Day Organizer ───────────────────────────────────────────────────────────────────────────────────────────

    /** The prompt text lives in [createDayPlanGeminiPrompt]; this stays because the day organizer calls it here. */
    fun buildDayPlanGeminiPrompt(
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
        energyProfile: EnergyProfile = EnergyProfile.BALANCED
    ): GeminiPrompt = createDayPlanGeminiPrompt(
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
        energyProfile = energyProfile
    )


    fun parseDayPlanResponse(responseJson: String, targetDate: LocalDate): DayPlan {
        val root = JsonParser.parseString(responseJson).asJsonObject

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
                sourceTaskId = obj.stringValue("sourceTaskId"),
                sourceTaskListId = obj.stringValue("sourceTaskListId"),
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
     * Call Gemini for day planning using a structured GeminiPrompt.
     * Returns the raw JSON text from the response.
     */
    suspend fun callGeminiForDayPlan(apiKey: String, prompt: GeminiPrompt): String = withContext(Dispatchers.IO) {
        val requestBody = buildRequestBody(prompt)
        val config = GeminiRequestConfig(
            model = DAY_PLAN_MODEL,
            connectTimeoutMs = 30_000,
            readTimeoutMs = 90_000
        )
        val start = System.currentTimeMillis()
        val response = apiClient.generateContent(apiKey = apiKey, requestBody = requestBody, config = config)
        val elapsed = System.currentTimeMillis() - start
        Log.d(TAG, "callGeminiForDayPlan latency: ${elapsed}ms")
        latencyCallback?.invoke("dayplan", elapsed)
        extractTextFromGeminiResponse(response)
    }

    /**
     * Call Gemini for day plan adjustments using multi-turn conversation.
     * Each turn is (userText, modelText). Returns the raw JSON text.
     */
    suspend fun callGeminiForDayPlanMultiTurn(
        apiKey: String,
        systemInstruction: String,
        turns: List<Pair<String, String>>,
        generationConfig: JsonObject? = null
    ): String = withContext(Dispatchers.IO) {
        val requestBody = buildMultiTurnRequestBody(
            systemInstruction = systemInstruction,
            turns = turns,
            generationConfig = generationConfig ?: buildGenerationConfig(
                temperature = 0.3,
                responseSchema = DAY_PLAN_SCHEMA
            )
        )
        val config = GeminiRequestConfig(
            model = DAY_PLAN_MODEL,
            connectTimeoutMs = 30_000,
            readTimeoutMs = 90_000
        )
        val start = System.currentTimeMillis()
        val response = apiClient.generateContent(apiKey = apiKey, requestBody = requestBody, config = config)
        val elapsed = System.currentTimeMillis() - start
        Log.d(TAG, "callGeminiForDayPlanMultiTurn latency: ${elapsed}ms")
        latencyCallback?.invoke("dayplan_multiturn", elapsed)
        extractTextFromGeminiResponse(response)
    }

    /**
     * Fetches real-time context (weather, local events, holidays) via Gemini search grounding.
     * Returns plain text on success, null on any failure (grounding failures are silent).
     *
     * IMPORTANT: Uses googleSearch grounding tool, which is incompatible with responseSchema.
     * This is intentionally a plain-text call — do NOT add responseSchema here.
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
                "You are a helpful assistant. Use your Google Search tool to look up real-time information. " +
                "Summarize your findings concisely in plain prose."

            val requestBody = buildGroundingRequestBody(systemInstruction, userContent)
            val config = GeminiRequestConfig(
                model = DAY_PLAN_MODEL,
                connectTimeoutMs = 15_000,
                readTimeoutMs = 30_000
            )

            val start = System.currentTimeMillis()
            val responseJson = apiClient.generateContent(apiKey = apiKey, requestBody = requestBody, config = config)
            val elapsed = System.currentTimeMillis() - start

            Log.d(TAG_GROUNDING, "Grounding context fetched in ${elapsed}ms")
            this@GeminiCaptureRepository.latencyCallback?.invoke("grounding", elapsed)

            val text = extractTextFromGeminiResponse(responseJson)
            if (text.isBlank()) null else text
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG_GROUNDING, "Grounding context fetch failed: ${e.message}")
            null
        }
    }

    // ── Response parsers ──────────────────────────────────────────────

    private fun parseVoiceResponseJson(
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
                val parentTaskId = obj.stringValue("parentTaskId")
                    ?.takeIf { pId -> existingTasks.any { it.id == pId } }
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
                    sharedParentName = sharedParentName
                )
            }
        } else {
            emptyList()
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
