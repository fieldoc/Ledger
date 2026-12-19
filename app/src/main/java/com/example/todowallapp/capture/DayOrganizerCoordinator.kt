package com.example.todowallapp.capture

import android.util.Log
import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.ExistingTaskRef
import com.example.todowallapp.capture.repository.ClaudeCallSettings
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository
import com.example.todowallapp.capture.repository.ClaudeError
import com.example.todowallapp.capture.repository.ClaudePrompt
import com.example.todowallapp.capture.repository.DayPlanReply
import com.example.todowallapp.data.model.DayPlan
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.data.repository.CalendarRepository
import com.example.todowallapp.security.ClaudeKeyStore
import com.example.todowallapp.util.suspendRunCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.time.LocalDate
import java.time.LocalTime

private const val TAG = "DayOrganizerCoordinator"

// ---------------------------------------------------------------------------
// State machine
// ---------------------------------------------------------------------------

sealed class DayOrganizerState {
    object Idle : DayOrganizerState()
    data class Processing(val isAdjustment: Boolean = false) : DayOrganizerState()

    /**
     * Claude asked one clarifying question before planning. The answer goes in through
     * [DayOrganizerCoordinator.answerQuestion], or [DayOrganizerCoordinator.planWithoutAnswer]
     * plans on a best guess. [focusedIndex] is for encoder screens: one of the ROW_ constants.
     */
    data class AwaitingAnswer(
        val question: String,
        val focusedIndex: Int = ROW_ANSWER
    ) : DayOrganizerState() {
        companion object {
            /** Answer by voice. */
            const val ROW_ANSWER = 0
            /** Plan on a best guess, with no answer. */
            const val ROW_JUST_PLAN = 1
            const val ROW_CANCEL = 2
            const val ROW_COUNT = 3
        }
    }
    /**
     * The plan, with rows for the encoder: one per block, then Accept, Adjust and Cancel. Accept is
     * only there while the plan still adds something; with nothing left to add it is not offered.
     */
    data class PlanReady(
        val plan: DayPlan,
        val focusedIndex: Int = 0,
        val pendingRemoveIndex: Int? = null
    ) : DayOrganizerState() {
        val canAccept: Boolean get() = plan.blocks.any { !it.isExistingEvent }
        val rowsAfterBlocks: Int get() = if (canAccept) 3 else 2
        val rowCount: Int get() = plan.blocks.size + rowsAfterBlocks

        fun rowAt(index: Int): PlanReadyRow {
            val after = index - plan.blocks.size
            return when {
                after < 0 -> PlanReadyRow.BLOCK
                canAccept -> listOf(PlanReadyRow.ACCEPT, PlanReadyRow.ADJUST, PlanReadyRow.CANCEL).getOrElse(after) { PlanReadyRow.CANCEL }
                else -> listOf(PlanReadyRow.ADJUST, PlanReadyRow.CANCEL).getOrElse(after) { PlanReadyRow.CANCEL }
            }
        }
    }
    data class Confirming(val current: Int = 0, val total: Int = 0) : DayOrganizerState()

    /**
     * Some of the plan's events were written and some were not. Rows, for the encoder:
     * [PartialSuccess.ROW_RETRY] writes the failed blocks again and [PartialSuccess.ROW_DISMISS]
     * closes the card. [focusedIndex] is one of those.
     */
    data class PartialSuccess(
        val createdCount: Int,
        val failedBlocks: List<PlanBlock>,
        val focusedIndex: Int = ROW_RETRY
    ) : DayOrganizerState() {
        companion object {
            const val ROW_RETRY = 0
            const val ROW_DISMISS = 1
            const val ROW_COUNT = 2
        }
    }

    /**
     * A step failed. [message] is a plain sentence, never raw exception text. When [canRetry] is
     * true the card has a Retry row that repeats just the failed step ([retry] says which), so a
     * plan that already exists is never thrown away; [rows] lists the rows in order and
     * [focusedIndex] is the one the encoder is on.
     */
    data class Error(
        val message: String,
        val canRetry: Boolean,
        val retry: PlannerRetry = PlannerRetry.LISTEN_AGAIN,
        /** The blocks a failed "Retry failed" was writing, for [PlannerRetry.WRITE_FAILED_BLOCKS]. */
        val failedBlocks: List<PlanBlock> = emptyList(),
        val focusedIndex: Int = 0
    ) : DayOrganizerState() {
        val rows: List<PlannerErrorRow>
            get() = when {
                !canRetry -> listOf(PlannerErrorRow.DISMISS)
                retry == PlannerRetry.CALENDAR_READ ->
                    listOf(PlannerErrorRow.RETRY, PlannerErrorRow.PLAN_ANYWAY, PlannerErrorRow.DISMISS)
                else -> listOf(PlannerErrorRow.RETRY, PlannerErrorRow.DISMISS)
            }
    }
}

/** What Retry repeats on an error card. */
enum class PlannerRetry {
    /** The first plan request. */
    REQUEST,
    /** The request that carries the answer to Claude's question. */
    ANSWER,
    /** Writing the plan to the calendar: the plan is still held, so only the write is repeated. */
    WRITE_EVENTS,
    /** Writing again the blocks a Retry failed had left. */
    WRITE_FAILED_BLOCKS,
    /** Today's events could not be read. Retry reads them again; Plan anyway goes on without them. */
    CALENDAR_READ,
    /** Nothing to repeat; start again by voice. */
    LISTEN_AGAIN
}

/** The rows of a planner error card, in order. */
enum class PlannerErrorRow { RETRY, PLAN_ANYWAY, DISMISS }

/**
 * Thrown by a planner's events provider when the calendar could not be read. An empty list means
 * "nothing is on today"; this means "we do not know", and the planner must not pretend otherwise.
 */
/** Returned by a write while an earlier write is still going. The caller ignores it. */
class AlreadyWriting : Exception("The events are already being added")

class CalendarReadFailed(cause: Throwable? = null) : Exception("Couldn't read your calendar", cause)

/**
 * A plain sentence for a failed planner request. Raw exception text never reaches the screen:
 * it can be a class name or a line meant for a developer.
 */
internal fun plannerErrorMessage(error: Throwable): String = when (error) {
    is ClaudeError.Overloaded -> "Claude is busy. Try again in a minute."
    is ClaudeError.BadApiKey -> "The Claude key looks wrong. Check it in Settings."
    is ClaudeError.NoNetwork -> "Couldn't reach Claude. Check the connection and try again."
    is ClaudeError.BadResponse -> "Claude sent something the planner couldn't use. Try again."
    else -> "The planner ran into a problem. Try again."
}

// ---------------------------------------------------------------------------
// Coordinator
// ---------------------------------------------------------------------------

class DayOrganizerCoordinator(
    private val claudeCaptureRepository: ClaudeCaptureRepository,
    private val claudeKeyStore: ClaudeKeyStore,
    private val calendarRepository: CalendarRepository
) {
    private val _state = MutableStateFlow<DayOrganizerState>(DayOrganizerState.Idle)
    val state: StateFlow<DayOrganizerState> = _state.asStateFlow()

    /** One-shot error events for transient adjustment failures (UI shows toast, plan stays visible). */
    private val _adjustmentErrors = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val adjustmentErrors: SharedFlow<String> = _adjustmentErrors.asSharedFlow()

    var currentPlan: DayPlan? = null
        private set
    var lastTranscription: String? = null
        private set

    /** IDs of calendar events created during the last acceptPlan() — for potential rollback. */
    private var lastCreatedEventIds: MutableList<String> = mutableListOf()

    /** Multi-turn conversation for adjustments: (role, text) pairs, role "user" or "assistant". */
    private var conversationTurns: MutableList<Pair<String, String>> = mutableListOf()

    /** Cached system instruction and call settings from the initial plan request. */
    private var planSystemInstruction: String? = null
    private var planCallSettings: ClaudeCallSettings? = null

    /** The real tasks the plan was built from; a block's sourceTaskId must be one of these. */
    private var planKnownTasks: List<ExistingTaskRef> = emptyList()

    /**
     * True once Claude has asked its one question in this conversation. Every later reply is read
     * as a plan, whatever it says, so there is never a second question.
     */
    private var questionAsked = false

    /** The day being planned, kept for reading the replies after the first. */
    private var planTargetDate: LocalDate? = null

    /** Tracks the number of adjustment attempts for the current plan to prevent infinite loops. */
    private var adjustmentAttempts = 0

    /** The answer last sent to Claude, so Retry can send it again after a failed request. */
    private var lastAnswer: String? = null

    /** Set by [planAnyway]: the first request goes without today's events. */
    private var planWithoutCalendar = false

    /** The question on screen when an answer was sent, so Cancel while thinking can show it again. */
    private var lastQuestion: String? = null

    /** Blocks he removed by hand since the plan last came from Claude (see PlanRemovals.kt). */
    private val removedBlocks: MutableList<PlanBlock> = mutableListOf()

    /**
     * What Cancel does while Claude is thinking: puts the screen back where it was before the
     * request. Null for the first plan, where there is nothing earlier, so Cancel closes the planner.
     */
    private var returnFromProcessing: (() -> DayOrganizerState)? = null

    private var parseJob: Job? = null

    // Stored when generatePlan is called
    private var scope: CoroutineScope? = null
    private var listProvider: (() -> List<ExistingListRef>)? = null
    private var taskProvider: ((LocalDate) -> List<ExistingTaskRef>)? = null
    private var eventsProvider: (suspend (LocalDate) -> List<String>)? = null
    private var weatherProvider: (suspend (LocalDate) -> String?)? = null

    /** A day the caller fixed, so words in the request are not read for one (see [generatePlan]). */
    private var fixedTargetDate: LocalDate? = null
    private var selectedCalendarId: String = CalendarRepository.PRIMARY_CALENDAR_ID
    private var wakeHour: Int = 7
    private var sleepHour: Int = 23
    private var focusedListTitle: String? = null
    private var energyProfile: EnergyProfile = EnergyProfile.BALANCED
    private var purchaseContext: String? = null

    companion object {
        private const val CLAUDE_TIMEOUT_MS = 60_000L
        private const val MAX_ADJUSTMENT_ATTEMPTS = 10

        internal const val TIMED_OUT_MESSAGE = "Claude took too long. Try again."
        internal const val CALENDAR_UNREADABLE_MESSAGE = "Couldn't read your calendar"

        /** Stands in for the event list when the person chose to plan without the calendar. */
        internal const val CALENDAR_UNKNOWN_NOTE =
            "(The calendar could not be read, so the day's existing events are unknown. Plan without assuming the day is free, and say so in the warning.)"

        internal const val ADJUSTMENT_LIMIT_MESSAGE = "That is as many changes as one plan takes. Accept it, or cancel and start again."

        /** The answer "Just plan it" sends. */
        const val NO_PREFERENCE_ANSWER = "No preference, use your best guess."

        /** The user turn that carries the answer. Claude must plan now, not ask again. */
        internal fun answerTurnText(answer: String): String =
            "My answer: $answer\nPlan the day now. Do not ask another question."
    }

    // ---------------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------------

    fun generatePlan(
        transcription: String,
        scope: CoroutineScope,
        listProvider: () -> List<ExistingListRef>,
        taskProvider: (LocalDate) -> List<ExistingTaskRef>,
        eventsProvider: suspend (LocalDate) -> List<String>,
        selectedCalendarId: String = CalendarRepository.PRIMARY_CALENDAR_ID,
        weatherProvider: (suspend (LocalDate) -> String?)? = null,
        wakeHour: Int = 7,
        sleepHour: Int = 23,
        focusedListTitle: String? = null,
        energyProfile: EnergyProfile = EnergyProfile.BALANCED,
        purchaseContext: String? = null,
        targetDate: LocalDate? = null
    ) {
        if (_state.value !is DayOrganizerState.Idle) return
        this.scope = scope
        this.fixedTargetDate = targetDate
        planWithoutCalendar = false
        this.listProvider = listProvider
        this.taskProvider = taskProvider
        this.eventsProvider = eventsProvider
        this.selectedCalendarId = selectedCalendarId
        this.weatherProvider = weatherProvider
        this.wakeHour = wakeHour
        this.sleepHour = sleepHour
        this.focusedListTitle = focusedListTitle
        this.energyProfile = energyProfile
        this.purchaseContext = purchaseContext

        handleTranscription(transcription)
    }

    fun adjustPlan(adjustmentText: String) {
        val currentState = _state.value
        if (currentState !is DayOrganizerState.PlanReady) return
        handleAdjustmentTranscription(adjustmentText, currentState.plan)
    }

    /**
     * Sends the user's answer to Claude's question as the next turn of the same conversation and
     * plans. Does nothing unless the coordinator is waiting for an answer.
     */
    fun answerQuestion(answerText: String) {
        val currentState = _state.value
        if (currentState !is DayOrganizerState.AwaitingAnswer) return
        val trimmed = answerText.trim()
        if (trimmed.isEmpty()) {
            _adjustmentErrors.tryEmit("Couldn't hear the answer. Try again, or choose Just plan it.")
            return
        }
        handleAnswer(trimmed)
    }

    /** "Just plan it": answers the question with no preference, so Claude plans on its best guess. */
    fun planWithoutAnswer() = answerQuestion(NO_PREFERENCE_ANSWER)

    /**
     * Retry on an error card: repeats just the request that failed, from what is already held.
     * The write steps ([PlannerRetry.WRITE_EVENTS], [PlannerRetry.WRITE_FAILED_BLOCKS]) are repeated
     * by the caller, which owns the undo that follows a write.
     */
    fun retryFailedStep() {
        val failed = _state.value as? DayOrganizerState.Error ?: return
        if (!failed.canRetry) return
        when (failed.retry) {
            PlannerRetry.REQUEST, PlannerRetry.CALENDAR_READ -> lastTranscription?.let { handleTranscription(it) }
            PlannerRetry.ANSWER -> lastAnswer?.let { handleAnswer(it) }
            else -> Unit
        }
    }

    /**
     * "Plan anyway" on the calendar card: plans the day without reading the calendar. Claude is
     * told the calendar is unknown, so it does not take the day for empty.
     */
    fun planAnyway() {
        val failed = _state.value as? DayOrganizerState.Error ?: return
        if (failed.retry != PlannerRetry.CALENDAR_READ) return
        planWithoutCalendar = true
        lastTranscription?.let { handleTranscription(it) }
    }

    suspend fun acceptPlan(): Result<Int> {
        // A second click on Accept while the first is writing would write every event twice.
        if (_state.value is DayOrganizerState.Confirming) return Result.failure(AlreadyWriting())
        val plan = currentPlan ?: return Result.failure(IllegalStateException("No plan available"))
        val newBlocks = plan.blocks.filter { !it.isExistingEvent }
        _state.value = DayOrganizerState.Confirming(current = 0, total = newBlocks.size)

        lastCreatedEventIds.clear()

        val succeeded = mutableListOf<PlanBlock>()
        val failed = mutableListOf<PlanBlock>()

        for (block in newBlocks) {
            val result = calendarRepository.createEvent(
                title = block.title,
                startDateTime = block.startTime,
                endDateTime = block.endTime,
                calendarId = selectedCalendarId,
                description = buildEventDescription(block)
            )

            result
                .onSuccess { event ->
                    succeeded.add(block)
                    lastCreatedEventIds.add(event.id)
                }
                .onFailure { failed.add(block) }
            // Emit progress after each attempt
            _state.value = DayOrganizerState.Confirming(
                current = succeeded.size + failed.size,
                total = newBlocks.size
            )
        }

        return when {
            failed.isEmpty() -> {
                _state.value = DayOrganizerState.Idle
                Result.success(succeeded.size)
            }
            succeeded.isEmpty() -> {
                // The plan is still held, so Retry writes it again and nothing is thrown away.
                _state.value = DayOrganizerState.Error(
                    message = "Couldn't add the events to your calendar. Check the connection and try again.",
                    canRetry = true,
                    retry = PlannerRetry.WRITE_EVENTS
                )
                Result.failure(IllegalStateException("All event creations failed"))
            }
            else -> {
                _state.value = DayOrganizerState.PartialSuccess(
                    createdCount = succeeded.size,
                    failedBlocks = failed
                )
                Result.success(succeeded.size)
            }
        }
    }

    /** Retry creating only the blocks that failed in a previous acceptPlan() call. */
    suspend fun retryFailedBlocks(blocks: List<PlanBlock>): Result<Int> {
        if (_state.value is DayOrganizerState.Confirming) return Result.failure(AlreadyWriting())
        if (blocks.isEmpty()) return Result.success(0)
        _state.value = DayOrganizerState.Confirming(current = 0, total = blocks.size)

        val succeeded = mutableListOf<PlanBlock>()
        val stillFailed = mutableListOf<PlanBlock>()

        for (block in blocks) {
            val result = calendarRepository.createEvent(
                title = block.title,
                startDateTime = block.startTime,
                endDateTime = block.endTime,
                calendarId = selectedCalendarId,
                description = buildEventDescription(block)
            )
            result
                .onSuccess { event ->
                    succeeded.add(block)
                    lastCreatedEventIds.add(event.id)
                }
                .onFailure { stillFailed.add(block) }
            _state.value = DayOrganizerState.Confirming(
                current = succeeded.size + stillFailed.size,
                total = blocks.size
            )
        }

        return when {
            stillFailed.isEmpty() -> {
                _state.value = DayOrganizerState.Idle
                Result.success(succeeded.size)
            }
            succeeded.isEmpty() -> {
                _state.value = DayOrganizerState.Error(
                    message = "Those events still couldn't be added to your calendar. Check the connection and try again.",
                    canRetry = true,
                    retry = PlannerRetry.WRITE_FAILED_BLOCKS,
                    failedBlocks = stillFailed
                )
                Result.failure(IllegalStateException("All retried event creations failed"))
            }
            else -> {
                _state.value = DayOrganizerState.PartialSuccess(
                    createdCount = succeeded.size,
                    failedBlocks = stillFailed
                )
                Result.success(succeeded.size)
            }
        }
    }

    /** Returns the IDs of calendar events created during the last acceptPlan() call. */
    fun getLastCreatedEventIds(): List<String> = lastCreatedEventIds.toList()

    /** The calendar [acceptPlan] creates events in, so plan undo deletes from the same one. */
    fun getTargetCalendarId(): String = selectedCalendarId

    /**
     * Cancel on "Planning your day...". It stops the request (the connection is closed, so the wait
     * ends at once) and puts the screen back where it was: the plan, the question, or, for the
     * first plan, nothing. A reply that has not arrived is simply never used.
     * Returns false when Claude was not being waited on.
     */
    fun cancelProcessing(): Boolean {
        if (_state.value !is DayOrganizerState.Processing) return false
        parseJob?.cancel()
        parseJob = null
        val back = returnFromProcessing
        returnFromProcessing = null
        if (back == null) cancel() else _state.value = back()
        return true
    }

    fun cancel() {
        parseJob?.cancel()
        parseJob = null
        currentPlan = null
        lastTranscription = null
        conversationTurns.clear()
        questionAsked = false
        planTargetDate = null
        planSystemInstruction = null
        planCallSettings = null
        planKnownTasks = emptyList()
        adjustmentAttempts = 0
        lastAnswer = null
        lastQuestion = null
        planWithoutCalendar = false
        removedBlocks.clear()
        returnFromProcessing = null
        lastCreatedEventIds.clear()
        scope = null
        listProvider = null
        taskProvider = null
        eventsProvider = null
        weatherProvider = null
        fixedTargetDate = null
        focusedListTitle = null
        energyProfile = EnergyProfile.BALANCED
        wakeHour = 7
        sleepHour = 23
        _state.value = DayOrganizerState.Idle
    }

    fun setFocusedIndex(index: Int) {
        when (val s = _state.value) {
            is DayOrganizerState.PlanReady -> _state.value = s.copy(focusedIndex = index.coerceIn(0, s.rowCount - 1))
            is DayOrganizerState.AwaitingAnswer -> _state.value = s.copy(
                focusedIndex = index.coerceIn(0, DayOrganizerState.AwaitingAnswer.ROW_COUNT - 1)
            )
            is DayOrganizerState.PartialSuccess -> _state.value = s.copy(
                focusedIndex = index.coerceIn(0, DayOrganizerState.PartialSuccess.ROW_COUNT - 1)
            )
            is DayOrganizerState.Error -> _state.value = s.copy(
                focusedIndex = index.coerceIn(0, s.rows.size - 1)
            )
            else -> Unit
        }
    }

    fun setPendingRemove(index: Int?) {
        val s = _state.value
        if (s is DayOrganizerState.PlanReady) {
            _state.value = s.copy(pendingRemoveIndex = index)
        }
    }

    fun confirmRemoveBlock(index: Int) {
        val s = _state.value
        if (s !is DayOrganizerState.PlanReady) return
        if (index !in s.plan.blocks.indices) return
        val newBlocks = s.plan.blocks.toMutableList().also { it.removeAt(index) }
        val newPlan = s.plan.copy(blocks = newBlocks)
        currentPlan = newPlan
        removedBlocks.add(s.plan.blocks[index])
        val after = s.copy(plan = newPlan, pendingRemoveIndex = null)
        // Focus moves to the next block, else the one before, else Cancel. With nothing left to
        // add, Accept is no longer offered.
        _state.value = after.copy(
            focusedIndex = focusAfterRemoval(index, newBlocks.size, after.rowsAfterBlocks)
        )
    }

    // ---------------------------------------------------------------------------
    // Private helpers
    // ---------------------------------------------------------------------------

    private fun handleTranscription(rawText: String) {
        val trimmed = rawText.trim()
        if (trimmed.isBlank() || trimmed.length < 3) {
            _state.value = DayOrganizerState.Error(
                message = "Couldn't hear anything. Try speaking again.",
                canRetry = true
            )
            return
        }

        lastTranscription = trimmed
        adjustmentAttempts = 0  // new plan resets the adjustment counter
        questionAsked = false
        returnFromProcessing = null
        lastQuestion = null
        // The day is read from the words once, here, so a retry and every later turn of this
        // plan (answer, changes) keep it.
        val targetDate = fixedTargetDate ?: dayPlanTargetDate(trimmed, LocalDate.now())
        planTargetDate = targetDate
        _state.value = DayOrganizerState.Processing()

        parseJob = scope?.launch {
            // suspendRunCatching rethrows cancellation, so the timeout (itself a
            // CancellationException) and a user cancel both reach the outer catches.
            try {
                suspendRunCatching {
                    val apiKey = claudeKeyStore.getApiKey()
                    if (apiKey == null) {
                        if (_state.value is DayOrganizerState.Idle) return@launch
                        _state.value = DayOrganizerState.Error("There is no Claude key yet. Add one in Settings.", canRetry = false)
                        return@launch
                    }

                    val events = if (planWithoutCalendar) {
                        listOf(CALENDAR_UNKNOWN_NOTE)
                    } else {
                        try {
                            eventsProvider?.invoke(targetDate) ?: emptyList()
                        } catch (e: CalendarReadFailed) {
                            Log.w(TAG, "Calendar could not be read for the plan", e)
                            if (_state.value is DayOrganizerState.Idle) return@launch
                            _state.value = DayOrganizerState.Error(
                                message = CALENDAR_UNREADABLE_MESSAGE,
                                canRetry = true,
                                retry = PlannerRetry.CALENDAR_READ
                            )
                            return@launch
                        }
                    }
                    val tasks = taskProvider?.invoke(targetDate) ?: emptyList()
                    val weather = weatherProvider?.invoke(targetDate)

                    val prompt: ClaudePrompt = claudeCaptureRepository.buildDayPlanClaudePrompt(
                        rawTranscription = trimmed,
                        existingEvents = events,
                        existingTasks = tasks,
                        targetDate = targetDate,
                        currentTime = LocalTime.now(),
                        weatherForecast = weather,
                        wakeHour = wakeHour,
                        sleepHour = sleepHour,
                        focusedListTitle = focusedListTitle,
                        energyProfile = energyProfile,
                        purchaseContext = purchaseContext
                    )

                    // Cache system instruction & generation config for multi-turn adjustments
                    planSystemInstruction = prompt.systemInstruction
                    planCallSettings = prompt.settings
                    planKnownTasks = tasks

                    val responseJson = withContext(Dispatchers.IO) {
                        withTimeout(CLAUDE_TIMEOUT_MS) {
                            claudeCaptureRepository.callClaudeForDayPlan(apiKey, prompt)
                        }
                    }

                    if (_state.value is DayOrganizerState.Idle) return@launch

                    // Initialize conversation history for future adjustments
                    conversationTurns.clear()
                    conversationTurns.add("user" to prompt.userContent)
                    conversationTurns.add("assistant" to responseJson)

                    val reply = claudeCaptureRepository.parseDayPlanReply(
                        responseJson, targetDate, tasks, allowQuestion = !questionAsked
                    )
                    when (reply) {
                        is DayPlanReply.Question -> {
                            questionAsked = true
                            lastQuestion = reply.text
                            _state.value = DayOrganizerState.AwaitingAnswer(question = reply.text)
                        }
                        is DayPlanReply.Plan -> {
                            currentPlan = reply.plan
                            _state.value = DayOrganizerState.PlanReady(plan = reply.plan)
                        }
                    }
                }.onFailure { e ->
                    if (_state.value is DayOrganizerState.Idle) return@launch
                    _state.value = DayOrganizerState.Error(
                        message = plannerErrorMessage(e),
                        canRetry = e !is ClaudeError.BadApiKey,
                        retry = PlannerRetry.REQUEST
                    )
                }
            } catch (e: TimeoutCancellationException) {
                if (_state.value is DayOrganizerState.Idle) return@launch
                Log.w(TAG, "Day plan Claude call timed out after ${CLAUDE_TIMEOUT_MS}ms")
                _state.value = DayOrganizerState.Error(
                    message = TIMED_OUT_MESSAGE,
                    canRetry = true,
                    retry = PlannerRetry.REQUEST
                )
            }
        }
    }

    private fun handleAdjustmentTranscription(rawText: String, previousPlan: DayPlan) {
        val trimmed = rawText.trim()
        if (trimmed.isBlank() || trimmed.length < 3) {
            _adjustmentErrors.tryEmit("Couldn't hear the adjustment — speak clearly and try again.")
            _state.value = DayOrganizerState.PlanReady(plan = previousPlan)
            return
        }

        // The limit stops a plan being changed for ever. Reaching it leaves the plan on screen as
        // it is, with a message, so Accept is still there; it never discards the plan.
        if (adjustmentAttempts + 1 >= MAX_ADJUSTMENT_ATTEMPTS) {
            _adjustmentErrors.tryEmit(ADJUSTMENT_LIMIT_MESSAGE)
            _state.value = DayOrganizerState.PlanReady(plan = previousPlan)
            return
        }
        adjustmentAttempts++

        _state.value = DayOrganizerState.Processing(isAdjustment = true)

        // Append the user adjustment turn optimistically
        val userTurn = "user" to "Adjust the plan: $trimmed${removedBlocksNote(removedBlocks)}"
        conversationTurns.add(userTurn)
        returnFromProcessing = {
            if (conversationTurns.lastOrNull() == userTurn) conversationTurns.removeLastOrNull()
            adjustmentAttempts = (adjustmentAttempts - 1).coerceAtLeast(0)
            DayOrganizerState.PlanReady(plan = previousPlan)
        }

        parseJob = scope?.launch {
            try {
                suspendRunCatching {
                    val apiKey = claudeKeyStore.getApiKey()
                    if (apiKey == null) {
                        conversationTurns.removeLastOrNull()
                        if (_state.value is DayOrganizerState.Idle) return@launch
                        _state.value = DayOrganizerState.Error("There is no Claude key yet. Add one in Settings.", canRetry = false)
                        return@launch
                    }

                    val sysInstruction = planSystemInstruction
                        ?: error("Missing system instruction from initial plan request.")

                    val responseJson = withContext(Dispatchers.IO) {
                        withTimeout(CLAUDE_TIMEOUT_MS) {
                            claudeCaptureRepository.callClaudeForDayPlanMultiTurn(
                                apiKey = apiKey,
                                systemInstruction = sysInstruction,
                                turns = conversationTurns.toList(),
                                settings = planCallSettings
                            )
                        }
                    }

                    if (_state.value is DayOrganizerState.Idle) return@launch

                    // Store model response for future turns
                    conversationTurns.add("assistant" to responseJson)

                    val parsed = claudeCaptureRepository.parseDayPlanResponse(responseJson, previousPlan.targetDate, planKnownTasks)
                    // Claude was told what he removed; anything that still comes back is dropped.
                    val updatedPlan = parsed.copy(blocks = dropRemovedBlocks(parsed.blocks, removedBlocks))
                    removedBlocks.clear()
                    currentPlan = updatedPlan
                    _state.value = DayOrganizerState.PlanReady(plan = updatedPlan)
                }.onFailure { e ->
                    // Remove the failed user turn so conversation stays consistent
                    if (conversationTurns.lastOrNull() == userTurn) {
                        conversationTurns.removeLastOrNull()
                    }
                    // A failed change does not use up the allowance.
                    adjustmentAttempts = (adjustmentAttempts - 1).coerceAtLeast(0)
                    if (_state.value is DayOrganizerState.Idle) return@launch
                    Log.w(TAG, "Adjustment failed", e)
                    _adjustmentErrors.tryEmit("Couldn't change the plan. ${plannerErrorMessage(e)}")
                    _state.value = DayOrganizerState.PlanReady(plan = previousPlan)
                }
            } catch (e: TimeoutCancellationException) {
                if (conversationTurns.lastOrNull() == userTurn) conversationTurns.removeLastOrNull()
                adjustmentAttempts = (adjustmentAttempts - 1).coerceAtLeast(0)
                if (_state.value is DayOrganizerState.Idle) return@launch
                Log.w(TAG, "Adjustment Claude call timed out after ${CLAUDE_TIMEOUT_MS}ms")
                _adjustmentErrors.tryEmit("Couldn't change the plan. $TIMED_OUT_MESSAGE")
                _state.value = DayOrganizerState.PlanReady(plan = previousPlan)
            }
        }
    }

    /**
     * The answer turn. Any question in this reply is ignored (one question per plan), and a reply
     * with no blocks is a retryable error rather than an empty plan.
     */
    private fun handleAnswer(answer: String) {
        lastAnswer = answer
        _state.value = DayOrganizerState.Processing()
        val userTurn = "user" to answerTurnText(answer)
        conversationTurns.add(userTurn)
        val question = lastQuestion
        returnFromProcessing = if (question == null) null else {
            {
                if (conversationTurns.lastOrNull() == userTurn) conversationTurns.removeLastOrNull()
                DayOrganizerState.AwaitingAnswer(question = question)
            }
        }

        parseJob = scope?.launch {
            try {
                suspendRunCatching {
                    val apiKey = claudeKeyStore.getApiKey()
                    if (apiKey == null) {
                        conversationTurns.removeLastOrNull()
                        if (_state.value is DayOrganizerState.Idle) return@launch
                        _state.value = DayOrganizerState.Error("There is no Claude key yet. Add one in Settings.", canRetry = false)
                        return@launch
                    }
                    val sysInstruction = planSystemInstruction
                        ?: error("Missing system instruction from initial plan request.")

                    val responseJson = withContext(Dispatchers.IO) {
                        withTimeout(CLAUDE_TIMEOUT_MS) {
                            claudeCaptureRepository.callClaudeForDayPlanMultiTurn(
                                apiKey = apiKey,
                                systemInstruction = sysInstruction,
                                turns = conversationTurns.toList(),
                                settings = planCallSettings
                            )
                        }
                    }

                    if (_state.value is DayOrganizerState.Idle) return@launch
                    conversationTurns.add("assistant" to responseJson)

                    // allowQuestion = false: a second question is read as a plan, never shown.
                    val plan = claudeCaptureRepository.parseDayPlanResponse(
                        responseJson,
                        planTargetDate ?: LocalDate.now(),
                        planKnownTasks
                    )
                    if (plan.blocks.isEmpty()) {
                        // Take this exchange back out, so Retry sends the answer afresh.
                        conversationTurns.removeLastOrNull()
                        if (conversationTurns.lastOrNull() == userTurn) conversationTurns.removeLastOrNull()
                        _state.value = DayOrganizerState.Error(
                            message = "Claude didn't send a plan. Try again.",
                            canRetry = true,
                            retry = PlannerRetry.ANSWER
                        )
                        return@launch
                    }
                    currentPlan = plan
                    _state.value = DayOrganizerState.PlanReady(plan = plan)
                }.onFailure { e ->
                    if (conversationTurns.lastOrNull() == userTurn) conversationTurns.removeLastOrNull()
                    if (_state.value is DayOrganizerState.Idle) return@launch
                    _state.value = DayOrganizerState.Error(
                        message = plannerErrorMessage(e),
                        canRetry = e !is ClaudeError.BadApiKey,
                        retry = PlannerRetry.ANSWER
                    )
                }
            } catch (e: TimeoutCancellationException) {
                if (conversationTurns.lastOrNull() == userTurn) conversationTurns.removeLastOrNull()
                if (_state.value is DayOrganizerState.Idle) return@launch
                Log.w(TAG, "Answer turn Claude call timed out after ${CLAUDE_TIMEOUT_MS}ms")
                _state.value = DayOrganizerState.Error(
                    message = TIMED_OUT_MESSAGE,
                    canRetry = true,
                    retry = PlannerRetry.ANSWER
                )
            }
        }
    }

    private fun buildEventDescription(block: PlanBlock): String {
        val parts = mutableListOf("[Day Organizer] ${block.category.name}")
        block.notes?.let { parts.add("Notes: $it") }
        block.sourceTaskId?.let { id ->
            parts.add("[todowallapp:task:$id]")
        }
        return parts.joinToString("\n")
    }
}
