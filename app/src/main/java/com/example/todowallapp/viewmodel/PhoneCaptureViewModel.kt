package com.example.todowallapp.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.todowallapp.TodoWallApplication
import com.example.todowallapp.capture.buildVoiceAddOptions
import com.example.todowallapp.capture.openVoiceCommandRefs
import com.example.todowallapp.capture.voiceRescheduleMessage
import com.example.todowallapp.capture.dayPlanPurchaseContext
import com.example.todowallapp.capture.dayPlanTaskRefs
import com.example.todowallapp.capture.offersSaveAndPlan
import com.example.todowallapp.capture.plansAfterSave
import com.example.todowallapp.capture.saveAndPlanRequestText
import com.example.todowallapp.capture.VoiceAddSummary
import com.example.todowallapp.capture.repository.ExistingTaskRef
import com.example.todowallapp.auth.AuthManager
import com.example.todowallapp.capture.CalendarReadFailed
import com.example.todowallapp.capture.DayOrganizerCoordinator
import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.capture.deletePlanEvents
import com.example.todowallapp.capture.VoiceCommandExecutor
import com.example.todowallapp.capture.completeWithNextCopy
import com.example.todowallapp.capture.undoCompletionWithCopy
import com.example.todowallapp.capture.plannerEventLines
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.repository.WallSettingsRepository
import com.example.todowallapp.data.repository.CalendarRepository
import com.example.todowallapp.capture.VoiceOutcome
import com.example.todowallapp.capture.VoiceParsingCoordinator
import com.example.todowallapp.capture.model.CaptureCommitSummary
import com.example.todowallapp.capture.model.ListTarget
import com.example.todowallapp.capture.model.ParsedCapture
import com.example.todowallapp.capture.model.ParsedListDraft
import com.example.todowallapp.capture.model.ParsedTaskDraft
import com.example.todowallapp.capture.repository.CaptureCommitOrchestrator
import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.capture.VoiceAddOptions
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.PendingCaptureRecord
import com.example.todowallapp.capture.repository.PendingCaptureStore
import com.example.todowallapp.capture.repository.TaskCommitGateway
import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.isPurchasesList
import com.example.todowallapp.data.model.notesWithPurchaseOrdered
import com.example.todowallapp.data.model.sortTasksForDisplay
import com.example.todowallapp.data.model.withoutLedgerLog
import com.example.todowallapp.data.repository.FlushStop
import com.example.todowallapp.data.repository.PurchaseTickFlusher
import com.example.todowallapp.data.repository.PurchaseTickQueue
import com.example.todowallapp.data.repository.PurchasesCache
import com.example.todowallapp.data.repository.TasksRepository
import com.example.todowallapp.data.repository.cachedPurchasesOf
import com.example.todowallapp.data.repository.droppedTickMessage
import com.example.todowallapp.data.repository.moveTaskToListByUser
import com.example.todowallapp.data.repository.needsRefresh
import com.example.todowallapp.data.repository.toTaskList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.todowallapp.security.ClaudeKeyStore
import com.example.todowallapp.util.ConnectivityMonitor
import com.example.todowallapp.util.suspendRunCatching
import com.example.todowallapp.voice.VoiceCaptureManager
import com.example.todowallapp.voice.VoiceInputState
import com.example.todowallapp.capture.PlannerRetry
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.data.model.TaskMetadata
import com.example.todowallapp.data.repository.GoogleTasksRepository
import com.example.todowallapp.data.repository.WeatherRepository
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

data class PhoneCaptureUiState(
    val sessionReady: Boolean = false,
    val isLoading: Boolean = false,
    val isSyncing: Boolean = false,
    val isParsingCapture: Boolean = false,
    val isCommittingCapture: Boolean = false,
    val isValidatingKey: Boolean = false,
    val taskLists: List<TaskListWithTasks> = emptyList(),
    val parsedCapture: ParsedCapture? = null,
    val pendingCaptures: List<PendingCaptureRecord> = emptyList(),
    val claudeKeyPresent: Boolean = false,
    val showVoiceSheet: Boolean = false,
    val error: String? = null,
    val infoMessage: String? = null,
    val undoTask: Task? = null,
    /** The snackbar line for [undoTask]'s Undo: a completion, a delete or a move. */
    val undoLabel: String? = null,
    /** When the task lists last loaded successfully (epoch ms), or null before the first sync. */
    val lastSyncedAtMillis: Long? = null,
    /** The last refresh did not load every list, so what shows may be older than "Updated" says. */
    val lastSyncFailed: Boolean = false,
    /** The hour the day planner starts scheduling at, and the hour it stops. Device settings. */
    val wakeHour: Int = 7,
    val sleepHour: Int = 23,
    /** When the day planner puts harder tasks. The wall's saved setting, shared. */
    val energyProfile: EnergyProfile = EnergyProfile.BALANCED,
    /** The day planner's sheet is open. */
    val showDayPlanSheet: Boolean = false,
    /** The planner sheet is asking for calendar access before it can plan. */
    val dayPlanNeedsCalendar: Boolean = false,
    /** A short message from the planner, such as an answer it could not hear. */
    val dayPlanNotice: String? = null,
    /** Today's events from the chosen calendar (else primary); empty without calendar access. */
    val todayEvents: List<CalendarEvent> = emptyList(),
    /** How many events an accepted day plan wrote, while its 8-second undo is open. */
    val planUndoCount: Int? = null,
    /** Set when an undo could not remove every event: what happened, offered with Try again for 8 seconds. */
    val planUndoRetryMessage: String? = null,
    /** Purchase ticks made on this phone that have not reached Google yet. */
    val queuedTickCount: Int = 0,
    /**
     * Set while the Purchases list on screen is the saved copy (the load failed): when it was saved, epoch ms.
     */
    val purchasesCachedAtMillis: Long? = null
)

/**
 * The state after signing out: nothing from the old session, but the saved scans waiting to retry,
 * whether a Claude key is set and the day planner's hours belong to the device, so they stay.
 */
internal fun phoneStateAfterSignOut(
    current: PhoneCaptureUiState,
    claudeKeyPresent: Boolean
): PhoneCaptureUiState = PhoneCaptureUiState(
    sessionReady = false,
    pendingCaptures = current.pendingCaptures,
    queuedTickCount = current.queuedTickCount,
    claudeKeyPresent = claudeKeyPresent,
    wakeHour = current.wakeHour,
    sleepHour = current.sleepHour,
    energyProfile = current.energyProfile
)

class PhoneCaptureViewModel(
    private val tasksRepository: TasksRepository,
    private val claudeRepository: ClaudeCaptureRepository,
    private val claudeKeyStore: ClaudeKeyStore,
    private val pendingCaptureStore: PendingCaptureStore,
    private val voiceCaptureManager: VoiceCaptureManager,
    private val connectivityMonitor: ConnectivityMonitor,
    private val calendarRepository: CalendarRepository,
    private val authManager: AuthManager,
    private val wallSettingsRepository: WallSettingsRepository,
    private val purchaseTickQueue: PurchaseTickQueue,
    private val purchasesCache: PurchasesCache,
    /** The wall's forecast source, so the planner and voice parse know today's weather. */
    private val weatherRepository: WeatherRepository? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PhoneCaptureUiState(
            claudeKeyPresent = claudeKeyStore.hasApiKey()
        )
    )
    val uiState: StateFlow<PhoneCaptureUiState> = _uiState.asStateFlow()

    val voiceState: StateFlow<VoiceInputState> = voiceCaptureManager.state
    val voiceAmplitude: StateFlow<Float> = voiceCaptureManager.amplitude

    val isOnline: StateFlow<Boolean> = connectivityMonitor.isOnline

    private val voiceCommandExecutor = VoiceCommandExecutor(tasksRepository, calendarRepository)

    private var lastCapturedImageBytes: ByteArray? = null
    private var activePendingCaptureId: String? = null

    private val voiceParsingCoordinator = VoiceParsingCoordinator(
        voiceCaptureManager, claudeRepository, claudeKeyStore, onPhone = true
    )

    /** The shared day planner, the same one the wall drives. */
    private val dayOrganizerCoordinator = DayOrganizerCoordinator(
        claudeCaptureRepository = claudeRepository,
        claudeKeyStore = claudeKeyStore,
        calendarRepository = calendarRepository
    )
    val dayOrganizerState: StateFlow<DayOrganizerState> = dayOrganizerCoordinator.state

    /** Words that asked for a plan before calendar access was granted, planned once it is. */
    private var pendingPlanTranscript: String? = null

    /** The tasks "Save and plan my day" saved, kept with [pendingPlanTranscript] while access is asked for. */
    private var pendingPlanJustSaved: List<ExistingTaskRef> = emptyList()

    /** The day fixed for the waiting plan ("Save and plan my day" plans today), or null to read it from the words. */
    private var pendingPlanTargetDate: LocalDate? = null

    private data class PhonePlanUndo(
        val eventIds: List<String>,
        val calendarId: String,
        /** The one try-again offer after an undo that left some events behind. */
        val isRetry: Boolean = false
    )
    private var planUndo: PhonePlanUndo? = null
    private var planUndoTimeoutJob: Job? = null

    /** Wake and sleep hours from the shared settings; the wall's defaults until they load. */
    private var wakeHour = 7
    private var sleepHour = 23
    private var energyProfile = EnergyProfile.BALANCED

    /**
     * Today's weather by name, for the planner and the voice parse, as the wall gives it. Read
     * from the shared forecast source, which keeps its own cache; null when there is none.
     */
    private suspend fun todaysWeatherName(): String? = weatherNameFor(LocalDate.now())

    /** The forecast's name for [date]; null when there is no forecast that reaches that day. */
    private suspend fun weatherNameFor(date: LocalDate): String? {
        val repo = weatherRepository ?: return null
        return suspendRunCatching { repo.getForecast() }.getOrNull()?.get(date)?.name
    }

    /** The calendar chosen in Settings, kept current from the saved settings; null means primary. */
    private var savedCalendarId: String? = null

    /** The calendar the day planner and voice-made events write to: the saved choice, else primary. */
    private fun plannerCalendarId(): String = savedCalendarId ?: CalendarRepository.PRIMARY_CALENDAR_ID

    /** "Most energy" in Settings: saved where the wall's Energy row saves it, used by the next plan. */
    fun setEnergyProfile(profile: EnergyProfile) {
        energyProfile = profile
        _uiState.update { it.copy(energyProfile = profile) }
        viewModelScope.launch { suspendRunCatching { wallSettingsRepository.setEnergyProfile(profile) } }
    }

    /**
     * Fired when Google refused a call because the sign-in expired. The screen hands it to the
     * wall's view model, which renews the sign-in silently once and, if Google refuses, goes to
     * the sign-in screen with "Session expired. Sign in again."
     */
    private val _signInExpired = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_LATEST
    )
    val signInExpired: SharedFlow<Unit> = _signInExpired.asSharedFlow()

    private fun isAuthFailure(error: Throwable?): Boolean =
        error is Exception && GoogleTasksRepository.isAuthError(error)

    /**
     * The snackbar line for a write Google refused. An expired sign-in is renewed and said
     * plainly, rather than blamed on the connection.
     */
    private fun failedWriteMessage(error: Throwable?, couldNot: String): String {
        if (isAuthFailure(error)) {
            _signInExpired.tryEmit(Unit)
            return "$couldNot Your Google sign-in had expired. Renewing it now, so try again in a moment."
        }
        return "$couldNot Check the connection and try again."
    }

    /**
     * [nextCopyId] is the next occurrence the completion made for a repeating task, so Undo can
     * delete it. [task] is the task as it was before the change, so Undo can put it back.
     */
    private data class PhoneUndoState(
        val task: Task,
        val taskListId: String,
        val nextCopyId: String? = null,
        val kind: PhoneUndoKind = PhoneUndoKind.COMPLETE
    )
    private val _undoState = MutableStateFlow<PhoneUndoState?>(null)
    // Saves for one task run in order, so a quick second tap cannot race the first.
    private val taskSaves = KeyedMutex()
    // The wall's protection, on the phone: a task with a save in flight is not drawn over by a
    // refresh, and only the newest refresh writes its answer.
    private val inFlightChanges = InFlightChanges()
    private val loadGate = LatestRequestGate()
    // Sends purchase ticks to Google, one pass at a time. Just before a sent tick leaves the queue the
    // task is marked changed, so a refresh that began earlier cannot draw its old state back.
    private val purchaseTickFlusher = PurchaseTickFlusher(
        queue = purchaseTickQueue,
        tasks = tasksRepository,
        onSent = { tick -> inFlightChanges.touch(tick.taskId) }
    )
    private var undoTimeoutJob: Job? = null

    private val commitOrchestrator = CaptureCommitOrchestrator(
        gateway = object : TaskCommitGateway {
            override suspend fun createTaskList(title: String): Result<TaskList> {
                return tasksRepository.createTaskList(title)
            }

            override suspend fun createTask(
                taskListId: String,
                title: String,
                dueDateIso: java.time.LocalDate?,
                parentId: String?
            ): Result<Task> {
                return tasksRepository.createTask(
                    taskListId = taskListId,
                    title = title,
                    dueDate = dueDateIso,
                    parentId = parentId
                )
            }
        }
    )

    init {
        loadPendingCaptures()
        _uiState.update { it.copy(queuedTickCount = purchaseTickQueue.snapshot().size) }
        viewModelScope.launch {
            purchaseTickQueue.entries.collect { waiting ->
                _uiState.update { it.copy(queuedTickCount = waiting.size) }
            }
        }
        // Back online: send whatever was ticked with no signal.
        viewModelScope.launch {
            connectivityMonitor.isOnline.collect { online ->
                if (online) runTickFlush()
            }
        }
        configureVoiceParsing()
        // The voice parse gets the same context as the wall's. It reads the schedule already
        // loaded for the Today tab rather than fetching the calendar again.
        voiceParsingCoordinator.configureDayPlanningContext(
            calendarEventsProvider = { plannerEventLines(_uiState.value.todayEvents) },
            weatherSummaryProvider = { todaysWeatherName() },
            wakeHour = wakeHour,
            sleepHour = sleepHour
        )
        // Follows the saved settings, so a change made on the wall (the sleep hours, the chosen
        // calendar) reaches the phone without a restart.
        viewModelScope.launch {
            wallSettingsRepository.settingsFlow.collect { settings ->
                wakeHour = settings.sleepEndHour
                sleepHour = settings.sleepStartHour
                energyProfile = settings.energyProfile
                val calendarChanged = savedCalendarId != settings.selectedCalendarId
                savedCalendarId = settings.selectedCalendarId
                // The Today tab reads the chosen calendar, so a new choice reloads it.
                if (calendarChanged) refreshTodaySchedule()
                voiceParsingCoordinator.wakeHour = wakeHour
                voiceParsingCoordinator.sleepHour = sleepHour
                _uiState.update {
                    it.copy(wakeHour = wakeHour, sleepHour = sleepHour, energyProfile = energyProfile)
                }
            }
        }
        // "Plan my day ..." said into the voice sheet goes straight to the planner, with no
        // draft to confirm first.
        viewModelScope.launch {
            voiceCaptureManager.state.collect { state ->
                if (state is VoiceInputState.Preview &&
                    state.response.intent == VoiceIntent.DAY_PLAN &&
                    _uiState.value.showVoiceSheet
                ) {
                    val transcript = state.response.rawTranscript
                    closeVoiceSheet()
                    startPlanFromTranscript(transcript)
                }
                // The planner borrowed the recognizer for one listen. However that listen ends
                // without an answer (a silent minute, a stop with nothing heard, the time limit),
                // it is handed back, so the next voice capture reaches the parser.
                if (plannerHasRecognizer) {
                    // The state as it is now, not the one this pass was woken for.
                    val now = voiceCaptureManager.state.value
                    when (plannerListenEnd(now, planWaiting = dayPlanIsWaitingOnUser())) {
                        PlannerListenEnd.KEEP_WAITING -> Unit
                        PlannerListenEnd.HAND_BACK -> returnRecognizerToVoiceParser()
                        PlannerListenEnd.HAND_BACK_AND_RETURN_TO_PLAN -> {
                            returnRecognizerToVoiceParser()
                            voiceCaptureManager.resetToIdle()
                            _uiState.update {
                                it.copy(dayPlanNotice = (now as? VoiceInputState.Error)?.message)
                            }
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            dayOrganizerCoordinator.adjustmentErrors.collect { message ->
                _uiState.update { it.copy(dayPlanNotice = message) }
            }
        }
    }

    /** True while the day planner has the recognizer's result pointed at itself. */
    private var plannerHasRecognizer = false

    /** Hands the recognizer back to the voice parser after the day planner borrowed it. */
    private fun returnRecognizerToVoiceParser() {
        plannerHasRecognizer = false
        configureVoiceParsing()
    }

    /** A plan to accept or a question to answer is on the sheet, so a failed listen returns to it. */
    private fun dayPlanIsWaitingOnUser(): Boolean {
        val state = dayOrganizerCoordinator.state.value
        return state is DayOrganizerState.PlanReady || state is DayOrganizerState.AwaitingAnswer
    }

    /** Points the recognizer's result at the voice parser. The day planner borrows it while it listens. */
    private fun configureVoiceParsing() {
        voiceParsingCoordinator.configure(
            scope = viewModelScope,
            listProvider = {
                _uiState.value.taskLists.map { listWithTasks ->
                    ExistingListRef(id = listWithTasks.taskList.id, title = listWithTasks.taskList.title)
                }
            },
            taskProvider = { openVoiceCommandRefs(_uiState.value.taskLists) },
            listIdValidator = ::resolveKnownTaskListId
        )
    }

    /**
     * The wall's view model sets "loading" every time it signs in again, including when calendar
     * access is granted from a draft or the planner. That only pauses refreshing here: an open
     * sheet, its draft and the lists on screen stay. [clearSession] is what drops them, on sign-out.
     */
    fun setSessionReady(isReady: Boolean) {
        if (_uiState.value.sessionReady == isReady) return
        _uiState.value = _uiState.value.copy(sessionReady = isReady)
        if (isReady) {
            refreshTaskLists()
            // A plan that was waiting on calendar access carries on now the load is done.
            resumePlanAfterCalendarGrant()
        }
    }

    /**
     * Sets the hours the day planner schedules between, from the Settings tab. Saved in the same
     * place the wall's settings use, and used by the next plan and the next voice command.
     */
    fun updateDayHours(wake: Int, sleep: Int) {
        wakeHour = wake
        sleepHour = sleep
        voiceParsingCoordinator.wakeHour = wake
        voiceParsingCoordinator.sleepHour = sleep
        _uiState.update { it.copy(wakeHour = wake, sleepHour = sleep) }
        viewModelScope.launch {
            suspendRunCatching { wallSettingsRepository.setSleepSchedule(startHour = sleep, endHour = wake) }
        }
    }

    /** One short line in the snackbar, for a result that has no screen of its own (a cancelled grant). */
    fun showInfoMessage(message: String) {
        _uiState.update { it.copy(infoMessage = message) }
    }

    /** Signed out: forgets the lists, any open sheet and anything half-done. */
    fun clearSession() {
        _uiState.value = phoneStateAfterSignOut(
            current = _uiState.value,
            claudeKeyPresent = claudeKeyStore.hasApiKey()
        )
    }

    fun refreshTaskLists() {
        if (!_uiState.value.sessionReady) return
        refreshTodaySchedule()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            applyTaskLoad(loadTaskLists())
        }
    }

    fun refreshTaskListsWithIndicator() {
        if (!_uiState.value.sessionReady) return
        refreshTodaySchedule()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, error = null)
            applyTaskLoad(loadTaskLists())
        }
    }

    /**
     * The refresh the phone does by itself, on returning to the app and at the sync interval while
     * it is in front. Skipped while another is running or if the last good one was under
     * [minGapMillis] ago. It shows no spinner and no error card: a failure only leaves the quiet
     * "Couldn't update" line on Today.
     */
    fun refreshInBackground(minGapMillis: Long) {
        val state = _uiState.value
        val busy = state.isLoading || state.isSyncing
        if (!state.sessionReady) return
        if (!shouldRefreshNow(state.lastSyncedAtMillis, System.currentTimeMillis(), minGapMillis, busy)) return
        refreshTodaySchedule()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true)
            applyTaskLoad(loadTaskLists())
        }
    }

    /**
     * Shows a finished load. The time "Updated" counts from moves only when every list loaded; a
     * list that failed keeps its last tasks, and the quiet line on Today says the data is older.
     * A null answer was overtaken by a newer refresh, which will write instead, so nothing is drawn.
     */
    private fun applyTaskLoad(result: Result<PhoneTaskLoad?>) {
        result.fold(
            onSuccess = { load ->
                if (load == null) return@fold
                _uiState.update {
                    it.copy(
                        taskLists = load.lists,
                        isLoading = false,
                        isSyncing = false,
                        claudeKeyPresent = claudeKeyStore.hasApiKey(),
                        lastSyncedAtMillis = if (load.allLoaded) System.currentTimeMillis() else it.lastSyncedAtMillis,
                        lastSyncFailed = !load.allLoaded,
                        purchasesCachedAtMillis = load.purchasesCachedAtMillis
                    )
                }
            },
            onFailure = { error ->
                // An expired sign-in is renewed, not left as a quiet "Couldn't update".
                if (isAuthFailure(error)) _signInExpired.tryEmit(Unit)
                _uiState.update {
                    it.copy(isLoading = false, isSyncing = false, lastSyncFailed = true)
                }
            }
        )
    }

    /** Draws [update] applied to the task with [taskId] now, without waiting for Google. */
    private fun showTask(taskId: String, update: (Task) -> Task) {
        val lists = updateTaskAcrossLists(_uiState.value.taskLists, taskId, LocalDate.now(), update) ?: return
        _uiState.value = _uiState.value.copy(taskLists = lists)
    }

    /**
     * Ticks or unticks [task]. The screen changes at once and goes back, with a message, if
     * Google does not accept it. Saves for one task run in order, so a quick second tap cannot
     * race the first.
     */
    fun toggleTaskCompletion(task: Task) {
        // A purchase never takes this path: its tick goes through the offline queue.
        _uiState.value.taskLists.firstOrNull { list -> list.tasks.any { it.id == task.id } }
            ?.takeIf { it.taskList.isPurchasesList() }
            ?.let { list ->
                val shown = list.tasks.first { it.id == task.id }
                setPurchasesBought(listOf(shown), bought = !shown.isCompleted)
                return
            }
        val taskListId = _uiState.value.taskLists
            .firstOrNull { list -> list.tasks.any { it.id == task.id } }
            ?.taskList
            ?.id
            ?: return

        val isCompleting = !task.isCompleted
        // Until the save returns, a refresh must not draw the old state back over the tick.
        inFlightChanges.begin(task.id)
        showTask(task.id) {
            if (isCompleting) it.copy(isCompleted = true, completedAt = LocalDateTime.now())
            else it.copy(isCompleted = false, completedAt = null)
        }

        viewModelScope.launch {
            taskSaves.withLock(task.id) {
                if (!isCompleting) {
                    val reopened = tasksRepository.uncompleteTask(taskListId, task.id)
                    inFlightChanges.end(task.id)
                    reopened.fold(
                        onSuccess = { refreshTaskListsWithIndicator() },
                        onFailure = { error ->
                            showTask(task.id) { task }
                            _uiState.value = _uiState.value.copy(
                                infoMessage = failedWriteMessage(error, "Couldn't reopen \"${task.title}\".")
                            )
                        }
                    )
                    return@withLock
                }
                // The one shared step: completes the task and makes the next occurrence of a repeating one.
                val completed = tasksRepository.completeWithNextCopy(taskListId, task)
                inFlightChanges.end(task.id)
                completed.fold(
                    onSuccess = { completion ->
                        offerUndo(PhoneUndoState(task, taskListId, completion.nextCopy?.id))
                        if (completion.nextCopyError != null) {
                            _uiState.value = _uiState.value.copy(infoMessage = nextCopyFailedMessage(task))
                        }
                        refreshTaskListsWithIndicator()
                    },
                    onFailure = { error ->
                        showTask(task.id) { task }
                        _uiState.value = _uiState.value.copy(
                            infoMessage = failedWriteMessage(error, "Couldn't mark \"${task.title}\" done.")
                        )
                    }
                )
            }
        }
    }

    /** Ticks or unticks one purchase through the offline queue. See [setPurchasesBought]. */
    fun setPurchaseBought(task: Task, bought: Boolean) = setPurchasesBought(listOf(task), bought)

    /**
     * Sets purchases bought ([bought] true) or open again. Each row flips at once and stays that way; the
     * tick is saved on the phone and sent to Google as soon as there is a connection, so it works with no
     * signal. A second tick on the same item replaces the first. There is no Undo snackbar: ticking again
     * puts it back. A refresh keeps showing the tick until it has been sent. Items not in the Purchases
     * list, or already as wanted, are skipped.
     */
    fun setPurchasesBought(tasks: List<Task>, bought: Boolean) {
        var queued = false
        for (task in tasks) {
            val list = _uiState.value.taskLists.firstOrNull { l -> l.tasks.any { it.id == task.id } } ?: continue
            if (!list.taskList.isPurchasesList()) continue
            // What is on screen now, not the copy the tap was made on: it may be a step behind.
            val shown = list.tasks.first { it.id == task.id }
            if (shown.isCompleted == bought) continue
            inFlightChanges.touch(task.id)
            showTask(task.id) {
                if (bought) it.copy(isCompleted = true, completedAt = LocalDateTime.now())
                else it.copy(isCompleted = false, completedAt = null)
            }
            purchaseTickQueue.enqueue(task.id, list.taskList.id, shown.title, bought)
            queued = true
        }
        if (queued) viewModelScope.launch { runTickFlush() }
    }

    /** Sends any waiting purchase ticks now. Called when the app comes to the front. */
    fun flushPurchaseTicks() {
        viewModelScope.launch { runTickFlush() }
    }

    /**
     * One sending pass over the waiting ticks (see [PurchaseTickFlusher]). Does nothing before sign-in or
     * with nothing waiting. A tick that was given up on is said once, in one plain snackbar message, and the
     * lists are refreshed so the screen shows what Google really has (a refresh already under way may have
     * read before the drop). A pass that drops nothing never starts a refresh, so a refresh that starts a
     * flush cannot loop: each pass that refreshes has removed at least one entry from a finite queue.
     */
    private suspend fun runTickFlush() {
        if (!_uiState.value.sessionReady) return
        if (purchaseTickQueue.snapshot().isEmpty()) return
        val report = purchaseTickFlusher.flush()
        // An expired sign-in keeps the ticks waiting; renew it the same way a refused write does,
        // so they are sent once it is back instead of waiting quietly for the next sign-in.
        if (report.stop == FlushStop.AUTH) _signInExpired.tryEmit(Unit)
        if (!report.needsRefresh()) return
        droppedTickMessage(report.dropped)?.let { message -> _uiState.update { it.copy(infoMessage = message) } }
        refreshTaskListsWithIndicator()
    }

    /**
     * Marks an open purchase as ordered and waiting to arrive, or not ordered yet. The screen
     * changes at once and goes back, with a message, if Google does not accept it. Until the save
     * returns, a refresh cannot draw the old state back. Ordering is not a change of category,
     * link or list, so this does not set the "manually set" flag. Does nothing for a task that is
     * not an open item in the Purchases list.
     */
    fun setPurchaseOrdered(task: Task, ordered: Boolean) {
        val list = _uiState.value.taskLists.firstOrNull { l -> l.tasks.any { it.id == task.id } } ?: return
        if (!list.taskList.isPurchasesList()) return
        // What is on screen now, not the copy the tap was made on: it may be a step behind.
        val shown = list.tasks.first { it.id == task.id }
        if (shown.isCompleted || shown.purchase.ordered == ordered) return
        val taskListId = list.taskList.id

        inFlightChanges.begin(task.id)
        showTask(task.id) { it.copy(purchase = it.purchase.copy(ordered = ordered)) }

        viewModelScope.launch {
            taskSaves.withLock(task.id) {
                val saved = tasksRepository.updateTaskNotes(
                    taskListId,
                    task.id,
                    notesWithPurchaseOrdered(shown, ordered)
                )
                saved.onFailure {
                    showTask(task.id) { it.copy(purchase = it.purchase.copy(ordered = shown.purchase.ordered)) }
                    _uiState.value = _uiState.value.copy(
                        infoMessage = "Couldn't change the order status of \"${shown.title}\". Check the connection and try again."
                    )
                }
                inFlightChanges.end(task.id)
            }
        }
    }

    /**
     * Saves the details the user edited by hand on one purchase, open or bought: need or wish, quantity,
     * category and link ([edited]; see [purchaseAfterEdit] for what is kept and when the "manually set"
     * flag goes on, which is what keeps the nightly job away from the item afterwards). The screen changes
     * at once and goes back, with a message, if Google does not accept it. Until the save returns, a refresh
     * cannot draw the old state back. Ordered and processed stay as they were. Does nothing for a task that
     * is not in the Purchases list.
     */
    fun updatePurchaseDetails(task: Task, edited: PurchaseInfo) {
        val list = _uiState.value.taskLists.firstOrNull { l -> l.tasks.any { it.id == task.id } } ?: return
        if (!list.taskList.isPurchasesList()) return
        // What is on screen now, not the copy the sheet was opened on: it may be a step behind.
        val shown = list.tasks.first { it.id == task.id }
        val saving = purchaseAfterEdit(shown.purchase, edited)
        if (saving == shown.purchase) return
        val taskListId = list.taskList.id

        inFlightChanges.begin(task.id)
        showTask(task.id) { it.copy(purchase = saving) }

        viewModelScope.launch {
            taskSaves.withLock(task.id) {
                val saved = tasksRepository.updateTaskNotes(
                    taskListId,
                    task.id,
                    notesWithPurchaseDetails(shown, edited)
                )
                saved.onFailure {
                    showTask(task.id) { it.copy(purchase = shown.purchase) }
                    _uiState.value = _uiState.value.copy(
                        infoMessage = "Couldn't save the changes to \"${shown.title}\". Check the connection and try again."
                    )
                }
                inFlightChanges.end(task.id)
            }
        }
    }

    private fun nextCopyFailedMessage(task: Task) =
        "Marked done, but couldn't make the next \"${task.title}\". It won't come back on its own."

    /**
     * Shows Undo on the snackbar for [undo] and closes it after 5 seconds, as for a completion on
     * the wall. A newer offer replaces an older one. [rescheduleMessage] is the line for a move.
     */
    private fun offerUndo(undo: PhoneUndoState, rescheduleMessage: String? = null) {
        _undoState.value = undo
        _uiState.update {
            it.copy(undoTask = undo.task, undoLabel = phoneUndoLabel(undo.kind, undo.task.title, rescheduleMessage))
        }
        undoTimeoutJob?.cancel()
        undoTimeoutJob = viewModelScope.launch {
            delay(UNDO_TIMEOUT_MS)
            _undoState.value = null
            _uiState.update { it.copy(undoTask = null, undoLabel = null) }
        }
    }

    /** Undo on the snackbar: takes back the completion, delete or move it was offered for. */
    fun undoCompletion() {
        val undo = _undoState.value ?: return
        undoTimeoutJob?.cancel()
        _undoState.value = null
        _uiState.update { it.copy(undoTask = null, undoLabel = null) }
        when (undo.kind) {
            PhoneUndoKind.COMPLETE -> undoCompletedTask(undo)
            PhoneUndoKind.DELETE -> undoDeletedTask(undo)
            PhoneUndoKind.RESCHEDULE -> undoRescheduledTask(undo)
        }
    }

    /**
     * Google deletes at once, so Undo makes the task again with the same title, due date, notes,
     * repeat, priority, preferred time and purchase details, as the wall's Undo does. It comes
     * back with a new id, and without any subtasks it had.
     */
    private fun undoDeletedTask(undo: PhoneUndoState) {
        val task = undo.task
        viewModelScope.launch {
            val notes = TaskMetadata.encode(
                task.cleanNotes, task.recurrenceRule, task.priority, task.preferredTime, task.purchase
            )
            tasksRepository.createTask(
                taskListId = undo.taskListId,
                title = task.title,
                dueDate = task.dueDate,
                parentId = task.parentId,
                notes = notes.ifEmpty { null }
            ).onSuccess {
                refreshTaskListsWithIndicator()
            }.onFailure { error ->
                _uiState.update {
                    it.copy(infoMessage = failedWriteMessage(error, "Couldn't bring back \"${task.title}\". It is still deleted."))
                }
            }
        }
    }

    /** Puts back the due date a spoken move changed. */
    private fun undoRescheduledTask(undo: PhoneUndoState) {
        val task = undo.task
        viewModelScope.launch {
            taskSaves.withLock(task.id) {
                tasksRepository.updateTaskDueDate(undo.taskListId, task.id, task.dueDate)
                    .onSuccess { refreshTaskListsWithIndicator() }
                    .onFailure { error ->
                        _uiState.update {
                            it.copy(infoMessage = failedWriteMessage(error, "Couldn't move \"${task.title}\" back."))
                        }
                    }
            }
        }
    }

    private fun undoCompletedTask(undo: PhoneUndoState) {
        // What is on screen now, so a failed undo can put exactly that back.
        val stillDone = _uiState.value.taskLists.asSequence()
            .flatMap { it.tasks.asSequence() }
            .firstOrNull { it.id == undo.task.id && it.isCompleted }
            ?: undo.task.copy(isCompleted = true, completedAt = LocalDateTime.now())
        inFlightChanges.begin(undo.task.id)
        showTask(undo.task.id) { undo.task }
        viewModelScope.launch {
            taskSaves.withLock(undo.task.id) {
                // Puts the task back and deletes the next occurrence its completion made.
                val undoResult = tasksRepository.undoCompletionWithCopy(undo.taskListId, undo.task.id, undo.nextCopyId)
                inFlightChanges.end(undo.task.id)
                undoResult.fold(
                    onSuccess = { undone ->
                        if (undone.nextCopyError != null) {
                            _uiState.value = _uiState.value.copy(
                                infoMessage = "Undone, but the next \"${undo.task.title}\" is still there. Delete it by hand."
                            )
                        }
                    },
                    onFailure = { error ->
                        // Google still has it done, so the screen shows it done.
                        showTask(undo.task.id) { stillDone }
                        _uiState.value = _uiState.value.copy(
                            infoMessage = failedWriteMessage(error, "Couldn't undo that. \"${undo.task.title}\" is still marked done.")
                        )
                    }
                )
                refreshTaskListsWithIndicator()
            }
        }
    }

    /**
     * Renames [task]. The screen changes at once and goes back, with a message, if Google does
     * not accept it.
     */
    fun renameTask(task: Task, title: String) {
        val newTitle = title.trim()
        if (newTitle.isEmpty() || newTitle == task.title) return
        val taskListId = _uiState.value.taskLists
            .firstOrNull { list -> list.tasks.any { it.id == task.id } }
            ?.taskList?.id ?: return
        inFlightChanges.begin(task.id)
        showTask(task.id) { it.copy(title = newTitle) }
        viewModelScope.launch {
            taskSaves.withLock(task.id) {
                val renamed = tasksRepository.updateTaskTitle(taskListId, task.id, newTitle)
                inFlightChanges.end(task.id)
                renamed.fold(
                    onSuccess = { refreshTaskListsWithIndicator() },
                    onFailure = { error ->
                        showTask(task.id) { it.copy(title = task.title) }
                        _uiState.update {
                            it.copy(infoMessage = failedWriteMessage(error, "Couldn't rename \"${task.title}\"."))
                        }
                    }
                )
            }
        }
    }

    /**
     * Moves [task] and its subtasks to the top of the list [toListId]. The screen changes at
     * once and goes back, with a message, if Google does not accept it.
     */
    fun moveTaskToList(task: Task, toListId: String) {
        val lists = _uiState.value.taskLists
        val from = lists.firstOrNull { list -> list.tasks.any { it.id == task.id } } ?: return
        val fromListId = from.taskList.id
        if (fromListId == toListId || lists.none { it.taskList.id == toListId }) return
        val moving = from.tasks.filter { it.id == task.id || it.parentId == task.id }
        val movingIds = moving.map { it.id }.toSet()
        inFlightChanges.begin(task.id)
        _uiState.update { state ->
            state.copy(taskLists = state.taskLists.map { list ->
                when (list.taskList.id) {
                    fromListId -> list.copy(tasks = list.tasks.filterNot { it.id in movingIds })
                    toListId -> list.copy(tasks = moving + list.tasks)
                    else -> list
                }
            })
        }
        viewModelScope.launch {
            taskSaves.withLock(task.id) {
                val moved = tasksRepository.moveTaskToListByUser(fromListId, task.id, toListId)
                inFlightChanges.end(task.id)
                moved.fold(
                    onSuccess = { movedTask ->
                        // Keep the copy on screen carrying the flag, so a later notes rewrite does not drop it.
                        showTask(task.id) { it.copy(notes = movedTask.notes, purchase = movedTask.purchase) }
                        refreshTaskListsWithIndicator()
                    },
                    onFailure = { error ->
                        // Back where it was, at the top of its old list.
                        _uiState.update { state ->
                            state.copy(
                                taskLists = state.taskLists.map { list ->
                                    when (list.taskList.id) {
                                        fromListId -> list.copy(
                                            tasks = moving + list.tasks.filterNot { it.id in movingIds }
                                        )
                                        toListId -> list.copy(tasks = list.tasks.filterNot { it.id in movingIds })
                                        else -> list
                                    }
                                },
                                infoMessage = failedWriteMessage(error, "Couldn't move \"${task.title}\".")
                            )
                        }
                    }
                )
            }
        }
    }

    fun deleteTask(task: Task) {
        viewModelScope.launch {
            val taskListId = _uiState.value.taskLists
                .firstOrNull { tl -> tl.tasks.any { it.id == task.id } }
                ?.taskList?.id ?: return@launch
            tasksRepository.deleteTask(taskListId, task.id).onSuccess {
                // A tick still waiting on a task deleted here must not be reported later as "deleted elsewhere".
                purchaseTickQueue.removeTask(task.id)
                offerUndo(PhoneUndoState(task, taskListId, kind = PhoneUndoKind.DELETE))
                refreshTaskListsWithIndicator()
            }.onFailure { error ->
                // Shown as a snackbar, so it appears on whichever tab the delete was made from.
                _uiState.value = _uiState.value.copy(
                    infoMessage = failedWriteMessage(error, "Couldn't delete \"${task.title}\".")
                )
            }
        }
    }

    fun showVoiceSheet() {
        if (!isOnline.value) {
            _uiState.value = _uiState.value.copy(
                error = "No internet connection — voice input requires network access."
            )
            return
        }
        _uiState.value = _uiState.value.copy(showVoiceSheet = true)
        // Whatever the day planner borrowed last time goes back before a normal capture starts.
        returnRecognizerToVoiceParser()
        // Immediately start listening — no redundant "Start Listening" tap
        voiceParsingCoordinator.cancelParse()
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.startListening()
    }

    fun hideVoiceSheet() {
        abandonRunningVoiceSave()
        voiceParsingCoordinator.cancelParse()
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.cancel()
        _uiState.value = _uiState.value.copy(showVoiceSheet = false)
    }

    fun startVoiceInput() {
        if (!isOnline.value) {
            _uiState.value = _uiState.value.copy(
                error = "No internet connection — voice input requires network access."
            )
            return
        }
        voiceCaptureManager.startListening()
    }

    fun stopVoiceInput() {
        voiceCaptureManager.stopListening()
    }

    fun retryVoiceParse() {
        voiceParsingCoordinator.retryLastParse()
    }

    fun cancelVoiceInput() {
        abandonRunningVoiceSave()
        voiceParsingCoordinator.cancelParse()
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.cancel()
    }

    /**
     * The app left the screen while the phone was listening. Ends the session at once, which
     * also unmutes the ringer, alarm and notification streams, and gives the recognizer back to
     * the voice parser in case the day planner had borrowed it.
     */
    fun cancelListeningWhenAppStops() {
        if (voiceCaptureManager.state.value !is VoiceInputState.Listening) return
        cancelVoiceInput()
        returnRecognizerToVoiceParser()
    }

    fun dismissVoiceError() {
        // A Retry may still be parsing; without this its draft would appear after the dismiss.
        voiceParsingCoordinator.cancelParse()
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.resetToIdle()
    }

    /** Switches the draft's suggested new list on or off. */
    fun toggleVoiceNewListOffer() {
        voiceCaptureManager.toggleNewListOffer()
    }

    /** Titles typed over on the voice sheet, keyed by task index, put into the draft. */
    fun editVoiceTaskTitles(edits: Map<Int, String>) {
        voiceCaptureManager.editTaskTitles(edits)
    }

    /**
     * "Save and plan my day" on the voice sheet: saves the draft exactly as the plain save does,
     * then, only if everything saved, refreshes the lists and opens the planner sheet for the new
     * tasks. Offered for an add with at least two items for today (see [offersSaveAndPlan]). The
     * planner sheet asks for calendar access itself when it is missing.
     */
    fun confirmVoiceTasksAndPlan(overrideListId: String? = null) {
        val voicePreview = voiceCaptureManager.state.value as? VoiceInputState.Preview ?: return
        if (!offersSaveAndPlan(voicePreview.response, LocalDate.now())) return
        startVoiceSave(overrideListId = overrideListId, planAfter = true)
    }

    fun confirmVoiceTasks(overrideListId: String? = null) = startVoiceSave(overrideListId, planAfter = false)

    private fun startVoiceSave(overrideListId: String?, planAfter: Boolean) {
        val voicePreview = voiceCaptureManager.state.value as? VoiceInputState.Preview ?: return
        val response = voicePreview.response
        val addOptions = buildVoiceAddOptions(
            lists = _uiState.value.taskLists,
            onScreenListId = null,
            overrideListId = overrideListId,
            // Read at confirm time: access may have been granted from the draft itself.
            calendarAvailable = authManager.hasCalendarScope(),
            calendarId = plannerCalendarId()
        )
        // Leave Preview before the first API call, so a second tap cannot save everything twice.
        voiceCaptureManager.setProcessing()

        voiceSaveRunning = true
        voiceSaveAbandoned = false
        viewModelScope.launch {
            try {
                runVoiceSave(response, addOptions, planAfter)
            } finally {
                voiceSaveRunning = false
                voiceSaveAbandoned = false
            }
        }
    }

    /**
     * True while a confirmed voice command is being saved. A save cannot be stopped half way
     * (what Google already has cannot be taken back), so Cancel or a swipe during it only marks
     * it [voiceSaveAbandoned]: it finishes, and says how it went in a snackbar, or opens a draft of
     * what did not save, instead of acting on a sheet he has already left.
     */
    private var voiceSaveRunning = false
    private var voiceSaveAbandoned = false

    private fun abandonRunningVoiceSave() {
        if (voiceSaveRunning) voiceSaveAbandoned = true
    }

    /** The command saved: closes the sheet, or says so in a snackbar if he left it during the save. */
    private fun finishVoiceSave(response: ParsedVoiceResponse) {
        if (!voiceSaveAbandoned) {
            finishVoiceCommand()
            return
        }
        refreshTaskListsWithIndicator()
        val message = voiceFinishedAfterCancelMessage(response.intent, response.tasks.firstOrNull()?.dueDate)
        // A warning already waiting (the next copy of a repeating task) is the more useful line.
        _uiState.update { if (it.infoMessage == null) it.copy(infoMessage = message) else it }
    }

    /** The command failed: an error on the sheet, or a snackbar if he left the sheet during the save. */
    private fun voiceSaveFailed(message: String) {
        if (!voiceSaveAbandoned) {
            voiceCaptureManager.setError(message)
        } else {
            _uiState.update { it.copy(infoMessage = message) }
        }
    }

    /** The one task the last voice add saved, for a follow-up amendment. */
    private val lastSavedVoiceTask = LastSavedVoiceTask()

    private suspend fun runVoiceSave(
        response: ParsedVoiceResponse,
        addOptions: VoiceAddOptions,
        planAfter: Boolean = false
    ) {
        // Only an amendment may change the task the last add saved; anything else forgets it.
        if (response.intent != VoiceIntent.ADD && response.intent != VoiceIntent.AMEND) {
            lastSavedVoiceTask.clear()
        }
        when (response.intent) {
            VoiceIntent.ADD -> {
                val summary = VoiceAddSummary()
                val outcome = voiceCommandExecutor.add(response, addOptions, summary)
                lastSavedVoiceTask.set(
                    if (outcome == VoiceOutcome.Done) LastSavedVoiceTask.from(summary) else null
                )
                when (outcome) {
                    // "Save and plan my day" goes on only when everything saved and he is still
                    // on the sheet. The sheet stays on its saving step until the planner opens.
                    VoiceOutcome.Done -> if (planAfter && plansAfterSave(outcome, leftTheDraft = voiceSaveAbandoned)) {
                        planJustSavedTasks(response, summary, eventsOnCalendar = addOptions.calendarAvailable)
                    } else {
                        finishVoiceSave(response)
                    }
                    VoiceOutcome.NothingToDo -> voiceSaveFailed(
                        "Nothing was saved — your task lists haven't loaded yet"
                    )
                    is VoiceOutcome.Failed -> {
                        if (outcome.unsaved.isEmpty()) {
                            // Every task saved; only a new list could not be made.
                            finishVoiceSave(response)
                        } else {
                            // The unsaved tasks come back as a draft, so the next tap retries
                            // just those. Where depends on whether he is still on the sheet.
                            refreshTaskListsWithIndicator()
                            val total = response.tasks.count { it.title.isNotBlank() }
                            val retryDraft = response.copy(
                                tasks = outcome.unsaved,
                                clarification = "Couldn't save ${outcome.unsaved.size} of $total — tap to try again"
                            )
                            when (placeUnsavedVoiceItems(voiceSaveAbandoned, voiceCaptureManager.state.value)) {
                                UnsavedPlacement.STAY_ON_SHEET -> voiceCaptureManager.showPreview(retryDraft)
                                UnsavedPlacement.REOPEN_DRAFT -> {
                                    _uiState.update { it.copy(showVoiceSheet = true) }
                                    voiceCaptureManager.showPreview(retryDraft)
                                }
                                UnsavedPlacement.SNACKBAR -> _uiState.update {
                                    it.copy(infoMessage = voiceUnsavedMessage(outcome.unsaved.map { task -> task.title }, total))
                                }
                            }
                        }
                    }
                }
            }

            VoiceIntent.COMPLETE -> {
                val target = voiceCommandExecutor.resolveTarget(response, ::findTaskListId)
                    ?: run {
                        voiceSaveFailed("Couldn't tell which task you meant — try its name again")
                        return
                    }
                val task = _uiState.value.taskLists.asSequence()
                    .flatMap { it.tasks.asSequence() }
                    .firstOrNull { it.id == target.taskId }
                voiceCommandExecutor.complete(target, task).fold(
                    onSuccess = { completion ->
                        if (completion.nextCopyError != null && task != null) {
                            _uiState.value = _uiState.value.copy(infoMessage = nextCopyFailedMessage(task))
                        }
                        finishVoiceSave(response)
                    },
                    onFailure = { voiceSaveFailed("Failed to complete task") }
                )
            }

            VoiceIntent.DELETE -> {
                val target = voiceCommandExecutor.resolveTarget(response, ::findTaskListId)
                    ?: run {
                        voiceSaveFailed("Couldn't tell which task you meant — try its name again")
                        return
                    }
                // Kept from before the delete, so Undo can make it again.
                val deleted = findTask(target.taskId)
                when (voiceCommandExecutor.delete(target)) {
                    is VoiceOutcome.Failed -> voiceSaveFailed("Failed to delete task")
                    else -> {
                        finishVoiceSave(response)
                        if (deleted != null) {
                            offerUndo(PhoneUndoState(deleted, target.taskListId, kind = PhoneUndoKind.DELETE))
                        }
                    }
                }
            }

            VoiceIntent.RESCHEDULE -> {
                // Same write as the wall's reschedule, through the shared executor.
                val target = voiceCommandExecutor.resolveTarget(response, ::findTaskListId)
                    ?: run {
                        voiceSaveFailed("Couldn't tell which task you meant — try its name again")
                        return
                    }
                val dueDate = response.tasks.firstOrNull()?.dueDate
                // The task before the move, so Undo can put its old due date back.
                val before = findTask(target.taskId)
                when (voiceCommandExecutor.reschedule(target, dueDate)) {
                    is VoiceOutcome.Failed -> voiceSaveFailed("Failed to reschedule task")
                    else -> {
                        val leftTheSheet = voiceSaveAbandoned
                        finishVoiceSave(response)
                        when {
                            before != null -> offerUndo(
                                PhoneUndoState(before, target.taskListId, kind = PhoneUndoKind.RESCHEDULE),
                                rescheduleMessage = voiceRescheduleMessage(dueDate)
                            )
                            !leftTheSheet -> _uiState.update { it.copy(infoMessage = voiceRescheduleMessage(dueDate)) }
                        }
                    }
                }
            }

            VoiceIntent.QUERY -> {
                // The same one-line answer the wall gives, in the snackbar, as the phone's other
                // results are.
                val answer = pendingTasksSummary(_uiState.value.taskLists, LocalDate.now())
                closeVoiceSheet()
                _uiState.update { it.copy(infoMessage = answer) }
            }

            VoiceIntent.AMEND -> {
                val outcome = voiceCommandExecutor.amend(
                    response,
                    addOptions,
                    lastSaved = lastSavedVoiceTask.current(),
                    onSaved = lastSavedVoiceTask::set
                )
                when (outcome) {
                    is VoiceOutcome.Done -> finishVoiceSave(response)
                    is VoiceOutcome.Failed -> voiceSaveFailed("Failed to save task")
                    is VoiceOutcome.NothingToDo -> voiceSaveFailed("Nothing was saved — try again")
                }
            }

            VoiceIntent.DAY_PLAN -> {
                // Normally handed to the planner as soon as the parse returns (see init);
                // this covers a confirm that gets here first.
                val transcript = response.rawTranscript
                closeVoiceSheet()
                startPlanFromTranscript(transcript)
            }
        }
    }

    // ── Day planner ────────────────────────────────────────────────────

    /** "Plan my day" on the Today tab: opens the planner sheet and listens for what to fit in. */
    fun openDayPlanner() {
        if (!isOnline.value) {
            _uiState.update { it.copy(error = "No internet connection — day planning requires network access.") }
            return
        }
        _uiState.update { it.copy(showDayPlanSheet = true, dayPlanNotice = null) }
        if (dayOrganizerCoordinator.state.value !is DayOrganizerState.Idle) return
        pendingPlanTranscript = null
        pendingPlanJustSaved = emptyList()
        pendingPlanTargetDate = null
        if (!authManager.hasCalendarScope()) {
            _uiState.update { it.copy(dayPlanNeedsCalendar = true) }
            return
        }
        listenForPlanRequest()
    }

    private fun listenForPlanRequest() {
        listenForDayPlannerReply { text -> startPlanFromTranscript(text) }
    }

    /**
     * The planner step of "Save and plan my day", reached only when everything saved. The sheet
     * stays on its saving step while the lists reload, so the planner sees the new tasks; it is
     * also shown them first, with their real ids, so each block links to its task. If he left the
     * sheet during the save, nothing opens and a snackbar says it saved.
     */
    private suspend fun planJustSavedTasks(
        response: ParsedVoiceResponse,
        summary: VoiceAddSummary,
        eventsOnCalendar: Boolean
    ) {
        if (_uiState.value.sessionReady && !voiceSaveAbandoned) {
            refreshTodaySchedule()
            _uiState.update { it.copy(isSyncing = true, error = null) }
            applyTaskLoad(loadTaskLists())
        }
        if (voiceSaveAbandoned) {
            finishVoiceSave(response)
            return
        }
        closeVoiceSheet()
        startPlanFromTranscript(
            transcript = saveAndPlanRequestText(response, LocalDate.now(), eventsOnCalendar),
            justSaved = summary.savedTasks.toList(),
            // The request text names the saved items, which may say "tomorrow"; it plans today.
            targetDate = LocalDate.now()
        )
    }

    /** Hands spoken words to the shared planner, or first asks for calendar access. */
    private fun startPlanFromTranscript(
        transcript: String,
        justSaved: List<ExistingTaskRef> = emptyList(),
        targetDate: LocalDate? = null
    ) {
        _uiState.update { it.copy(showDayPlanSheet = true, dayPlanNotice = null) }
        if (!authManager.hasCalendarScope()) {
            pendingPlanTranscript = transcript
            pendingPlanJustSaved = justSaved
            pendingPlanTargetDate = targetDate
            _uiState.update { it.copy(dayPlanNeedsCalendar = true) }
            return
        }
        pendingPlanTranscript = null
        pendingPlanJustSaved = emptyList()
        pendingPlanTargetDate = null
        _uiState.update { it.copy(dayPlanNeedsCalendar = false) }
        dayOrganizerCoordinator.generatePlan(
            transcription = transcript,
            scope = viewModelScope,
            listProvider = {
                _uiState.value.taskLists.map { ExistingListRef(id = it.taskList.id, title = it.taskList.title) }
            },
            // Tasks due today, and any just saved, first, so the cap cannot cut them off.
            taskProvider = { date -> dayPlanTaskRefs(_uiState.value.taskLists, date, justSaved) },
            // A calendar that could not be read stops the planner with a choice, not a day it takes for free.
            eventsProvider = { date ->
                plannerEventLines(fetchEventsOn(date).getOrElse { throw CalendarReadFailed(it) })
            },
            selectedCalendarId = plannerCalendarId(),
            weatherProvider = { date -> weatherNameFor(date) },
            wakeHour = wakeHour,
            sleepHour = sleepHour,
            energyProfile = energyProfile,
            purchaseContext = dayPlanPurchaseContext(_uiState.value.taskLists),
            targetDate = targetDate
        )
    }

    /**
     * Called with the current calendar access, and again when it changes. Loads or clears the
     * Today tab's schedule, and picks up a plan that was waiting for access.
     */
    fun onCalendarAccessChanged(available: Boolean) {
        if (!available) {
            _uiState.update { it.copy(todayEvents = emptyList()) }
            return
        }
        refreshTodaySchedule()
        resumePlanAfterCalendarGrant()
    }

    /**
     * Picks up a plan that asked for calendar access. Waits until the session is ready, because
     * the wall's view model is still loading and setting up the calendar right after a grant;
     * [setSessionReady] calls this again when that finishes.
     */
    private fun resumePlanAfterCalendarGrant() {
        val state = _uiState.value
        if (!state.sessionReady || !authManager.hasCalendarScope()) return
        if (state.showDayPlanSheet && state.dayPlanNeedsCalendar) {
            _uiState.update { it.copy(dayPlanNeedsCalendar = false) }
            val waiting = pendingPlanTranscript
            if (waiting != null) startPlanFromTranscript(waiting, pendingPlanJustSaved, pendingPlanTargetDate) else listenForPlanRequest()
        }
    }

    /** Listens again for whatever the planner is waiting on: the request, the answer or a change. */
    fun listenAgainForDayPlan() {
        if (voiceCaptureManager.state.value is VoiceInputState.Error) voiceCaptureManager.resetToIdle()
        when (dayOrganizerCoordinator.state.value) {
            is DayOrganizerState.AwaitingAnswer -> answerDayPlanQuestion()
            is DayOrganizerState.PlanReady -> adjustDayPlan()
            DayOrganizerState.Idle -> listenForPlanRequest()
            else -> Unit
        }
    }

    /** Mic on the question: the spoken answer goes to the planner. */
    fun answerDayPlanQuestion() {
        if (dayOrganizerCoordinator.state.value !is DayOrganizerState.AwaitingAnswer) return
        listenForDayPlannerReply { text -> dayOrganizerCoordinator.answerQuestion(text) }
    }

    /** "Just plan it": skips the question and lets Claude plan on its best guess. */
    fun planDayWithoutAnswer() {
        _uiState.update { it.copy(dayPlanNotice = null) }
        dayOrganizerCoordinator.planWithoutAnswer()
    }

    /** Mic on the plan: the spoken change goes to the planner as an adjustment. */
    fun adjustDayPlan() {
        if (dayOrganizerCoordinator.state.value !is DayOrganizerState.PlanReady) return
        listenForDayPlannerReply { text -> dayOrganizerCoordinator.adjustPlan(text) }
    }

    /** The first tap on a planned block marks it; a second tap on the same block removes it. */
    fun tapDayPlanBlock(index: Int) {
        val state = dayOrganizerCoordinator.state.value as? DayOrganizerState.PlanReady ?: return
        val block = state.plan.blocks.getOrNull(index) ?: return
        if (block.isExistingEvent) return
        if (state.pendingRemoveIndex == index) {
            dayOrganizerCoordinator.confirmRemoveBlock(index)
        } else {
            dayOrganizerCoordinator.setPendingRemove(index)
        }
    }

    /** Writes the planned blocks to the chosen calendar, closes the sheet and offers Undo. */
    fun acceptDayPlan() {
        viewModelScope.launch {
            dayOrganizerCoordinator.acceptPlan().onSuccess { offerPlanUndo() }
            // A partial success stays on the sheet so the failed blocks can be tried again.
            if (dayOrganizerCoordinator.state.value is DayOrganizerState.Idle) closeDayPlanSheet()
            refreshTodaySchedule()
        }
    }

    fun retryFailedDayPlanBlocks() {
        val state = dayOrganizerCoordinator.state.value as? DayOrganizerState.PartialSuccess ?: return
        writeDayPlanBlocks(state.failedBlocks)
    }

    private fun writeDayPlanBlocks(blocks: List<PlanBlock>) {
        viewModelScope.launch {
            dayOrganizerCoordinator.retryFailedBlocks(blocks).onSuccess { offerPlanUndo() }
            if (dayOrganizerCoordinator.state.value is DayOrganizerState.Idle) closeDayPlanSheet()
            refreshTodaySchedule()
        }
    }

    /** Opens the 8-second undo for every event the plan wrote. */
    private fun offerPlanUndo() {
        val ids = dayOrganizerCoordinator.getLastCreatedEventIds()
        if (ids.isEmpty()) return
        planUndo = PhonePlanUndo(ids, dayOrganizerCoordinator.getTargetCalendarId())
        _uiState.update { it.copy(planUndoCount = ids.size) }
        planUndoTimeoutJob?.cancel()
        planUndoTimeoutJob = viewModelScope.launch {
            delay(PLAN_UNDO_TIMEOUT_MS)
            planUndo = null
            _uiState.update { it.copy(planUndoCount = null) }
        }
    }

    /**
     * Undo on the snackbar: deletes the events the accepted plan wrote and says what really
     * happened. If some could not be removed, one more try is offered for just those; a second
     * failure is reported and not offered again.
     */
    fun undoDayPlan() {
        val undo = planUndo ?: return
        planUndoTimeoutJob?.cancel()
        planUndo = null
        _uiState.update { it.copy(planUndoCount = null, planUndoRetryMessage = null) }
        viewModelScope.launch {
            val outcome = deletePlanEvents(calendarRepository, undo.calendarId, undo.eventIds)
            when {
                outcome.allRemoved ->
                    _uiState.update { it.copy(infoMessage = outcome.message()) }
                undo.isRetry ->
                    _uiState.update { it.copy(infoMessage = outcome.stillThereMessage()) }
                else -> {
                    planUndo = PhonePlanUndo(outcome.failedIds, undo.calendarId, isRetry = true)
                    _uiState.update { it.copy(planUndoRetryMessage = outcome.message()) }
                    planUndoTimeoutJob?.cancel()
                    planUndoTimeoutJob = viewModelScope.launch {
                        delay(PLAN_UNDO_TIMEOUT_MS)
                        planUndo = null
                        _uiState.update { it.copy(planUndoRetryMessage = null) }
                    }
                }
            }
            refreshTodaySchedule()
        }
    }

    /** "Try again" on the calendar card: reads the calendar and plans again. */
    fun retryDayPlanStep() {
        dayOrganizerCoordinator.retryFailedStep()
    }

    /**
     * "Try again" on the planner's error card, the wall's Retry. It repeats only the step that
     * failed, so a plan that already exists is kept: a failed calendar write writes again, a
     * failed request is sent again. Only an error with nothing to repeat starts over by voice.
     */
    fun retryDayPlan() {
        val failed = dayOrganizerCoordinator.state.value as? DayOrganizerState.Error
        if (failed == null || !failed.canRetry || failed.retry == PlannerRetry.LISTEN_AGAIN) {
            startDayPlanOver()
            return
        }
        _uiState.update { it.copy(dayPlanNotice = null) }
        when (failed.retry) {
            PlannerRetry.WRITE_EVENTS -> acceptDayPlan()
            PlannerRetry.WRITE_FAILED_BLOCKS -> writeDayPlanBlocks(failed.failedBlocks)
            else -> dayOrganizerCoordinator.retryFailedStep()
        }
    }

    /** "Plan anyway" on the calendar card: plans without today's events. */
    fun planDayAnyway() {
        dayOrganizerCoordinator.planAnyway()
    }

    /** "Start over" after a planner error: forgets the conversation and listens again. */
    fun startDayPlanOver() {
        dayOrganizerCoordinator.cancel()
        _uiState.update { it.copy(dayPlanNotice = null) }
        listenAgainForDayPlan()
    }

    /** Cancel, Close or a swipe down: drops the plan and gives the recognizer back to the voice parser. */
    fun cancelDayPlan() {
        dayOrganizerCoordinator.cancel()
        voiceCaptureManager.cancel()
        returnRecognizerToVoiceParser()
        closeDayPlanSheet()
    }

    /**
     * Cancel on the planner's listening screen while a plan or question is waiting: stops the
     * listen and goes back to what was on the sheet, instead of dropping the plan.
     */
    fun cancelDayPlanListening() {
        voiceCaptureManager.cancel()
        returnRecognizerToVoiceParser()
    }

    private fun closeDayPlanSheet() {
        // Accept, Cancel, Close or a swipe: whatever the planner last borrowed goes back.
        returnRecognizerToVoiceParser()
        pendingPlanTranscript = null
        pendingPlanJustSaved = emptyList()
        pendingPlanTargetDate = null
        _uiState.update { it.copy(showDayPlanSheet = false, dayPlanNeedsCalendar = false, dayPlanNotice = null) }
    }

    /**
     * Listens once and hands the words to [onText] instead of the voice parser, then gives the
     * recognizer back to the parser. The same hand-off the wall uses for answers and changes.
     */
    private fun listenForDayPlannerReply(onText: (String) -> Unit) {
        if (!isOnline.value) {
            _uiState.update { it.copy(dayPlanNotice = "No internet connection — try again when you're online.") }
            return
        }
        val voice = voiceCaptureManager.state.value
        if (voice is VoiceInputState.Listening || voice is VoiceInputState.Processing) return
        _uiState.update { it.copy(dayPlanNotice = null) }
        voiceParsingCoordinator.cancelParse()
        voiceParsingCoordinator.clearMetadata()
        plannerHasRecognizer = true
        voiceCaptureManager.rawResultCallback = { rawText ->
            returnRecognizerToVoiceParser()
            voiceCaptureManager.resetToIdle()
            onText(rawText)
        }
        voiceCaptureManager.startListening()
    }

    /**
     * Today's events from the calendar chosen in Settings (the one plans are written to), else
     * primary, or an empty list without calendar access. This matches the wall, which reads
     * only its selected calendar.
     */
    private suspend fun fetchTodayEvents(): Result<List<CalendarEvent>> = fetchEventsOn(LocalDate.now())

    /** The events of [date] from the same calendar; the day planner reads the day it plans. */
    private suspend fun fetchEventsOn(date: LocalDate): Result<List<CalendarEvent>> {
        if (!authManager.hasCalendarScope()) return Result.success(emptyList())
        return calendarRepository.getEventsForDateRange(date, date, plannerCalendarId())
            .map { it[date].orEmpty() }
    }

    /** Reloads the Today tab's schedule. A failed load keeps what is showing. */
    fun refreshTodaySchedule() {
        viewModelScope.launch {
            fetchTodayEvents().onSuccess { events -> _uiState.update { it.copy(todayEvents = events) } }
        }
    }

    /** Clears the voice state and closes the sheet, without reloading the lists. */
    private fun closeVoiceSheet() {
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.resetToIdle()
        _uiState.update { it.copy(showVoiceSheet = false) }
    }

    private fun finishVoiceCommand() {
        closeVoiceSheet()
        refreshTaskListsWithIndicator()
    }

    private fun findTaskListId(taskId: String): String? {
        return _uiState.value.taskLists
            .firstOrNull { list -> list.tasks.any { it.id == taskId } }
            ?.taskList?.id
    }

    private fun findTask(taskId: String): Task? =
        _uiState.value.taskLists.asSequence()
            .flatMap { it.tasks.asSequence() }
            .firstOrNull { it.id == taskId }

    private fun resolveKnownTaskListId(candidateId: String?): String? {
        return candidateId?.takeIf { id ->
            _uiState.value.taskLists.any { it.taskList.id == id }
        }
    }

    fun validateAndSaveClaudeKey(rawKey: String) {
        val key = rawKey.trim()
        if (key.isBlank()) {
            _uiState.value = _uiState.value.copy(error = "Claude key cannot be blank")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isValidatingKey = true, error = null, infoMessage = null)
            val validation = claudeRepository.validateApiKey(key)
            validation.fold(
                onSuccess = {
                    claudeKeyStore.setApiKey(key)
                    _uiState.value = _uiState.value.copy(
                        isValidatingKey = false,
                        claudeKeyPresent = true,
                        infoMessage = "Claude key saved"
                    )
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        isValidatingKey = false,
                        claudeKeyPresent = claudeKeyStore.hasApiKey(),
                        error = "Claude key validation failed: ${error.message ?: error.javaClass.simpleName}"
                    )
                }
            )
        }
    }

    fun clearClaudeKey() {
        claudeKeyStore.clearApiKey()
        _uiState.value = _uiState.value.copy(
            claudeKeyPresent = false,
            infoMessage = "Claude key removed"
        )
    }

    fun parseCapturedImage(imageBytes: ByteArray, pendingCaptureId: String? = null) {
        if (!_uiState.value.sessionReady) return

        val apiKey = claudeKeyStore.getApiKey()
        if (apiKey.isNullOrBlank()) {
            _uiState.value = _uiState.value.copy(
                error = "Add a Claude API key in settings before scanning",
                claudeKeyPresent = false
            )
            return
        }

        viewModelScope.launch {
            activePendingCaptureId = pendingCaptureId
            lastCapturedImageBytes = imageBytes
            _uiState.value = _uiState.value.copy(isParsingCapture = true, error = null, infoMessage = null)
            val existingLists = _uiState.value.taskLists.map { ExistingListRef(it.taskList.id, it.taskList.title) }
            val parseResult = claudeRepository.parseCapture(
                apiKey = apiKey,
                imageJpegBytes = imageBytes,
                existingLists = existingLists
            )

            parseResult.fold(
                onSuccess = { parsed ->
                    pendingCaptureId?.let { pendingCaptureStore.updateError(it, null) }
                    _uiState.value = _uiState.value.copy(
                        parsedCapture = parsed,
                        isParsingCapture = false
                    )
                },
                onFailure = { error ->
                    pendingCaptureId?.let { pendingCaptureStore.updateError(it, error.message) }
                    loadPendingCaptures()
                    _uiState.value = _uiState.value.copy(
                        isParsingCapture = false,
                        error = "Failed to parse capture: ${error.message ?: error.javaClass.simpleName}"
                    )
                }
            )
        }
    }

    fun saveLastCaptureForRetry() {
        val bytes = lastCapturedImageBytes ?: return
        val saved = pendingCaptureStore.saveCapture(bytes)
        saved.fold(
            onSuccess = {
                loadPendingCaptures()
                _uiState.value = _uiState.value.copy(
                    error = null,
                    infoMessage = "Saved for retry later"
                )
                lastCapturedImageBytes = null
            },
            onFailure = { error ->
                _uiState.value = _uiState.value.copy(
                    error = "Failed to save pending capture: ${error.message ?: error.javaClass.simpleName}"
                )
            }
        )
    }

    fun retryPendingCapture(recordId: String) {
        val bytes = pendingCaptureStore.readCaptureBytes(recordId)
        bytes.fold(
            onSuccess = { image ->
                _uiState.value = _uiState.value.copy(error = null)
                parseCapturedImage(image, pendingCaptureId = recordId)
            },
            onFailure = { error ->
                _uiState.value = _uiState.value.copy(
                    error = "Failed to read pending capture: ${error.message ?: error.javaClass.simpleName}"
                )
            }
        )
    }

    fun removePendingCapture(recordId: String) {
        pendingCaptureStore.removeCapture(recordId)
        loadPendingCaptures()
    }

    fun dismissParsedCapture() {
        _uiState.value = _uiState.value.copy(parsedCapture = null, error = null, isCommittingCapture = false)
        lastCapturedImageBytes = null
    }

    fun updateParsedListName(listLocalId: String, newName: String) {
        val parsed = _uiState.value.parsedCapture ?: return
        val updated = parsed.lists.map { list ->
            if (list.localId == listLocalId) {
                list.copy(name = newName)
            } else {
                list
            }
        }
        _uiState.value = _uiState.value.copy(parsedCapture = parsed.copy(lists = updated))
    }

    fun assignParsedListToExisting(listLocalId: String, existingListId: String?) {
        val parsed = _uiState.value.parsedCapture ?: return
        val taskListNameById = _uiState.value.taskLists.associate { it.taskList.id to it.taskList.title }
        val updated = parsed.lists.map { list ->
            if (list.localId != listLocalId) {
                list
            } else if (existingListId == null) {
                list.copy(target = ListTarget.NEW_LIST, existingListId = null)
            } else {
                list.copy(
                    target = ListTarget.EXISTING,
                    existingListId = existingListId,
                    name = taskListNameById[existingListId] ?: list.name
                )
            }
        }
        _uiState.value = _uiState.value.copy(parsedCapture = parsed.copy(lists = updated))
    }

    fun updateParsedTaskTitle(taskLocalId: String, newTitle: String) {
        val parsed = _uiState.value.parsedCapture ?: return
        val updatedLists = parsed.lists.map { list ->
            list.copy(tasks = list.tasks.mapTasksRecursively { task ->
                if (task.localId == taskLocalId) task.copy(title = newTitle) else task
            })
        }
        _uiState.value = _uiState.value.copy(parsedCapture = parsed.copy(lists = updatedLists))
    }

    fun removeParsedTask(taskLocalId: String) {
        val parsed = _uiState.value.parsedCapture ?: return
        val updatedLists = parsed.lists.map { list ->
            list.copy(tasks = list.tasks.removeTaskRecursively(taskLocalId))
        }.filter { it.tasks.isNotEmpty() }

        _uiState.value = _uiState.value.copy(
            parsedCapture = parsed.copy(lists = updatedLists)
        )
    }

    fun commitParsedCapture() {
        val parsed = _uiState.value.parsedCapture ?: return
        // A list a failed save already made is not in the loaded lists yet; it is named here so
        // trying again saves into it instead of making it a second time.
        val loaded = _uiState.value.taskLists.map { ExistingListRef(it.taskList.id, it.taskList.title) }
        val madeAlready = parsed.lists
            .filter { it.target == ListTarget.EXISTING && it.existingListId != null }
            .map { ExistingListRef(it.existingListId!!, it.name) }
            .filter { made -> loaded.none { it.id == made.id } }
        val existingLists = loaded + madeAlready

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isCommittingCapture = true,
                error = null,
                infoMessage = null
            )
            try {
                val summary = suspendRunCatching {
                    commitOrchestrator.commit(parsed, existingLists)
                }

                summary.fold(
                    onSuccess = { commit ->
                        onCommitSucceeded(commit)
                    },
                    onFailure = { error ->
                        _uiState.value = _uiState.value.copy(
                            isCommittingCapture = false,
                            error = "Couldn't add the tasks. Check your connection and try again."
                        )
                    }
                )
            } finally {
                // However this ends, the "Adding tasks" spinner does not stay on.
                if (_uiState.value.isCommittingCapture) {
                    _uiState.update { it.copy(isCommittingCapture = false) }
                }
            }
        }
    }

    private fun onCommitSucceeded(summary: CaptureCommitSummary) {
        val unsavedCount = countDraftTasks(summary.unsaved)
        val message = photoCommitMessage(
            createdTasks = summary.createdTasksCount,
            createdLists = summary.createdLists.size,
            unsavedTasks = unsavedCount
        )
        if (unsavedCount > 0) {
            // What did not save goes back on the review card, so nothing is lost. The scan stays
            // in the retry store until everything from it is in.
            _uiState.value = _uiState.value.copy(
                isCommittingCapture = false,
                parsedCapture = ParsedCapture(lists = summary.unsaved),
                infoMessage = message
            )
            refreshTaskListsWithIndicator()
            return
        }

        val pendingId = activePendingCaptureId
        if (pendingId != null) {
            pendingCaptureStore.removeCapture(pendingId)
            activePendingCaptureId = null
            loadPendingCaptures()
        }

        _uiState.value = _uiState.value.copy(
            isCommittingCapture = false,
            parsedCapture = null,
            infoMessage = message
        )
        refreshTaskListsWithIndicator()
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(error = null, infoMessage = null)
        lastCapturedImageBytes = null
    }

    private fun loadPendingCaptures() {
        _uiState.value = _uiState.value.copy(
            pendingCaptures = pendingCaptureStore.listPendingCaptures()
        )
    }

    /**
     * What one pass over every list brought back. [allLoaded] is false if any list could not be read.
     * [purchasesCachedAtMillis] is set while the Purchases list in [lists] is the saved copy, not a fresh read.
     */
    private class PhoneTaskLoad(
        val lists: List<TaskListWithTasks>,
        val allLoaded: Boolean,
        val purchasesCachedAtMillis: Long? = null
    )

    /** Success with null: a newer load was started meanwhile, so this answer is dropped. */
    private suspend fun loadTaskLists(): Result<PhoneTaskLoad?> {
        // Waiting purchase ticks are sent on their own, so a slow send never holds the fetch up. The fetch
        // lays the waiting ticks over what Google returns, and a send that finishes first is covered by
        // the in-flight protection (see purchaseTickFlusher).
        viewModelScope.launch { runTickFlush() }
        val ticket = loadGate.begin()
        val changeMark = inFlightChanges.mark()
        val result = suspendRunCatching {
            val hadPurchases = _uiState.value.taskLists.any { it.taskList.isPurchasesList() }
            // The saved Purchases list is only needed when there is none on screen yet.
            val cached = if (hadPurchases) null else withContext(Dispatchers.IO) { purchasesCache.read() }
            // The repository already leaves out the nightly job's log list; this keeps it out whatever repository is behind.
            val lists = tasksRepository.getTaskLists().map { it.withoutLedgerLog() }.getOrElse { error ->
                // Nothing could be read at all. Show the saved Purchases list if there is one.
                if (cached == null) throw error
                if (!loadGate.isLatest(ticket)) return@suspendRunCatching null
                val shown = localWithCachedPurchases(_uiState.value.taskLists, cached.toTaskList())
                return@suspendRunCatching PhoneTaskLoad(
                    lists = buildPhoneLists(
                        fetched = shown.map { FetchedList(it.taskList, null) },
                        local = shown,
                        inFlightIds = inFlightChanges.protectedSince(changeMark),
                        queuedTicks = purchaseTickQueue.wanted()
                    ),
                    allLoaded = false,
                    purchasesCachedAtMillis = cached.savedAtMillis
                )
            }
            val fetched = coroutineScope {
                lists.map { list ->
                    // A list that fails to load has null tasks: it is not the same as an empty list.
                    async { FetchedList(list, tasksRepository.getTasks(list.id).getOrNull()) }
                }
            }.awaitAll()

            // Every good read of the Purchases list is saved, for the next time the phone opens with no signal.
            fetched.firstOrNull { it.taskList.isPurchasesList() && it.tasks != null }?.let { purchases ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        purchasesCache.write(
                            cachedPurchasesOf(
                                TaskListWithTasks(purchases.taskList, purchases.tasks.orEmpty()),
                                System.currentTimeMillis()
                            )
                        )
                    }
                }
            }

            if (!loadGate.isLatest(ticket)) return@suspendRunCatching null
            // No suspension from here to the caller's write, so the screen cannot change between
            // reading it and drawing the merge.
            val before = _uiState.value
            val local = localWithCachedPurchases(before.taskLists, cached?.toTaskList())
            val built = buildPhoneLists(
                fetched,
                local = local,
                inFlightIds = inFlightChanges.protectedSince(changeMark),
                queuedTicks = purchaseTickQueue.wanted()
            )
            val purchasesRead = fetched.any { it.taskList.isPurchasesList() && it.tasks != null }
            PhoneTaskLoad(
                lists = built,
                allLoaded = fetched.all { it.tasks != null },
                purchasesCachedAtMillis = when {
                    purchasesRead || built.none { it.taskList.isPurchasesList() } -> null
                    !hadPurchases -> cached?.savedAtMillis
                    else -> before.purchasesCachedAtMillis
                }
            )
        }
        return if (result.isFailure && !loadGate.isLatest(ticket)) Result.success(null) else result
    }

    override fun onCleared() {
        dayOrganizerCoordinator.cancel()
        voiceParsingCoordinator.destroy()
        voiceCaptureManager.destroy()
        connectivityMonitor.destroy()
    }

    companion object {
        /** How long Undo stays open after a day plan is accepted. */
        private const val PLAN_UNDO_TIMEOUT_MS = 8_000L

        /** How long Undo stays open after a completion, a delete or a move. */
        private const val UNDO_TIMEOUT_MS = 5_000L

        /** Builds the ViewModel from the app-wide [com.example.todowallapp.di.AppContainer]. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as TodoWallApplication).container
                PhoneCaptureViewModel(
                    tasksRepository = container.tasksRepository,
                    claudeRepository = container.claudeCaptureRepository,
                    claudeKeyStore = container.claudeKeyStore,
                    pendingCaptureStore = container.pendingCaptureStore,
                    voiceCaptureManager = container.createVoiceCaptureManager(),
                    connectivityMonitor = container.createConnectivityMonitor(),
                    calendarRepository = container.calendarRepository,
                    authManager = container.authManager,
                    wallSettingsRepository = container.wallSettingsRepository,
                    purchaseTickQueue = container.purchaseTickQueue,
                    purchasesCache = container.purchasesCache,
                    weatherRepository = container.weatherRepository
                )
            }
        }
    }
}

private fun List<ParsedTaskDraft>.mapTasksRecursively(transform: (ParsedTaskDraft) -> ParsedTaskDraft): List<ParsedTaskDraft> {
    return map { task ->
        val transformed = transform(task)
        transformed.copy(
            subtasks = transformed.subtasks.mapTasksRecursively(transform)
        )
    }
}

private fun List<ParsedTaskDraft>.removeTaskRecursively(taskLocalId: String): List<ParsedTaskDraft> {
    return mapNotNull { task ->
        if (task.localId == taskLocalId) {
            null
        } else {
            task.copy(
                subtasks = task.subtasks.removeTaskRecursively(taskLocalId)
            )
        }
    }
}
