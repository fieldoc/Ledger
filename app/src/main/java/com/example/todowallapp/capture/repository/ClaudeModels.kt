package com.example.todowallapp.capture.repository

import com.example.todowallapp.capture.PurchaseCapture
import com.example.todowallapp.data.model.DayPlan
import com.example.todowallapp.data.model.PurchaseCount
import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.data.model.TaskPriority
import com.google.gson.JsonObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// ── Model ids and API constants ─────────────────────────────────────────────
// Change a model here and nowhere else. If voice parsing starts failing with a 404 or 400,
// check these ids against the current Anthropic model list first.

/** Every call goes to this model: voice, photo capture, day plans and the web lookup. */
internal const val CLAUDE_MODEL_PRIMARY = "claude-haiku-5-5"

/**
 * Used only when [CLAUDE_MODEL_PRIMARY] stays overloaded after its own retries (voice paths).
 * Sonnet 5.5 rejects `thinking: disabled`, so calls to it send [ClaudeThinking.BETWEEN_TOOLS].
 */
internal const val CLAUDE_MODEL_FALLBACK = "claude-sonnet-5-5"

internal const val CLAUDE_API_ENDPOINT = "https://api.anthropic.com/v1/messages"

/** This version rejects `temperature`, `top_p` and `top_k` with a 400, so none are ever sent. */
internal const val CLAUDE_API_VERSION = "2026-10-21"

/** Claude's server-side web search tool, run by Anthropic, not by this app. */
internal const val CLAUDE_WEB_SEARCH_TOOL_TYPE = "web_search_20260318"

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
    val sharedParentName: String? = null,
    /**
     * The clock time the user said, if any. An item with a time is an appointment: it is
     * saved as a calendar event when the calendar can be written, and otherwise as a task
     * with the time on the end of its title.
     */
    val startTime: LocalTime? = null,
    /**
     * A new list Claude thinks this item belongs in with others from the same capture (a trip,
     * an event, a project). Only a hint: [decideNewListOffer] decides whether it is offered,
     * and after that only the items of the offered group keep it, set to the offer's name.
     */
    val suggestedListName: String? = null,
    /**
     * Set when the words were a purchase ("buy brake pads"), found by plain code with no Claude
     * call (see `detectPurchase`). While its switch is on the item goes to the Purchases list,
     * unsorted; switched off, or with another list picked, it is saved as an ordinary task.
     * Null for everything Claude parses.
     */
    val purchase: PurchaseCapture? = null
) {
    /** The spoken time as "4 pm" or "4:30 pm", or null when none was given. */
    fun timeLabel(): String? = startTime?.let { time ->
        val pattern = if (time.minute == 0) "h a" else "h:mm a"
        time.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)).lowercase(Locale.ENGLISH)
    }

    /** The title for a plain task, which has no time field: the time goes on the end. */
    fun titleWithTime(): String = timeLabel()?.let { "$title $it" } ?: title
}

data class ParsedVoiceResponse(
    val intent: VoiceIntent,
    val tasks: List<ParsedVoiceTaskItem>,
    val clarification: String?,
    val rawTranscript: String,
    /** The one new list offered on the draft card, if any. See [decideNewListOffer]. */
    val newListOffer: NewListOffer? = null
)

/**
 * "New list: Camping trip" on the draft card. The tasks it covers are the ones whose
 * `suggestedListName` equals [name]. [enabled] starts on; turning it off saves those tasks
 * as they would have been saved with no offer.
 */
data class NewListOffer(val name: String, val enabled: Boolean = true)

data class ExistingTaskRef(
    val id: String,
    val title: String,
    val listId: String,
    val listTitle: String? = null,
    val dueDate: LocalDate? = null,
    val priority: TaskPriority = TaskPriority.NORMAL,
    val preferredTime: String? = null,
    val recurrenceInfo: String? = null,
    /** Set for a subtask: the id and title of the task it sits under. */
    val parentId: String? = null,
    val parentTitle: String? = null,
    /** Open purchases this task waits on (day planner only); null when none. */
    val waitingOn: PurchaseCount? = null
)

/** How much Claude thinks before it answers. */
enum class ClaudeThinking {
    /** No thinking: fast, for voice and photo parsing. Haiku 5.5 only; Sonnet 5.5 rejects it. */
    DISABLED,

    /** Claude decides how much to think: day plans. */
    ADAPTIVE,

    /** What Sonnet 5.5 uses in place of DISABLED. Takes no other field. */
    BETWEEN_TOOLS
}

/**
 * Per-call settings that travel with a prompt: output schema, thinking, token cap and effort.
 * The day organizer keeps the settings from the first plan so later adjustments reuse them.
 */
data class ClaudeCallSettings(
    val thinking: ClaudeThinking,
    val maxTokens: Int,
    /** JSON Schema Claude must answer in. Null for plain-text answers (the web lookup). */
    val outputSchema: JsonObject? = null,
    val effort: String = "low",
    /**
     * Sends top-level automatic prompt caching (`cache_control: {type: "ephemeral"}`, 5-minute
     * TTL). Only the day plan conversation sets it: its answer and adjustment turns follow within
     * minutes and read the cached prefix. Voice and photo calls are too far apart to repay a write.
     */
    val promptCaching: Boolean = false
)

/**
 * Configuration for a Claude API request: model and timeouts.
 */
data class ClaudeRequestConfig(
    val model: String = CLAUDE_MODEL_PRIMARY,
    val connectTimeoutMs: Int = 20_000,
    val readTimeoutMs: Int = 35_000
)

/** A structured prompt: system text, the user message, and the settings to send it with. */
data class ClaudePrompt(
    val systemInstruction: String,
    val userContent: String,
    val settings: ClaudeCallSettings
)

/**
 * Sends one request to the Claude Messages endpoint and returns the raw
 * response body. Suspends so that retry waits can be cancelled. Failures are
 * thrown as [ClaudeError].
 */
interface ClaudeApiClient {
    suspend fun sendMessage(
        apiKey: String,
        requestBody: JsonObject,
        config: ClaudeRequestConfig = ClaudeRequestConfig()
    ): String
}

/** A day plan reply: either the plan, or the one clarifying question Claude asks first. */
sealed class DayPlanReply {
    data class Question(val text: String) : DayPlanReply()
    data class Plan(val plan: DayPlan) : DayPlanReply()
}
