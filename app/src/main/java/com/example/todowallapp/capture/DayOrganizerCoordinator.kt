package com.example.todowallapp.capture

import android.util.Log
import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.ExistingTaskRef
import com.example.todowallapp.capture.repository.ClaudeCallSettings
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository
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
    data class PlanReady(
        val plan: DayPlan,
        val focusedIndex: Int = 0,
        val pendingRemoveIndex: Int? = null
    ) : DayOrganizerState()
    data class Confirming(val current: Int = 0, val total: Int = 0) : DayOrganizerState()
    data class PartialSuccess(val createdCount: Int, val failedBlocks: List<PlanBlock>) : DayOrganizerState()
    data class Error(val message: String, val canRetry: Boolean) : DayOrganizerState()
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

    private var parseJob: Job? = null

    // Stored when generatePlan is called
    private var scope: CoroutineScope? = null
    private var listProvider: (() -> List<ExistingListRef>)? = null
    private var taskProvider: (() -> List<ExistingTaskRef>)? = null
    private var eventsProvider: (suspend () -> List<String>)? = null
    private var weatherProvider: (suspend () -> String?)? = null
    private var groundingContextProvider: (suspend () -> String?)? = null
    private var selectedCalendarId: String = CalendarRepository.PRIMARY_CALENDAR_ID
    private var wakeHour: Int = 7
    private var sleepHour: Int = 23
    private var focusedListTitle: String? = null
    private var energyProfile: EnergyProfile = EnergyProfile.BALANCED

    companion object {
        private const val CLAUDE_TIMEOUT_MS = 60_000L
        private const val MAX_ADJUSTMENT_ATTEMPTS = 10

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
        taskProvider: () -> List<ExistingTaskRef>,
        eventsProvider: suspend () -> List<String>,
        selectedCalendarId: String = CalendarRepository.PRIMARY_CALENDAR_ID,
        weatherProvider: (suspend () -> String?)? = null,
        wakeHour: Int = 7,
        sleepHour: Int = 23,
        focusedListTitle: String? = null,
        groundingContextProvider: (suspend () -> String?)? = null,
        energyProfile: EnergyProfile = EnergyProfile.BALANCED
    ) {
        if (_state.value !is DayOrganizerState.Idle) return
        this.scope = scope
        this.listProvider = listProvider
        this.taskProvider = taskProvider
        this.eventsProvider = eventsProvider
        this.selectedCalendarId = selectedCalendarId
        this.weatherProvider = weatherProvider
        this.groundingContextProvider = groundingContextProvider
        this.wakeHour = wakeHour
        this.sleepHour = sleepHour
        this.focusedListTitle = focusedListTitle
        this.energyProfile = energyProfile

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

    suspend fun acceptPlan(): Result<Int> {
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
                _state.value = DayOrganizerState.Error(
                    message = "Failed to create any events (${failed.size} error(s)).",
                    canRetry = true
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
                    message = "Retry failed — ${stillFailed.size} event(s) still couldn't be created.",
                    canRetry = true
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
        lastCreatedEventIds.clear()
        scope = null
        listProvider = null
        taskProvider = null
        eventsProvider = null
        weatherProvider = null
        groundingContextProvider = null
        focusedListTitle = null
        energyProfile = EnergyProfile.BALANCED
        wakeHour = 7
        sleepHour = 23
        _state.value = DayOrganizerState.Idle
    }

    fun setFocusedIndex(index: Int) {
        when (val s = _state.value) {
            is DayOrganizerState.PlanReady -> _state.value = s.copy(focusedIndex = index)
            is DayOrganizerState.AwaitingAnswer -> _state.value = s.copy(
                focusedIndex = index.coerceIn(0, DayOrganizerState.AwaitingAnswer.ROW_COUNT - 1)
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
        // If the removed block was at or past the end, clamp focus to last block
        val newFocusIndex = if (s.focusedIndex >= newBlocks.size) newBlocks.size.coerceAtLeast(0) else s.focusedIndex
        _state.value = s.copy(
            plan = newPlan,
            focusedIndex = newFocusIndex,
            pendingRemoveIndex = null
        )
    }

    // ---------------------------------------------------------------------------
    // Private helpers
    // ---------------------------------------------------------------------------

    private fun handleTranscription(rawText: String) {
        val trimmed = rawText.trim()
        if (trimmed.isBlank() || trimmed.length < 3) {
            _state.value = DayOrganizerState.Error(
                message = "Couldn't hear anything — try speaking more clearly.",
                canRetry = true
            )
            return
        }

        lastTranscription = trimmed
        adjustmentAttempts = 0  // new plan resets the adjustment counter
        questionAsked = false
        _state.value = DayOrganizerState.Processing()

        parseJob = scope?.launch {
            // suspendRunCatching rethrows cancellation, so the timeout (itself a
            // CancellationException) and a user cancel both reach the outer catches.
            try {
                suspendRunCatching {
                    val apiKey = claudeKeyStore.getApiKey()
                    if (apiKey == null) {
                        if (_state.value is DayOrganizerState.Idle) return@launch
                        _state.value = DayOrganizerState.Error("Claude API key not configured.", canRetry = false)
                        return@launch
                    }

                    val events = eventsProvider?.invoke() ?: emptyList()
                    val tasks = taskProvider?.invoke() ?: emptyList()
                    val weather = weatherProvider?.invoke()
                    val grounding = groundingContextProvider?.invoke()
                    val targetDate = LocalDate.now()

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
                        groundingContext = grounding,
                        energyProfile = energyProfile
                    )

                    // Cache system instruction & generation config for multi-turn adjustments
                    planSystemInstruction = prompt.systemInstruction
                    planCallSettings = prompt.settings
                    planKnownTasks = tasks
                    planTargetDate = targetDate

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
                        message = e.message ?: "Planning failed. Try again.",
                        canRetry = true
                    )
                }
            } catch (e: TimeoutCancellationException) {
                if (_state.value is DayOrganizerState.Idle) return@launch
                Log.w(TAG, "Day plan Claude call timed out after ${CLAUDE_TIMEOUT_MS}ms")
                _state.value = DayOrganizerState.Error(
                    message = "Request timed out. Try again.",
                    canRetry = true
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

        adjustmentAttempts++
        if (adjustmentAttempts >= MAX_ADJUSTMENT_ATTEMPTS) {
            _state.value = DayOrganizerState.Error(
                message = "Too many adjustments. Please accept or cancel the plan.",
                canRetry = false
            )
            return
        }

        _state.value = DayOrganizerState.Processing(isAdjustment = true)

        // Append the user adjustment turn optimistically
        val userTurn = "user" to "Adjust the plan: $trimmed"
        conversationTurns.add(userTurn)

        parseJob = scope?.launch {
            try {
                suspendRunCatching {
                    val apiKey = claudeKeyStore.getApiKey()
                    if (apiKey == null) {
                        conversationTurns.removeLastOrNull()
                        if (_state.value is DayOrganizerState.Idle) return@launch
                        _state.value = DayOrganizerState.Error("Claude API key not configured.", canRetry = false)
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

                    val updatedPlan = claudeCaptureRepository.parseDayPlanResponse(responseJson, previousPlan.targetDate, planKnownTasks)
                    currentPlan = updatedPlan
                    _state.value = DayOrganizerState.PlanReady(plan = updatedPlan)
                }.onFailure { e ->
                    // Remove the failed user turn so conversation stays consistent
                    if (conversationTurns.lastOrNull() == userTurn) {
                        conversationTurns.removeLastOrNull()
                    }
                    if (_state.value is DayOrganizerState.Idle) return@launch
                    val message = e.message ?: "Adjustment failed. Try again."
                    Log.w(TAG, "Adjustment failed: $message")
                    _adjustmentErrors.tryEmit(message)
                    _state.value = DayOrganizerState.PlanReady(plan = previousPlan)
                }
            } catch (e: TimeoutCancellationException) {
                if (conversationTurns.lastOrNull() == userTurn) conversationTurns.removeLastOrNull()
                if (_state.value is DayOrganizerState.Idle) return@launch
                Log.w(TAG, "Adjustment Claude call timed out after ${CLAUDE_TIMEOUT_MS}ms")
                _adjustmentErrors.tryEmit("Adjustment timed out. Try again.")
                _state.value = DayOrganizerState.PlanReady(plan = previousPlan)
            }
        }
    }

    /**
     * The answer turn. Any question in this reply is ignored (one question per plan), and a reply
     * with no blocks is a retryable error rather than an empty plan.
     */
    private fun handleAnswer(answer: String) {
        _state.value = DayOrganizerState.Processing()
        val userTurn = "user" to answerTurnText(answer)
        conversationTurns.add(userTurn)

        parseJob = scope?.launch {
            try {
                suspendRunCatching {
                    val apiKey = claudeKeyStore.getApiKey()
                    if (apiKey == null) {
                        conversationTurns.removeLastOrNull()
                        if (_state.value is DayOrganizerState.Idle) return@launch
                        _state.value = DayOrganizerState.Error("Claude API key not configured.", canRetry = false)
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
                        _state.value = DayOrganizerState.Error(
                            message = "Claude didn't send a plan. Try again.",
                            canRetry = true
                        )
                        return@launch
                    }
                    currentPlan = plan
                    _state.value = DayOrganizerState.PlanReady(plan = plan)
                }.onFailure { e ->
                    if (conversationTurns.lastOrNull() == userTurn) conversationTurns.removeLastOrNull()
                    if (_state.value is DayOrganizerState.Idle) return@launch
                    _state.value = DayOrganizerState.Error(
                        message = e.message ?: "Planning failed. Try again.",
                        canRetry = true
                    )
                }
            } catch (e: TimeoutCancellationException) {
                if (conversationTurns.lastOrNull() == userTurn) conversationTurns.removeLastOrNull()
                if (_state.value is DayOrganizerState.Idle) return@launch
                Log.w(TAG, "Answer turn Claude call timed out after ${CLAUDE_TIMEOUT_MS}ms")
                _state.value = DayOrganizerState.Error(
                    message = "Request timed out. Try again.",
                    canRetry = true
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
