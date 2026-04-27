package com.example.todowallapp.capture.repository

import android.util.Base64
import android.util.Log
import com.example.todowallapp.capture.model.ParsedCapture
import com.example.todowallapp.data.model.BlockCategory
import com.example.todowallapp.data.model.DayPlan
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.Flexibility
import com.example.todowallapp.data.model.validated
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.data.model.RecurrenceFrequency
import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.data.model.TaskPriority
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private const val GEMINI_API_BASE =
    "https://generativelanguage.googleapis.com/v1beta/models"

enum class VoiceIntent { ADD, COMPLETE, RESCHEDULE, DELETE, QUERY, AMEND, DAY_PLAN }

enum class PreferredTime { MORNING, AFTERNOON, EVENING }

data class ParsedVoiceTaskItem(
    val title: String,
    val dueDate: LocalDate?,
    val preferredTime: PreferredTime?,
    val targetListId: String?,
    val newListName: String?,
    val parentTaskId: String?,
    val confidence: Float,
    val duplicateOf: String?,
    val recurrenceRule: RecurrenceRule? = null,
    val priority: TaskPriority = TaskPriority.NORMAL,
    val sharedParentName: String? = null
)

data class ParsedVoiceResponse(
    val intent: VoiceIntent,
    val tasks: List<ParsedVoiceTaskItem>,
    val clarification: String?,
    val rawTranscript: String
)

data class ExistingTaskRef(
    val id: String,
    val title: String,
    val listId: String,
    val listTitle: String? = null,
    val dueDate: LocalDate? = null,
    val priority: TaskPriority = TaskPriority.NORMAL,
    val preferredTime: String? = null,
    val recurrenceInfo: String? = null
)

/** Free-tier preview model with most generous limits (15 RPM / 500 RPD). */
internal const val GEMINI_MODEL_PRIMARY = "gemini-3.1-flash-lite-preview"
/** Stable free-tier fallback used when primary returns Overloaded. */
internal const val GEMINI_MODEL_FALLBACK = "gemini-2.5-flash"

/**
 * Configuration for a Gemini API request: model, timeouts, etc.
 */
data class GeminiRequestConfig(
    val model: String = GEMINI_MODEL_PRIMARY,
    val connectTimeoutMs: Int = 20_000,
    val readTimeoutMs: Int = 35_000
)

/**
 * A structured Gemini prompt with separate system instruction and user content,
 * plus an optional generationConfig object.
 */
data class GeminiPrompt(
    val systemInstruction: String,
    val userContent: String,
    val generationConfig: JsonObject? = null
)

interface GeminiApiClient {
    fun generateContent(
        apiKey: String,
        requestBody: JsonObject,
        config: GeminiRequestConfig = GeminiRequestConfig()
    ): String
}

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
        const val DEFAULT_MODEL = "gemini-3.1-flash-lite-preview"
        const val DAY_PLAN_MODEL = "gemini-3.1-flash-lite-preview"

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

    /**
     * Construct a Gemini API request body from a GeminiPrompt, with optional
     * extra parts (e.g., inline image data) appended to the user content parts.
     */
    private fun buildRequestBody(
        prompt: GeminiPrompt,
        extraParts: List<JsonObject> = emptyList()
    ): JsonObject = JsonObject().apply {
        // systemInstruction
        add("systemInstruction", JsonObject().apply {
            add("parts", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("text", prompt.systemInstruction)
                })
            })
        })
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
        add("systemInstruction", JsonObject().apply {
            add("parts", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("text", systemInstruction)
                })
            })
        })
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
        add("systemInstruction", JsonObject().apply {
            add("parts", JsonArray().apply {
                add(JsonObject().apply { addProperty("text", systemInstruction) })
            })
        })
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
        runCatching {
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
        runCatching {
            val firstPrompt = buildCaptureGeminiPrompt(existingLists, todayDate, malformedRetry = false)
            val firstAttemptText = callGeminiForJson(apiKey, firstPrompt, imageJpegBytes)
            val firstParse = jsonParser.parse(firstAttemptText)
            if (firstParse.isSuccess) {
                return@runCatching firstParse.getOrThrow()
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
        runCatching {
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
        runCatching {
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

    private fun callGeminiForJson(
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

    // ── Day Organizer prompts ──────────────────────────────────────────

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
    ): GeminiPrompt {
        val wakeTime = String.format("%02d:00", wakeHour)
        val sleepTime = String.format("%02d:00", sleepHour)
        val noonHour = maxOf(wakeHour + 1, 12) // ensure noon is after wake

        val timeContext = if (targetDate == LocalDate.now()) {
            "Start scheduling from ${currentTime.format(DateTimeFormatter.ofPattern("HH:mm"))} (round to next half-hour)."
        } else {
            "Start scheduling from $wakeTime (morning)."
        }

        val dayOfWeek = targetDate.dayOfWeek
        val isWeekend = dayOfWeek == java.time.DayOfWeek.SATURDAY || dayOfWeek == java.time.DayOfWeek.SUNDAY
        val dayTypeLabel = if (isWeekend) "WEEKEND" else "WEEKDAY"

        val weatherRule = if (!weatherForecast.isNullOrEmpty()) """
11. Weather-aware scheduling: today's forecast is $weatherForecast. If weather is bad (RAIN, SNOW, STORM), prefer indoor tasks and avoid outdoor errands. If clear, outdoor errands and exercise are fine."""
        else ""

        val weekendRule = if (isWeekend) """
${if (weatherRule.isNotEmpty()) "12" else "11"}. Weekend scheduling: be more relaxed — larger leisure blocks are normal. Don't assume work obligations unless the user mentions them."""
        else """
${if (weatherRule.isNotEmpty()) "12" else "11"}. Weekday scheduling: assume the user may have work obligations. Schedule personal tasks around work hours unless told otherwise."""

        val energyCurveRule = when (energyProfile) {
            EnergyProfile.MORNING_PERSON -> "Energy profile: MORNING PERSON. Schedule ACTIVE/DEEP_WORK tasks during peak hours ($wakeTime–${String.format("%02d:00", noonHour)}), PASSIVE/LEISURE in the evening (after 17:00). HEALTH (exercise) works well in the morning."
            EnergyProfile.NIGHT_OWL -> "Energy profile: NIGHT OWL. Schedule ACTIVE/DEEP_WORK tasks in the late morning and afternoon (11:00–18:00), PASSIVE tasks in the early morning. HEALTH (exercise) works well in the afternoon or evening."
            EnergyProfile.BALANCED -> "Energy profile: BALANCED. Schedule ACTIVE/DEEP_WORK tasks during mid-morning to early afternoon ($wakeTime–15:00), PASSIVE/LEISURE in the evening (after 17:00)."
        }

        val systemInstruction = """
You are a day planning assistant. The user described what they want to accomplish today.
Produce a time-blocked schedule as a JSON object.

RULES:
1. NEVER move or modify existing calendar events. Include them in the output with isExistingEvent=true.
2. Categorize each NEW block using these categories:
   - ACTIVE: cognitively demanding work tasks
   - PASSIVE: low-attention tasks (laundry, waiting)
   - DEEP_WORK: focused creative/analytical work requiring uninterrupted time (2+ hour blocks preferred)
   - ERRAND: location-based tasks (bank, grocery, post office)
   - MEETING: calls, video meetings, in-person meetings
   - SOCIAL: hangouts, social events
   - HEALTH: exercise, medical appointments, wellness
   - MEAL: breakfast, lunch, dinner, cooking
   - BREAK: rest periods, coffee breaks (schedule every 2-3 hours of continuous work)
   - COMMUTE: travel time between locations
   - LEISURE: reading, walks, relaxation
3. $energyCurveRule ERRAND blocks should cluster together to minimize travel. COMMUTE blocks should buffer location changes. Available hours: $wakeTime–$sleepTime.
4. MEAL blocks at natural meal windows: breakfast $wakeTime–${String.format("%02d:00", wakeHour + 2)}, lunch 12:00–14:00, dinner 18:00–20:00.
5. For PASSIVE tasks with follow-up (e.g., laundry needs changeover), add a notes field and schedule a brief follow-up block at the appropriate time.
6. Estimate durations reasonably. If the user provided durations, use them. Common defaults: dog walk 30min, run 30-45min, bank 30min, grocery 45min, phone call 20-30min.
7. If the user mentioned an existing Google Task by name (fuzzy match), set sourceTaskId to the task ID and sourceTaskListId to the list ID. Otherwise leave null. Respect task metadata: HIGH priority tasks should be scheduled earlier; tasks with a preferred time (morning/afternoon/evening) should be placed accordingly.
8. Leave at least 15 minutes buffer between blocks that require location changes. Use COMMUTE category for travel time > 15 minutes.
9. Return confidence 0.0-1.0 for overall plan AND per-block confidence. Low per-block confidence when: ambiguous duration, unclear categorization, or conflicting constraints.
10. Set flexibility per block: RIGID for meetings, appointments, and events with fixed times; FLEXIBLE for everything else.
11. The summary should be concise: "N blocks, M new — key insight" (e.g., "8 blocks, 6 new — errands clustered at 1pm").
12. Do NOT use emoji in titles. Plain text only.$weatherRule$weekendRule

RESPONSE FORMAT (strict JSON):
{
  "targetDate": "YYYY-MM-DD",
  "confidence": 0.0-1.0,
  "warning": null,
  "summary": "string",
  "blocks": [
    {
      "title": "string",
      "startTime": "HH:mm",
      "endTime": "HH:mm",
      "category": "ACTIVE|PASSIVE|DEEP_WORK|ERRAND|MEETING|SOCIAL|HEALTH|MEAL|BREAK|COMMUTE|LEISURE|EXISTING_EVENT",
      "isExistingEvent": false,
      "existingEventId": null,
      "notes": null,
      "sourceTaskId": null,
      "sourceTaskListId": null,
      "confidence": 0.0-1.0,
      "flexibility": "RIGID|FLEXIBLE"
    }
  ]
}
""".trimIndent()

        val eventsBlock = if (existingEvents.isEmpty()) "No existing events."
        else existingEvents.joinToString("\n") { "- $it" }

        val tasksBlock = if (existingTasks.isEmpty()) "No existing tasks."
        else existingTasks.take(40).joinToString("\n") { ref ->
            val parts = mutableListOf(ref.title)
            parts.add("list: ${ref.listTitle ?: ref.listId}")
            ref.dueDate?.let { parts.add("due: $it") }
            if (ref.priority != TaskPriority.NORMAL) parts.add("priority: ${ref.priority.name}")
            ref.preferredTime?.let { parts.add("preferred: $it") }
            ref.recurrenceInfo?.let { parts.add("recurs: $it") }
            "- ${parts.first()} (${parts.drop(1).joinToString(", ")})"
        }

        val weatherSection = if (!weatherForecast.isNullOrEmpty()) """

WEATHER FORECAST:
$weatherForecast
""" else ""

        val focusedListSection = if (!focusedListTitle.isNullOrEmpty()) """

USER'S FOCUSED LIST: "$focusedListTitle" — prioritize tasks from this list when scheduling.
""" else ""

        val groundingSection = if (!groundingContext.isNullOrBlank()) """

REAL-TIME WEB CONTEXT (fetched via search, use this for weather/events/holidays):
$groundingContext
""" else ""

        val userContent = """
TARGET DATE: $targetDate ($dayTypeLabel — ${dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }})
CURRENT TIME: ${currentTime.format(DateTimeFormatter.ofPattern("HH:mm"))}
$timeContext

EXISTING CALENDAR EVENTS (DO NOT move or modify these — schedule around them):
$eventsBlock

EXISTING GOOGLE TASKS (for reference — match by name if the user mentions one):
$tasksBlock$weatherSection$focusedListSection$groundingSection
USER'S REQUEST:
"$rawTranscription"
""".trimIndent()

        return GeminiPrompt(
            systemInstruction = systemInstruction,
            userContent = userContent,
            generationConfig = buildGenerationConfig(temperature = 0.3, responseSchema = DAY_PLAN_SCHEMA)
        )
    }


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
            val dayOfWeek = date.dayOfWeek.getDisplayName(
                java.time.format.TextStyle.FULL,
                java.util.Locale.getDefault()
            )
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
        } catch (e: Exception) {
            Log.w(TAG_GROUNDING, "Grounding context fetch failed: ${e.message}")
            null
        }
    }

    // ── Prompt builders ───────────────────────────────────────────────

    private fun buildCaptureGeminiPrompt(
        existingLists: List<ExistingListRef>,
        todayDate: LocalDate,
        malformedRetry: Boolean
    ): GeminiPrompt {
        val systemInstruction = """
You are an expert at transcribing handwritten and digital to-do lists from images.

INSTRUCTIONS:
1) List Identification:
   - A centered, underlined, bold, or otherwise visually emphasized standalone line is a PRIMARY List Name indicator.
   - If a word like "Renovation" is centered and underlined at the top, it should be the Name of the list.
   - A standalone heading should NOT also be returned as a task.
   - If the page has a generic heading area and then one clear titled section with multiple child items, prefer using that titled section as the list name instead of returning a generic list like "Tasks".
   - Treat distinct blocks or columns as separate lists.
   - Preserve the original top-to-bottom order of tasks within each visual block.
   - Match lists to the provided 'Existing Google Task lists' by semantic meaning (e.g., 'Shopping' maps to 'Groceries'). If no strong match, create a 'new_list'.

2) Hierarchy & Subtasks:
   - Humans often use colons, indentation, numbering, or symbol shifts to show subtasks.
    * COLON: If a line says "Painting: Buy Paint", "Painting" is the task and "Buy Paint" is its subtask.
    * HEADING COLON: If a line says just "Painting:" and the following lines are related items, "Painting" is the parent task and the following lines are its subtasks.
    * INDENTATION: Items indented further than the one above are subtasks.
    * SYMBOLS: A change in bullet style (e.g., '*' to '-') often indicates a subtask.
    * NUMBERING: A parent may use "1." while children use "-" or "a)".
    * WRAPPER HEADING: If a short heading line is followed by several related items, the heading is a parent task, not a sibling task.
   - CRITICAL: Never combine a parent and child into a single title string (e.g., avoid "Painting: Buy Paint"). Always split them into the 'tasks' and 'subtasks' structure.

3) Flexible Extraction:
   - NO BULLETS: Even if there are no bullets or checkboxes, if items are on separate lines and spatially grouped, treat each line as a task.
   - SPATIAL GROUPING: Items physically below a heading belong to that heading's list.
    - If a short heading-like task such as "Painting" is followed by indented or tightly grouped child lines, keep "Painting" as the parent task and place the following lines in 'subtasks'.
    - CONTINUATION LINES: If a line is clearly just a wrapped continuation of the previous line's text, merge it into the previous task instead of creating a new task or subtask.
    - INLINE SUBTASKS: If a parent heading is followed inline by several child items separated by semicolons or bullets, return them as multiple subtasks.
    - Visual Cues: Symbols like [ ], ( ), -, *, o, or checkmarks indicate tasks.
    - Skip completed items, including crossed-out text, checked boxes, or lines clearly marked done.

4) Task Extraction:
    - Keep titles concise. Remove bullet symbols.
    - Keep short notes or side comments out of the title unless they clearly change the task meaning.
    - Do NOT invent due dates. Only extract a due date if it is explicitly written or clearly attached to that task.

5) Response Format:
   - Return ONLY strict JSON in the following schema:
   {
     "lists": [
       {
         "name": "string",
         "target": "existing|new_list",
         "existingListId": "string|null",
         "tasks": [
           {
             "title": "string",
             "dueDate": "YYYY-MM-DD|null",
             "subtasks": [
               { "title": "string", "dueDate": "YYYY-MM-DD|null", "subtasks": [] }
             ]
           }
         ]
       }
     ]
   }

6) Clean Output: No markdown, no commentary. Just the JSON.
""".trimIndent()

        val listContext = if (existingLists.isEmpty()) {
            "No existing lists found."
        } else {
            existingLists.joinToString(separator = "\n") { list ->
                "- ${list.title} [id=${list.id}]"
            }
        }
        val retryLine = if (malformedRetry) {
            "\nCRITICAL: previous output was malformed. Return ONLY strict JSON, no markdown, no commentary."
        } else {
            ""
        }

        val userContent = """
Today is $todayDate (${todayDate.dayOfWeek}).
Existing Google Task lists:
$listContext

Extract due dates (e.g., 'Friday', 'tomorrow', '3/15'). Convert to YYYY-MM-DD using today's date ($todayDate) for relative resolution.
Return only JSON.$retryLine
""".trimIndent()

        return GeminiPrompt(
            systemInstruction = systemInstruction,
            userContent = userContent,
            generationConfig = buildGenerationConfig(temperature = 0.1, responseSchema = LIST_CAPTURE_SCHEMA)
        )
    }

    private fun buildVoiceGeminiPrompt(
        rawText: String,
        existingLists: List<ExistingListRef>,
        existingTasks: List<ExistingTaskRef>,
        todayDate: LocalDate,
        currentTime: LocalTime,
        calendarEvents: List<String> = emptyList(),
        weatherSummary: String? = null,
        wakeHour: Int = 7,
        sleepHour: Int = 23
    ): GeminiPrompt {
        val systemInstruction = """
You are an expert voice-to-task assistant. You convert natural, conversational speech into structured task operations. Users speak casually and verbosely — your job is to extract precise, actionable intent.

INSTRUCTIONS:

1) INTENT CLASSIFICATION
   Classify the primary intent of the utterance:
   - "add" — creating new tasks (DEFAULT if ambiguous)
   - "complete" — marking existing tasks as done ("mark X as done", "finished X", "X is done", "did X")
   - "reschedule" — changing due date of existing task ("move X to Friday", "push X back a week")
   - "delete" — removing an existing task ("remove X", "delete X", "get rid of X")
   - "query" — asking about tasks ("what's on my list?", "what do I have today?")
   - "amend" — modifying the most recent voice input ("actually make that Friday", "change it to...")
   - "day_plan" — the user wants to plan, organize, or schedule their day/morning/afternoon/evening. They are describing what they need to do and want you to help arrange it. Examples: "what should I do today", "I need to exercise, have a meeting at 2, and do groceries", "organize my afternoon".

   For complete/reschedule/delete: match the spoken description to an existing task by semantic similarity. Set the matching task's ID in the first task item's parentTaskId field (repurposed as "target existing task ID").

2) MULTI-TASK EXTRACTION
   A single utterance may contain multiple tasks. Split compound speech into individual tasks:
   - "Buy milk and call the dentist" → 2 tasks (truly independent actions)
   - "I need to do laundry, oh and pick up the kids at 3, and remind me about the meeting" → 3 tasks
   - Connectors: "and", "also", "oh and", "plus", "as well as", "remind me to also"
   - Each task gets its own entry in the tasks array with independent fields.
   - For non-add intents, there is typically only 1 task (the target of the action).

   SUBTASK GROUPING: When the user describes a main activity with sub-items, use
   sharedParentName to group them as parent + children instead of flat sibling tasks.
   Set sharedParentName to the parent task name on ALL child tasks. If the parent
   already exists in the task list, also set parentTaskId to its ID. If it doesn't
   exist, leave parentTaskId null — the app will create it first, then wire the children.

   CRITICAL — HIERARCHICAL vs FLAT detection:
   - If sub-items are PART OF or NESTED WITHIN a larger activity, they are SUBTASKS:
     "Go to the grocery store and buy bananas and apples"
       → Parent: "Go to grocery store" (with sharedParentName=null, dueDate from context)
       → Child: "Buy bananas" (sharedParentName="Go to grocery store")
       → Child: "Buy apples" (sharedParentName="Go to grocery store")
     "Remind me tomorrow to do the renovation and buy paint and get brushes and lay a tarp"
       → Parent: "Renovation" (dueDate=tomorrow)
       → Children: "Buy paint", "Get brushes", "Lay a tarp" (all with sharedParentName="Renovation")
   - If items are INDEPENDENT actions with no shared context, they are SIBLING tasks:
     "Buy milk and call the dentist" → 2 independent tasks (no sharedParentName)
     "Do laundry and pick up kids" → 2 independent tasks
     "Go to the store and then go to the gym" → 2 independent tasks (separate locations)

   KEY SIGNALS that sub-items belong to a parent:
   - Location/venue grouping: "go to [place] and [do X] and [do Y]" — the place is the parent
   - Activity grouping: "do [project] and [step1] and [step2]" — the project is the parent
   - Shopping grouping: "go shopping and get X and Y and Z" — shopping trip is the parent
   - The "and" items are steps/components/purchases within the larger activity, not separate errands

   The PARENT task entry should NOT have sharedParentName set on itself — only the children
   get sharedParentName. The parent is a regular top-level task. The due date and other
   metadata from the utterance (e.g., "remind me tomorrow") apply to the PARENT task.
   Children inherit the same dueDate as the parent.

3) CONVERSATIONAL NOISE STRIPPING
   Extract the actionable intent and reduce to the shortest imperative phrase that fully captures the task. Speech is messy — strip aggressively:
   - "Uh so like I was thinking we should probably get around to painting the living room" → "Paint living room"
   - "Hey can you remind me to um pick up my prescription from CVS tomorrow" → "Pick up prescription from CVS"
   - "I really need to at some point figure out what's going on with the water heater" → "Check water heater"
   - Remove: hedging, filler (um, uh, like, you know, so), false starts, self-corrections, politeness wrappers, thinking-out-loud phrasing
   - Keep: specific nouns, locations, people, quantities, deadlines

4) TEMPORAL REASONING
   Extract due dates from natural language. Use today's date and day of week for resolution:
   - "tomorrow" → next day
   - "this weekend" → next Saturday
   - "end of week" / "by end of week" → next Friday
   - "next week" → next Monday
   - "next [dayname]" → the [dayname] in the coming week (not this week)
   - "in a couple days" / "in a few days" → today + 2 / today + 3
   - "in a week" → today + 7
   - "by [dayname]" → the nearest future occurrence of that day
   - "soon" / "sometime" / "eventually" / "whenever" → null (no date)
   - "end of month" → last day of current month

   TIME-OF-DAY PREFERENCE (preferredTime field):
   - "first thing" / "in the morning" / "before noon" → "morning"
   - "after lunch" / "this afternoon" / "in the afternoon" → "afternoon"
   - "tonight" / "this evening" / "after work" / "after dinner" → "evening"
   - No time indication → null

5) DUPLICATE DETECTION
   Compare each extracted task against the Existing Tasks provided. If a new task is semantically equivalent to an existing one (same core action, same subject), set duplicateOf to that task's ID.
   - "Buy groceries" is a duplicate of "Get groceries"
   - "Call mom" is a duplicate of "Call Mom"
   - "Buy groceries for the party" is NOT a duplicate of "Buy groceries" (different scope)
   Be conservative — only flag clear semantic matches, not vague similarities.

6) LIST INFERENCE & CREATION
   Route each task to the most appropriate list, even when no list is explicitly mentioned:
   - Infer from task content: "Buy drill bit" → Hardware/Home Improvement list
   - Infer from semantic domain: "Schedule dentist" → Health/Medical or Personal list
   - Match synonyms: "groceries", "food", "ingredients" → Shopping list
   - If explicitly mentioned ("add to my work list"), use the mentioned list
   - If no confident match, set targetListId to null (app will use the current/default list)

   LIST CREATION: If the user explicitly asks to CREATE or MAKE a new list (e.g., "make a new grocery list", "create a shopping list and add milk"):
   - Set targetListId to null
   - Set newListName to the desired list name
   - If a list with that exact name already exists in the available lists, make the name unique by appending the current date
   - All tasks from the utterance that belong to this new list should share the same newListName value
   - If the user does NOT ask to create a new list, set newListName to null

7) CONFIDENCE SCORING
   Rate confidence from 0.0 to 1.0 for each task:
   - 0.85-1.0: Clear, unambiguous single intent with obvious list/date assignment
   - 0.5-0.84: Reasonable inference but some ambiguity (fuzzy list match, implied date)
   - Below 0.5: Uncertain — consider adding a clarification message
   If overall confidence is below 0.5, return a friendly clarification in the clarification field.

8) RESPONSE FORMAT
   Return ONLY strict JSON in this schema:
   {
     "intent": "add|complete|reschedule|delete|query|amend|day_plan",
     "tasks": [
       {
         "title": "string",
         "dueDate": "YYYY-MM-DD|null",
         "preferredTime": "morning|afternoon|evening|null",
         "targetListId": "string|null",
         "newListName": "string|null",
         "parentTaskId": "string|null",
         "sharedParentName": "string|null",
         "confidence": 0.0,
         "duplicateOf": "existing-task-id|null",
         "recurrence": {
           "frequency": "daily|weekly|monthly",
           "interval": 1,
           "anchor": "MONDAY|TUESDAY|WEDNESDAY|THURSDAY|FRIDAY|SATURDAY|SUNDAY|null"
         } or null,
         "priority": "high|normal"
       }
     ],
     "clarification": "string|null"
   }

   For "query" intent, tasks array may be empty.
   For "amend" intent, return the amended version as a single task.
   For "day_plan" intent, tasks array may be empty — the app will handle day planning separately.

9) RECURRENCE DETECTION
   Detect if the user wants a repeating task. Set recurrence only when the user clearly expresses repetition — not for one-off tasks.

   Signals: "every day", "every week", "once a week", "daily", "weekly", "monthly", "every Monday", "twice a week", "every other week", "every month on the 15th", "remind me every Friday"

   - frequency: "daily", "weekly", or "monthly"
   - interval: 1 for "every week/day/month", 2 for "every other week/biweekly", etc.
   - anchor for WEEKLY: full English day name in UPPERCASE ("MONDAY"–"SUNDAY"), or null if no specific day mentioned
   - anchor for MONTHLY: day-of-month as string ("1"–"31"), or null if no specific day mentioned
   - anchor for DAILY: always null

   Examples:
   - "clean the kitchen every Sunday" → {"frequency":"weekly","interval":1,"anchor":"SUNDAY"}
   - "take vitamins every day" → {"frequency":"daily","interval":1,"anchor":null}
   - "pay rent on the first" → {"frequency":"monthly","interval":1,"anchor":"1"}
   - "check in every other week" → {"frequency":"weekly","interval":2,"anchor":null}
   - "buy groceries" (no repetition) → null

   If there is any ambiguity about frequency or the user didn't clearly express repetition, set recurrence to null.

10) PRIORITY DETECTION
    Detect HIGH priority when the user expresses genuine urgency or strong importance. Set priority to "high" only for clear signals — default is "normal".

    HIGH priority signals:
    - Explicit urgency: "urgent", "ASAP", "right away", "immediately", "as soon as possible"
    - Strong need: "I really need to", "I NEED to make sure to", "I absolutely must", "I can't forget to"
    - Consequence implied: "or we'll miss the deadline", "before it's too late", "really important"
    - Emphasis words: "critical", "important", "priority", "crucial", "must"

    NOT high priority (these are normal):
    - "I should", "I want to", "remind me to", "I need to" (without emphasis)
    - "eventually", "sometime", "when I get a chance"
    - General hedging or casual phrasing

11) CLEAN OUTPUT: No markdown, no commentary. Just the JSON.
""".trimIndent()

        val listContext = if (existingLists.isEmpty()) {
            "No existing lists found."
        } else {
            existingLists.joinToString(separator = "\n") { list ->
                "- List: ${list.title} [id=${list.id}]"
            }
        }
        val taskContext = if (existingTasks.isEmpty()) {
            ""
        } else {
            "\nExisting Tasks:\n" + existingTasks.joinToString(separator = "\n") { task ->
                "- Task: ${task.title} [id=${task.id}] in listId=${task.listId}"
            }
        }
        val hour = currentTime.hour
        val timeOfDay = when {
            hour < 12 -> "morning"
            hour < 17 -> "afternoon"
            else -> "evening"
        }

        val dayPlanContext = buildString {
            if (calendarEvents.isNotEmpty()) {
                append("\nToday's calendar events:\n")
                calendarEvents.forEach { event -> append("- $event\n") }
            }
            if (weatherSummary != null) {
                append("\nWeather: $weatherSummary\n")
            }
            if (calendarEvents.isNotEmpty() || weatherSummary != null) {
                append("\nUser wake hour: $wakeHour, sleep hour: $sleepHour\n")
            }
        }

        val userContent = """
CURRENT CONTEXT:
Today: $todayDate (${todayDate.dayOfWeek})
Current time: $currentTime ($timeOfDay)

Available lists:
$listContext$taskContext$dayPlanContext

INPUT TRANSCRIPT:
"$rawText"
""".trimIndent()

        return GeminiPrompt(
            systemInstruction = systemInstruction,
            userContent = userContent,
            generationConfig = buildGenerationConfig(temperature = 0.1, responseSchema = VOICE_RESPONSE_SCHEMA)
        )
    }

    private fun buildRescheduleRetryGeminiPrompt(
        originalTranscript: String,
        targetTaskTitle: String,
        firstParsedDate: LocalDate?,
        clarificationTranscript: String,
        existingLists: List<ExistingListRef>,
        todayDate: LocalDate
    ): GeminiPrompt {
        val systemInstruction = """
You are a voice-to-task assistant. The user spoke a rescheduling request, but your first interpretation was wrong.

TASK:
Re-interpret the user's original request, using the clarification to correct your understanding.
- intent must be "reschedule"
- tasks[0].title should be the target task name
- tasks[0].parentTaskId should remain the same as before (you cannot re-look this up — leave parentTaskId as null if unknown)
- tasks[0].dueDate should reflect the corrected date from the clarification
- Apply the same temporal reasoning rules

Return ONLY strict JSON in this schema:
{
  "intent": "reschedule",
  "tasks": [
    {
      "title": "string",
      "dueDate": "YYYY-MM-DD|null",
      "preferredTime": "morning|afternoon|evening|null",
      "targetListId": "string|null",
      "newListName": "null",
      "parentTaskId": "null",
      "confidence": 0.0,
      "duplicateOf": "null"
    }
  ],
  "clarification": "string|null"
}

No markdown. No commentary. Just the JSON.
""".trimIndent()

        val listContext = if (existingLists.isEmpty()) "No existing lists." else
            existingLists.joinToString("\n") { "- ${it.title} [id=${it.id}]" }
        val firstDateStr = firstParsedDate?.toString() ?: "no date"

        val userContent = """
CURRENT CONTEXT:
Today: $todayDate (${todayDate.dayOfWeek})

Available lists:
$listContext

WHAT HAPPENED:
Original request: "$originalTranscript"
You interpreted this as: move task "$targetTaskTitle" to $firstDateStr
The user said that was incorrect.

USER'S CLARIFICATION:
"$clarificationTranscript"
""".trimIndent()

        return GeminiPrompt(
            systemInstruction = systemInstruction,
            userContent = userContent,
            generationConfig = buildGenerationConfig(temperature = 0.1, responseSchema = VOICE_RESPONSE_SCHEMA)
        )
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

// ── Unified HTTP client ──────────────────────────────────────────────

/**
 * Maps an HTTP response code from the Gemini API to a typed [GeminiError].
 * Lifted to file scope (and marked `internal`) so the response-code branches
 * are testable without going through a real HTTP call. 429/500/503 all route
 * to [GeminiError.Overloaded] because 5xx and rate-limit responses are
 * usually transient and worth retrying.
 */
internal fun mapResponseCodeToError(responseCode: Int, sanitized: String): GeminiError = when (responseCode) {
    400 -> GeminiError.BadResponse("Invalid request to Gemini API: $sanitized")
    401, 403 -> GeminiError.BadApiKey("Gemini API key or permission error: $sanitized")
    429, 503, 500 -> GeminiError.Overloaded(responseCode, "Gemini rate limit or unavailable ($responseCode): $sanitized")
    else -> GeminiError.Unknown("Gemini request failed ($responseCode): $sanitized")
}

private class HttpGeminiApiClient(
    private val gson: Gson
) : GeminiApiClient {

    override fun generateContent(
        apiKey: String,
        requestBody: JsonObject,
        config: GeminiRequestConfig
    ): String {
        val retryDelays = listOf(0L, 2000L, 4000L)
        var lastException: GeminiError? = null
        val callStart = System.currentTimeMillis()

        for (attempt in 0..2) {
            if (retryDelays[attempt] > 0) {
                Thread.sleep(retryDelays[attempt])
            }
            val attemptStart = System.currentTimeMillis()
            try {
                val result = doRequest(apiKey, requestBody, config)
                val elapsed = System.currentTimeMillis() - attemptStart
                Log.d(TAG, "Gemini request succeeded on attempt ${attempt + 1}/3 in ${elapsed}ms")
                return result
            } catch (e: GeminiError.BadApiKey) {
                Log.w(TAG, "Gemini request failed (BadApiKey, not retrying): ${e.message}")
                throw e
            } catch (e: GeminiError.BadResponse) {
                Log.w(TAG, "Gemini request failed (BadResponse, not retrying): ${e.message}")
                throw e
            } catch (e: GeminiError) {
                // Overloaded / NoNetwork / Unknown — retryable
                val elapsed = System.currentTimeMillis() - attemptStart
                lastException = e
                Log.w(TAG, "Gemini request attempt ${attempt + 1}/3 failed after ${elapsed}ms (retryable): ${e.message}")
                if (attempt == 2) break
            } catch (e: java.io.IOException) {
                // Network-layer failure that escaped doRequest's wrapping.
                val elapsed = System.currentTimeMillis() - attemptStart
                lastException = GeminiError.NoNetwork("Network failure: ${e.message}")
                Log.w(TAG, "Gemini request attempt ${attempt + 1}/3 failed after ${elapsed}ms (network): ${e.message}")
                if (attempt == 2) break
            } catch (e: Exception) {
                // Backstop: any other unexpected throwable (NPE, RuntimeException,
                // JsonIOException, etc.) is wrapped as GeminiError.Unknown and
                // treated as retryable so callers always see one consistent type.
                val elapsed = System.currentTimeMillis() - attemptStart
                lastException = GeminiError.Unknown("Unexpected error: ${e.message}")
                Log.w(TAG, "Gemini request attempt ${attempt + 1}/3 failed after ${elapsed}ms (unexpected): ${e.message}")
                if (attempt == 2) break
            }
        }
        val totalElapsed = System.currentTimeMillis() - callStart
        Log.e(TAG, "Gemini request failed after all retries (total ${totalElapsed}ms): ${lastException?.message}")
        throw lastException ?: GeminiError.Unknown("Gemini request failed after retries")
    }

    private fun doRequest(
        apiKey: String,
        requestBody: JsonObject,
        config: GeminiRequestConfig
    ): String = try {
        val endpoint = "$GEMINI_API_BASE/${config.model}:generateContent?key=$apiKey"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = config.connectTimeoutMs
            readTimeout = config.readTimeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }

        connection.useAndDisconnect {
            OutputStreamWriter(outputStream).use { writer ->
                writer.write(gson.toJson(requestBody))
            }

            val responseCode = responseCode
            val body = if (responseCode in 200..299) {
                inputStream.bufferedReader().use { it.readText() }
            } else {
                errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            }

            if (responseCode !in 200..299) {
                val errorMessage = runCatching {
                    JsonParser.parseString(body).asJsonObject
                        .getAsJsonObject("error")
                        ?.get("message")
                        ?.asString
                }.getOrNull().orEmpty().ifBlank { "Unknown error" }

                val sanitized = sanitizeErrorMessage(errorMessage, apiKey)
                throw mapResponseCodeToError(responseCode, sanitized)
            }

            body
        }
    } catch (e: java.net.UnknownHostException) {
        throw GeminiError.NoNetwork("No connection: ${e.message}")
    } catch (e: java.net.SocketTimeoutException) {
        throw GeminiError.NoNetwork("Connection timed out: ${e.message}")
    } catch (e: java.io.IOException) {
        throw GeminiError.NoNetwork("Network error: ${e.message}")
    }

    private fun sanitizeErrorMessage(message: String, apiKey: String): String {
        if (apiKey.isBlank()) return message
        return message.replace(apiKey, "***")
    }

    private inline fun <T> HttpURLConnection.useAndDisconnect(block: HttpURLConnection.() -> T): T {
        return try {
            block()
        } finally {
            disconnect()
        }
    }

    companion object {
        private const val TAG = "GeminiApiClient"
    }
}
