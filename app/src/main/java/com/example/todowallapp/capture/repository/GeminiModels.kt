package com.example.todowallapp.capture.repository

import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.data.model.TaskPriority
import com.google.gson.JsonObject
import java.time.LocalDate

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

/**
 * Sends one request to the Gemini `generateContent` endpoint and returns the raw
 * response body. Suspends so that retry waits can be cancelled. Failures are
 * thrown as [GeminiError].
 */
interface GeminiApiClient {
    suspend fun generateContent(
        apiKey: String,
        requestBody: JsonObject,
        config: GeminiRequestConfig = GeminiRequestConfig()
    ): String
}
