package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.ExistingTaskRef
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository
import com.example.todowallapp.capture.repository.ClaudeError
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.security.ClaudeKeyStore
import com.example.todowallapp.voice.VoiceCaptureManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalTime

/**
 * How many open tasks are sent to Claude with a voice command. A task left out can never be
 * completed, deleted or moved by voice, so this is set well above a normal backlog; at a few
 * words a title it stays a small part of the prompt.
 */
const val MAX_VOICE_TASK_REFS = 150

/**
 * Holds context from a failed RESCHEDULE parse so the next transcription can
 * be sent to Claude with conversational history.
 */
data class RescheduleRetryContext(
    val originalTranscript: String,
    val targetTaskTitle: String,
    val targetTaskId: String,
    val firstParsedDate: LocalDate?
)

/**
 * Shared coordinator that handles voice transcription → Claude AI parsing → preview.
 *
 * Both TaskWallViewModel and PhoneCaptureViewModel delegate their voice-parsing
 * pipeline to this class. Uses the V2 prompt with multi-task extraction,
 * intent classification, duplicate detection, and temporal reasoning.
 */
class VoiceParsingCoordinator(
    private val voiceCaptureManager: VoiceCaptureManager,
    private val claudeCaptureRepository: ClaudeCaptureRepository,
    private val claudeKeyStore: ClaudeKeyStore,
    /** True on the phone, where "check the wall is online" would be the wrong thing to say. */
    private val onPhone: Boolean = false
) {
    var lastResponse: ParsedVoiceResponse? = null
        private set

    private var parseJob: Job? = null

    // Stashed transcript so retryLastParse() can re-run parsing on the same text.
    // Set in handleRawTranscription, cleared on successful parse / clearMetadata.
    private var lastTranscript: String? = null

    // Non-null when the user tapped Retry on a low-confidence RESCHEDULE preview
    private var rescheduleRetryContext: RescheduleRetryContext? = null

    // Stashed configure() closures so retryLastParse can re-invoke handleRawTranscription
    // without the caller needing to repass them.
    private var captureScope: CoroutineScope? = null
    private var captureListProvider: (() -> List<ExistingListRef>)? = null
    private var captureTaskProvider: (() -> List<ExistingTaskRef>)? = null
    private var captureListIdValidator: ((String?) -> String?)? = null

    // Day planning context providers (set by ViewModel)
    var calendarEventsProvider: (suspend () -> List<String>)? = null
    var weatherSummaryProvider: (suspend () -> String?)? = null
    var wakeHour: Int = 7
    var sleepHour: Int = 23


    fun configureDayPlanningContext(
        calendarEventsProvider: suspend () -> List<String>,
        weatherSummaryProvider: (suspend () -> String?)? = null,
        wakeHour: Int = 7,
        sleepHour: Int = 23
    ) {
        this.calendarEventsProvider = calendarEventsProvider
        this.weatherSummaryProvider = weatherSummaryProvider
        this.wakeHour = wakeHour
        this.sleepHour = sleepHour
    }

    /** Called by ViewModel when user taps Retry on the reschedule preview card. */
    fun armRescheduleRetry(context: RescheduleRetryContext) {
        rescheduleRetryContext = context
    }

    /**
     * Wire up the [VoiceCaptureManager.rawResultCallback] to run AI parsing.
     *
     * @param scope          CoroutineScope (typically viewModelScope) for launching parse work.
     * @param listProvider   Returns the current list of [ExistingListRef] for Claude context.
     * @param taskProvider   Returns the current list of [ExistingTaskRef] for hierarchy/duplicate context.
     * @param listIdValidator Validates that a candidate list ID actually exists. Returns the ID
     *                        if valid, null otherwise.
     */
    fun configure(
        scope: CoroutineScope,
        listProvider: () -> List<ExistingListRef>,
        taskProvider: () -> List<ExistingTaskRef> = { emptyList() },
        listIdValidator: (String?) -> String?
    ) {
        captureScope = scope
        captureListProvider = listProvider
        captureTaskProvider = taskProvider
        captureListIdValidator = listIdValidator
        voiceCaptureManager.rawResultCallback = { rawText ->
            handleRawTranscription(
                rawText = rawText,
                scope = scope,
                listProvider = listProvider,
                taskProvider = taskProvider,
                listIdValidator = listIdValidator
            )
        }
    }

    /**
     * Re-run parsing on the most recently stashed transcript. No-op if no transcript
     * is stashed (i.e. there has been no retryable parse failure since the last
     * successful parse or clearMetadata()).
     */
    fun retryLastParse() {
        val scope = captureScope ?: return
        val listProvider = captureListProvider ?: return
        val taskProvider = captureTaskProvider ?: { emptyList() }
        val listIdValidator = captureListIdValidator ?: return
        val text = lastTranscript ?: return
        // Show Processing at once: the error card used to sit unchanged for the whole call,
        // which looked like a dead button and invited a Dismiss that then let a draft appear.
        voiceCaptureManager.setProcessing()
        handleRawTranscription(
            rawText = text,
            scope = scope,
            listProvider = listProvider,
            taskProvider = taskProvider,
            listIdValidator = listIdValidator
        )
    }

    private fun handleRawTranscription(
        rawText: String,
        scope: CoroutineScope,
        listProvider: () -> List<ExistingListRef>,
        taskProvider: () -> List<ExistingTaskRef>,
        listIdValidator: (String?) -> String?
    ) {
        val normalizedText = rawText.trim()
        if (normalizedText.isEmpty()) {
            // Empty input is not retryable — there's no transcript to re-parse.
            // Clear any previously-stashed transcript so the invariant
            // "lastTranscript != null  <=>  a retryable parse failed" holds.
            lastTranscript = null
            voiceCaptureManager.setError("Didn't catch that")
            return
        }

        // Words that start with "buy", "pick up" or "order" are a purchase. The draft is made
        // here in plain code, with no API key check and no Claude call, so it works offline.
        // A reschedule retry is waiting for its own answer, so it never takes this path.
        val purchase = if (rescheduleRetryContext == null) detectPurchase(normalizedText) else null
        if (purchase != null) {
            parseJob?.cancel()
            // A draft is not a retryable failure: nothing stays stashed for retryLastParse().
            lastTranscript = null
            val draft = buildPurchaseDraft(purchase, listProvider(), normalizedText)
            lastResponse = draft
            voiceCaptureManager.showPreview(draft)
            return
        }

        lastTranscript = normalizedText

        parseJob?.cancel()
        parseJob = scope.launch {
            val existingLists = listProvider()
            val existingTasks = taskProvider()

            val apiKey = claudeKeyStore.getApiKey()
            if (apiKey == null) {
                clearMetadata()
                // Preserve the invariant: lastTranscript is only set across a
                // retryable parse failure. Adding a fallback Preview is not retryable.
                lastTranscript = null
                voiceCaptureManager.showPreviewFallback(
                    normalizedText,
                    clarification = "No Claude API key \u2014 add one in Settings for smart parsing"
                )
                return@launch
            }

            val retryCtx = rescheduleRetryContext
            if (retryCtx != null) rescheduleRetryContext = null  // consume immediately — one retry only
            // The Claude call blocks a background thread and cannot be interrupted, and with
            // its retries and the fallback model it can run for minutes. The wall has no way
            // to cancel Processing, so the parse runs on the side and is given up on after
            // PARSE_TIMEOUT_MS. The transcript stays stashed, so Retry needs no re-recording.
            val parseCall = scope.async {
              if (retryCtx != null) {
                claudeCaptureRepository.parseRescheduleRetry(
                    apiKey = apiKey,
                    originalTranscript = retryCtx.originalTranscript,
                    targetTaskTitle = retryCtx.targetTaskTitle,
                    firstParsedDate = retryCtx.firstParsedDate,
                    clarificationTranscript = normalizedText,
                    existingLists = existingLists,
                    existingTasks = existingTasks,
                    todayDate = LocalDate.now()
                ).map { response ->
                    // Re-inject the known targetTaskId into parentTaskId,
                    // since the retry prompt can't re-look it up.
                    response.copy(
                        tasks = response.tasks.map { task ->
                            task.copy(parentTaskId = retryCtx.targetTaskId)
                        }
                    )
                }
            } else {
                val calEvents = calendarEventsProvider?.invoke() ?: emptyList()
                val weather = weatherSummaryProvider?.invoke()
                claudeCaptureRepository.parseVoiceInputV2(
                    apiKey = apiKey,
                    rawText = normalizedText,
                    existingLists = existingLists,
                    existingTasks = existingTasks,
                    todayDate = LocalDate.now(),
                    currentTime = LocalTime.now(),
                    calendarEvents = calEvents,
                    weatherSummary = weather,
                    wakeHour = wakeHour,
                    sleepHour = sleepHour
                )
              }
            }
            val parseResult = try {
                withTimeoutOrNull(PARSE_TIMEOUT_MS) { parseCall.await() }
            } finally {
                parseCall.cancel()
            }
            if (parseResult == null) {
                clearMetadata()
                voiceCaptureManager.setRetryableError("That took too long — try again")
                return@launch
            }

            parseResult.fold(
                onSuccess = { response ->
                    // Successful parse — drop the stashed transcript so a later
                    // retryLastParse() call is a no-op.
                    lastTranscript = null
                    // Validate list IDs through the validator, then decide whether the draft
                    // offers a suggested new list (fixed rules, the same on wall and phone).
                    val validatedResponse = decideNewListOffer(
                        response.copy(
                            tasks = response.tasks.map { task ->
                                task.copy(
                                    targetListId = listIdValidator(task.targetListId)
                                )
                            }
                        ),
                        existingLists
                    )
                    lastResponse = validatedResponse
                    voiceCaptureManager.showPreview(validatedResponse)
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    clearMetadata()
                    voiceCaptureManager.setRetryableError(errorToMessage(error, onPhone))
                }
            )
        }
    }

    /** Cancel any in-flight parse and reset stored response. */
    fun clearMetadata() {
        lastResponse = null
        rescheduleRetryContext = null
        // lastTranscript intentionally NOT cleared here — it has a different
        // lifecycle (held across parse failures so retryLastParse can run).
        // It's cleared on success, on empty-input guard, and on destroy.
    }

    /** Cancel in-flight work. Call from ViewModel.onCleared(). */
    fun cancelParse() {
        parseJob?.cancel()
        rescheduleRetryContext = null
    }

    /** Full teardown: cancel work + clear metadata. */
    fun destroy() {
        cancelParse()
        clearMetadata()
        lastTranscript = null
    }

    internal companion object {
        /** Longest the overlay stays on Processing for one parse before offering Retry. */
        const val PARSE_TIMEOUT_MS = 60_000L

        /**
         * Maps a failed Claude parse to the retryable-error text shown on the voice overlay.
         * Lives in the companion so tests can call it without building a coordinator.
         */
        fun errorToMessage(error: Throwable, onPhone: Boolean = false): String = when (error) {
            is ClaudeError.Overloaded ->
                "Claude's busy — try again in a minute"
            is ClaudeError.BadApiKey ->
                "Claude API key looks wrong — check Settings"
            is ClaudeError.NoNetwork ->
                if (onPhone) "No connection — check your connection" else "No connection — check the wall is online"
            is ClaudeError.BadResponse ->
                "Claude sent something unexpected — try again"
            else ->
                "Couldn't reach Claude — try again"
        }
    }
}
