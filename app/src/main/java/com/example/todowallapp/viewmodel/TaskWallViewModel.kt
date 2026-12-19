package com.example.todowallapp.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.todowallapp.auth.AuthState
import com.example.todowallapp.auth.AuthManager
import com.example.todowallapp.auth.SignedInAccount
import com.example.todowallapp.auth.isTransientSignInFailure
import com.example.todowallapp.TodoWallApplication
import com.example.todowallapp.capture.DayOrganizerCoordinator
import com.example.todowallapp.capture.CalendarReadFailed
import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.capture.PlannerRetry
import com.example.todowallapp.capture.deletePlanEvents
import com.example.todowallapp.capture.eventCountLabel
import com.example.todowallapp.capture.RescheduleRetryContext
import com.example.todowallapp.capture.buildVoiceAddOptions
import com.example.todowallapp.capture.dayPlanPurchaseContext
import com.example.todowallapp.capture.dayPlanTaskRefs
import com.example.todowallapp.capture.offersSaveAndPlan
import com.example.todowallapp.capture.plansAfterSave
import com.example.todowallapp.capture.saveAndPlanRequestText
import com.example.todowallapp.capture.openVoiceCommandRefs
import com.example.todowallapp.capture.VoiceCommandExecutor
import com.example.todowallapp.capture.completeWithNextCopy
import com.example.todowallapp.capture.undoCompletionWithCopy
import com.example.todowallapp.capture.voiceAddMessage
import com.example.todowallapp.capture.VoiceAddSummary
import com.example.todowallapp.capture.VoiceOutcome
import com.example.todowallapp.capture.VoiceTarget
import com.example.todowallapp.capture.voiceRescheduleMessage
import com.example.todowallapp.capture.VoiceParsingCoordinator
import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.ExistingTaskRef
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.CalendarViewMode
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.PromotionAnchor
import com.example.todowallapp.data.model.PromotionDraft
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.TaskFilter
import com.example.todowallapp.data.model.TaskMetadata
import com.example.todowallapp.data.model.TaskUrgency
import com.example.todowallapp.data.model.isPurchasesList
import com.example.todowallapp.data.model.withoutLedgerLog
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.data.model.ThemeMode
import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.data.model.WeatherCondition
import com.example.todowallapp.data.repository.GoogleCalendarRepository
import com.example.todowallapp.data.repository.GoogleTasksRepository
import com.example.todowallapp.data.repository.PhotoPickState
import com.example.todowallapp.data.repository.PhotoPickingCoordinator
import com.example.todowallapp.data.repository.TasksRepository
import com.example.todowallapp.data.repository.WallPhotoStore
import com.example.todowallapp.data.repository.WeatherRepository
import com.example.todowallapp.data.repository.WallSettingsRepository
import com.example.todowallapp.security.ClaudeKeyStore
import com.example.todowallapp.util.ConnectivityMonitor
import com.example.todowallapp.util.suspendRunCatching
import com.example.todowallapp.voice.VoiceCaptureManager
import com.example.todowallapp.voice.VoiceInputState
import com.google.api.client.googleapis.json.GoogleJsonResponseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * UI State for the Task Wall screen
 */
data class TaskWallUiState(
    val authState: AuthState = AuthState.Loading,
    val tasks: List<Task> = emptyList(),
    val taskLists: List<TaskList> = emptyList(),
    val allTaskLists: List<TaskListWithTasks> = emptyList(),
    val selectedTaskListId: String? = null,
    val selectedTaskListTitle: String = "Tasks",
    val isLoading: Boolean = false,
    val isSyncing: Boolean = false,
    val selectedCalendarDate: LocalDate = LocalDate.now(),
    val selectedCalendarId: String = GoogleCalendarRepository.PRIMARY_CALENDAR_ID,
    val calendars: List<GoogleCalendar> = emptyList(),
    val isCalendarLoading: Boolean = false,
    val calendarError: String? = null,
    val hasCalendarScope: Boolean = false,
    val promotionDraft: PromotionDraft? = null,
    val scheduledTaskEventIds: Map<String, String> = emptyMap(),
    val scheduledTaskTimes: Map<String, LocalDateTime> = emptyMap(),
    /** Which calendar each scheduled task's event is in, by task id (see reconcileScheduledMarks). */
    val scheduledTaskCalendarIds: Map<String, String> = emptyMap(),
    val promotionSuccessMessage: String? = null,
    val error: String? = null,
    val lastSyncTime: LocalDateTime? = null,
    val lastSyncSuccess: Boolean? = null,
    /**
     * Why no tasks are on screen: set when a load failed and there is nothing earlier to show.
     * It is a short sentence in plain words. Null once any load has worked.
     */
    val taskLoadFailure: String? = null,
    /** Shown on the sign-in screen, for example when the saved sign-in was refused. */
    val signInMessage: String? = null,
    val calendarViewMode: CalendarViewMode = CalendarViewMode.MONTH,
    val eventsForRange: Map<LocalDate, List<CalendarEvent>> = emptyMap(),
    val transientMessage: String? = null,
    // Search & filter
    val activeFilters: Set<TaskFilter> = emptySet(),
    val isSearchActive: Boolean = false,
    // Reorder mode
    val reorderModeTaskId: String? = null
)

enum class UndoAction { COMPLETE, DELETE, RESCHEDULE }

data class UndoState(
    val task: Task,
    val taskListId: String,
    val action: UndoAction = UndoAction.COMPLETE,
    /** Counts up with each undo offered, so the wall can tell one completion's toast from the next. */
    val serial: Long = 0L
)

/**
 * ViewModel for the Task Wall screen.
 *
 * Everything it depends on is passed in, so it holds no Context.
 * This ViewModel owns [voiceCaptureManager] and [connectivityMonitor] and releases both in
 * [onCleared].
 */
class TaskWallViewModel(
    private val authManager: AuthManager,
    private val tasksRepository: TasksRepository,
    private val calendarRepository: GoogleCalendarRepository,
    private val claudeKeyStore: ClaudeKeyStore,
    private val claudeCaptureRepository: ClaudeCaptureRepository,
    private val weatherRepository: WeatherRepository?,
    private val settingsRepository: WallSettingsRepository,
    private val voiceCaptureManager: VoiceCaptureManager,
    private val connectivityMonitor: ConnectivityMonitor,
    private val wallPhotoStore: WallPhotoStore,
    private val photoPickingCoordinator: PhotoPickingCoordinator,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TaskWallUiState())

    /** Set once the user picks a calendar view, so the saved view read at start never overrides it. */
    private var calendarViewModeChosen = false
    private val planViewTracker = PlanViewTracker()
    val uiState: StateFlow<TaskWallUiState> = _uiState.asStateFlow()
    val voiceState: StateFlow<VoiceInputState> = voiceCaptureManager.state
    val voiceAmplitude: StateFlow<Float> = voiceCaptureManager.amplitude

    // Undo state
    private val _undoState = MutableStateFlow<UndoState?>(null)
    val undoState: StateFlow<UndoState?> = _undoState.asStateFlow()
    private var undoTimeoutJob: Job? = null
    private var undoSerial = 0L
    // The next occurrence a completion made, by the id of the task completed, so Undo can delete
    // it. Kept only while that completion's Undo is on offer. Touched on the main thread only.
    private val nextCopies = NextCopyLedger()
    // The last failure message from something the user did. A sync does not wipe it; the error
    // badge clears it after 10 s.
    private var actionError: String? = null

    // Connectivity monitoring
    val isOnline: StateFlow<Boolean> = connectivityMonitor.isOnline

    // Settings state
    private val _sleepStartHour = MutableStateFlow(23)
    val sleepStartHour: StateFlow<Int> = _sleepStartHour.asStateFlow()

    private val _sleepEndHour = MutableStateFlow(7)
    val sleepEndHour: StateFlow<Int> = _sleepEndHour.asStateFlow()

    private val _syncIntervalMinutes = MutableStateFlow(5)
    val syncIntervalMinutes: StateFlow<Int> = _syncIntervalMinutes.asStateFlow()

    private val _themeMode = MutableStateFlow(ThemeMode.AUTO)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _lightStartHour = MutableStateFlow(8)
    val lightStartHour: StateFlow<Int> = _lightStartHour.asStateFlow()

    private val _lightEndHour = MutableStateFlow(19)
    val lightEndHour: StateFlow<Int> = _lightEndHour.asStateFlow()

    // Plan Day hint
    private val _hasSeenPlanDayHint = MutableStateFlow(true) // true until the stored value loads, so the hint never flashes
    val hasSeenPlanDayHint: StateFlow<Boolean> = _hasSeenPlanDayHint.asStateFlow()

    // Claude key state (for wall-mode settings)
    private val _claudeKeyPresent = MutableStateFlow(claudeKeyStore.hasApiKey())
    val claudeKeyPresent: StateFlow<Boolean> = _claudeKeyPresent.asStateFlow()

    // Plan undo state
    /** [calendarId] is the calendar the plan's events were created in, so undo deletes from there. */
    data class PlanUndoState(
        val eventCount: Int,
        val eventIds: List<String>,
        val calendarId: String,
        /** Each offer gets its own number, so the focus stop on the toast is told apart from the last one (UndoFocus). */
        val serial: Long = 0L,
        /**
         * True for the one offer to try again after an undo that could not remove every event.
         * [eventIds] are then only the events still on the calendar, and [message] says what happened.
         */
        val isRetry: Boolean = false,
        val message: String? = null
    )
    private var planUndoSerial = 0L
    private val _planUndoState = MutableStateFlow<PlanUndoState?>(null)
    val planUndoState: StateFlow<PlanUndoState?> = _planUndoState.asStateFlow()
    private var planUndoTimeoutJob: Job? = null

    // A short line inside the planner card: an answer that was not heard, a change that failed, the
    // limit on changes. It clears itself, and when the card moves on. Declared up here because
    // init starts collecting before the rest of the class is set up.
    private val _dayPlannerNotice = MutableStateFlow<String?>(null)
    val dayPlannerNotice: StateFlow<String?> = _dayPlannerNotice.asStateFlow()
    private var plannerNoticeJob: Job? = null

    // Recently created event IDs (for highlight animation)
    private val _recentlyCreatedEventIds = MutableStateFlow<Set<String>>(emptySet())
    val recentlyCreatedEventIds: StateFlow<Set<String>> = _recentlyCreatedEventIds.asStateFlow()

    // Energy profile setting
    private val _energyProfile = MutableStateFlow(EnergyProfile.BALANCED)
    val energyProfile: StateFlow<EnergyProfile> = _energyProfile.asStateFlow()

    private val _isValidatingClaudeKey = MutableStateFlow(false)
    val isValidatingClaudeKey: StateFlow<Boolean> = _isValidatingClaudeKey.asStateFlow()

    private val _claudeKeyError = MutableStateFlow<String?>(null)
    val claudeKeyError: StateFlow<String?> = _claudeKeyError.asStateFlow()

    // Daytime photos on the quiet screen. The store deletes old files when a new set is saved, so
    // always read the current list and never hold a File for long.
    val wallPhotos: StateFlow<List<File>> = wallPhotoStore.photos
    val wallPhotosEnabled: StateFlow<Boolean> = settingsRepository.wallPhotosEnabledFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val photoPickState: StateFlow<PhotoPickState> = photoPickingCoordinator.state

    // Weather forecast
    private val _weatherForecast = MutableStateFlow<Map<LocalDate, WeatherCondition>>(emptyMap())
    val weatherForecast: StateFlow<Map<LocalDate, WeatherCondition>> = _weatherForecast.asStateFlow()

    companion object {
        private const val TAG = "TaskWallVM"
        private const val SILENT_SIGN_IN_TIMEOUT_MS = 3_000L
        private const val UNDO_TIMEOUT_MS = 5_000L
        private const val PLAN_UNDO_TIMEOUT_MS = 8_000L
        private const val SYNC_FEEDBACK_CLEAR_MS = 3_000L
        private const val SELECTED_LIST_SAVE_DELAY_MS = 1_000L
        private const val NEW_EVENT_HIGHLIGHT_MS = 3_000L
        private const val TRANSIENT_MESSAGE_MS = 2_000L
        private const val PLANNER_NOTICE_MS = 6_000L
        const val DIDNT_CATCH_MESSAGE = "Didn't catch that. Try again."
        const val PLAN_NEEDS_CALENDAR_MESSAGE = "Day planning requires calendar access. Grant permission in Settings."
        const val CALENDAR_LOAD_FAILED_MESSAGE = "Couldn't load these days."
        private const val PROMOTION_ANCHOR_EXPIRY_MS = 7_200_000L
        private const val SESSION_EXPIRED_MESSAGE = "Session expired. Sign in again."

        /** Builds the ViewModel from the app-wide [com.example.todowallapp.di.AppContainer]. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as TodoWallApplication).container
                TaskWallViewModel(
                    authManager = container.authManager,
                    tasksRepository = container.tasksRepository,
                    calendarRepository = container.calendarRepository,
                    claudeKeyStore = container.claudeKeyStore,
                    claudeCaptureRepository = container.claudeCaptureRepository,
                    weatherRepository = container.weatherRepository,
                    settingsRepository = container.wallSettingsRepository,
                    voiceCaptureManager = container.createVoiceCaptureManager(),
                    connectivityMonitor = container.createConnectivityMonitor(),
                    wallPhotoStore = container.wallPhotoStore,
                    photoPickingCoordinator = container.photoPickingCoordinator
                )
            }
        }
    }

    private var autoSyncJob: Job? = null
    private val refreshMutex = Mutex()
    // A refresh asked for while a sync is running: one more pass runs when that sync ends.
    private val syncRerun = SyncRerun()
    private val consecutiveSyncFailures = AtomicInteger(0)
    private val isReauthenticating = AtomicBoolean(false)
    private val signInMutex = Mutex()
    // Changes the user made that a sync must not overwrite: completions, deletes, priority,
    // recurrence and reorders, from the moment they start saving until a sync that began earlier
    // has landed. See InFlightChanges.
    private val inFlightChanges = InFlightChanges()
    // Saves for one task run one after another, so an Undo clicked while the completion is still
    // saving waits for it instead of racing it to Google.
    private val taskSaves = KeyedMutex()
    // Tasks whose Undo is waiting for the completion save, so that save does not draw them done.
    private val undoWaiting = HashSet<String>()
    // Set when a silent sign-in failed only because Google could not be reached and there is no
    // saved account to carry on with. The next time the network returns, sign-in is tried again.
    private var silentRetryPending = false

    private val voiceParsingCoordinator = VoiceParsingCoordinator(
        voiceCaptureManager, claudeCaptureRepository, claudeKeyStore
    )
    private val voiceCommandExecutor = VoiceCommandExecutor(tasksRepository, calendarRepository)

    private val dayOrganizerCoordinator by lazy {
        DayOrganizerCoordinator(
            claudeCaptureRepository = claudeCaptureRepository,
            claudeKeyStore = claudeKeyStore,
            calendarRepository = calendarRepository
        )
    }

    val dayOrganizerState: StateFlow<DayOrganizerState>
        get() = dayOrganizerCoordinator.state

    // Last sync success tracking
    private var syncFeedbackJob: Job? = null
    private var promotionAnchorExpiryJob: Job? = null
    private var promotionAnchor: PromotionAnchor? = null

    private val promotionTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    init {
        claudeCaptureRepository.latencyCallback = { tag, ms ->
            Log.d(TAG, "ClaudeLatency [$tag] ${ms}ms")
        }
        // Configure voice parsing — all voice input routes through Claude intent classification.
        restoreVoicePipelineCallback()

        loadSettings()
        checkAuthState()
        observeConnectivity()
        observeVoiceState()
        observePlanner()
    }

    /** Sync immediately when connectivity returns; reset exponential backoff. */
    private fun observeConnectivity() {
        viewModelScope.launch {
            var wasOnline = isOnline.value
            isOnline.collect { online ->
                if (online && !wasOnline) {
                    consecutiveSyncFailures.set(0)
                    if (_uiState.value.authState is AuthState.Authenticated) {
                        performRefresh(showSyncIndicator = true)
                    } else if (silentRetryPending) {
                        checkAuthState()
                    }
                }
                wasOnline = online
            }
        }
    }

    /**
     * Re-configure day planning context with current wake/sleep hours.
     * Called both at init (after defaults are set) and at end of loadSettings()
     * once persisted hours have been loaded.
     */
    private fun refreshDayPlanningContext() {
        voiceParsingCoordinator.configureDayPlanningContext(
            calendarEventsProvider = { todaysEventSummaries() },
            weatherSummaryProvider = { todaysWeatherName() },
            wakeHour = _sleepEndHour.value,
            sleepHour = _sleepStartHour.value
        )
    }

    /** Today's events in the calendar the user has selected, as one line each for Claude. */
    private suspend fun todaysEventSummaries(): List<String> = eventSummaries(LocalDate.now())

    /**
     * The events of [date] in the calendar the user has selected, as one line each for Claude. The
     * day planner asks with [mustRead] so a failed read stops it, and it asks for the day it plans.
     */
    private suspend fun eventSummaries(date: LocalDate, mustRead: Boolean = false): List<String> {
        val read = calendarRepository.getEventsForDateRange(
            date, date, _uiState.value.selectedCalendarId
        )
        // The day planner must not take "could not read" for "nothing on that day".
        if (mustRead) read.exceptionOrNull()?.let { throw CalendarReadFailed(it) }
        val events = read.getOrElse { emptyMap() }
        val fmt = DateTimeFormatter.ofPattern("HH:mm")
        return events[date]?.map { event ->
            if (event.isAllDay) "All day ${event.title} (all-day)"
            else {
                val start = event.startDateTime?.toLocalTime()
                val end = event.endDateTime?.toLocalTime()
                "${start?.format(fmt) ?: "?"}-${end?.format(fmt) ?: "?"} ${event.title}"
            }
        } ?: emptyList()
    }

    private fun todaysWeatherName(): String? = weatherNameFor(LocalDate.now())

    /** The forecast's name for [date], or null when the forecast does not reach that day. */
    private fun weatherNameFor(date: LocalDate): String? = _weatherForecast.value[date]?.name

    private fun existingListRefs(): List<ExistingListRef> =
        _uiState.value.taskLists.map { list -> ExistingListRef(id = list.id, title = list.title) }

    /**
     * Open top-level tasks that Claude may match a spoken command against. The cap is high
     * on purpose: a task left out can never be completed, deleted or moved by voice.
     */
    private fun openTaskRefs(): List<ExistingTaskRef> = openVoiceCommandRefs(_uiState.value.allTaskLists)

    /**
     * Load saved settings from DataStore
     */
    private fun loadSettings() {
        // The sleep hours follow the saved values, so a change made in phone mode reaches the
        // wall's screen-off window without a restart.
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { saved ->
                if (_sleepStartHour.value != saved.sleepStartHour || _sleepEndHour.value != saved.sleepEndHour) {
                    _sleepStartHour.value = saved.sleepStartHour
                    _sleepEndHour.value = saved.sleepEndHour
                    refreshDayPlanningContext()
                }
                // A calendar chosen on the phone reaches a running wall. It is applied only if it
                // differs and is still writable, the same path selectCalendar takes, without
                // saving it again.
                val savedId = saved.selectedCalendarId
                val state = _uiState.value
                if (savedId != null && savedId != state.selectedCalendarId &&
                    state.calendars.any { it.id == savedId && it.isWritable }
                ) {
                    _uiState.update { it.copy(selectedCalendarId = savedId) }
                    loadCalendarRangeInternal(_uiState.value.calendarViewMode, _uiState.value.selectedCalendarDate)
                }
            }
        }
        viewModelScope.launch {
            val settings = suspendRunCatching { settingsRepository.load() }
                .getOrElse { error ->
                    Log.e(TAG, "DataStore read failed, using defaults", error)
                    return@launch
                }
            _sleepStartHour.value = settings.sleepStartHour
            _sleepEndHour.value = settings.sleepEndHour
            // Re-configure day planning context with the persisted wake/sleep hours so
            // that the coordinator doesn't use the default values baked in at init time.
            refreshDayPlanningContext()
            _syncIntervalMinutes.value = settings.syncIntervalMinutes
            _themeMode.value = settings.themeMode
            _lightStartHour.value = settings.lightStartHour
            _lightEndHour.value = settings.lightEndHour
            _hasSeenPlanDayHint.value = settings.hasSeenPlanDayHint
            _energyProfile.value = settings.energyProfile

            // The calendar chosen in Settings. Kept only if it is still writable once calendars load.
            settings.selectedCalendarId?.let { savedId ->
                val before = _uiState.value.selectedCalendarId
                _uiState.update { state ->
                    val usable = state.calendars.isEmpty() ||
                        state.calendars.any { it.id == savedId && it.isWritable }
                    if (usable) state.copy(selectedCalendarId = savedId) else state
                }
                if (_uiState.value.selectedCalendarId != before && _uiState.value.hasCalendarScope) {
                    loadCalendarRange(_uiState.value.calendarViewMode, _uiState.value.selectedCalendarDate)
                }
            }

            val selectedCalendarDate = _uiState.value.selectedCalendarDate

            // The saved calendar view is read once, here. A view the user picked before this read
            // finished wins. Nothing else (sync, rotation, a state rebuild) sets the view.
            val savedViewMode = settings.calendarViewMode
            if (!calendarViewModeChosen && savedViewMode != _uiState.value.calendarViewMode) {
                _uiState.update { it.copy(calendarViewMode = savedViewMode) }
                loadCalendarRange(savedViewMode, selectedCalendarDate)
            }
        }
    }

    /**
     * Check if user is already authenticated
     */
    fun checkAuthState() {
        viewModelScope.launch {
            silentRetryPending = false
            _uiState.update { it.copy(authState = AuthState.Loading) }

            if (authManager.isSignedIn()) {
                val account = authManager.getCurrentAccount()
                if (account != null) {
                    onSignedIn(account)
                } else {
                    _uiState.update { it.copy(authState = AuthState.NotAuthenticated) }
                }
            } else {
                // The cached sign-in has expired (or there is none). Try to renew it quietly for a
                // moment, with the spinner showing, instead of flashing the sign-in button.
                val savedAccount = authManager.getCurrentAccount()
                val result = try {
                    withTimeout(SILENT_SIGN_IN_TIMEOUT_MS) { authManager.silentSignIn() }
                } catch (e: TimeoutCancellationException) {
                    Result.failure(e)
                }
                result.fold(
                    onSuccess = { account -> onSignedIn(account) },
                    onFailure = { error ->
                        val network = isTransientSignInFailure(error, isOnline.value)
                        when {
                            // Google could not be reached, not "no". Keep the saved account: the
                            // sync loads what it can, and tries again when the network is back.
                            savedAccount != null && network -> onSignedIn(savedAccount)
                            // No saved account to carry on with. Show sign-in, and try again
                            // by itself when the network returns.
                            network -> {
                                silentRetryPending = true
                                _uiState.update { it.copy(authState = AuthState.NotAuthenticated) }
                            }
                            // Google refused. Say so only if there was a sign-in to lose.
                            else -> _uiState.update { it.copy(
                                authState = AuthState.NotAuthenticated,
                                signInMessage = if (savedAccount != null) SESSION_EXPIRED_MESSAGE else null
                            ) }
                        }
                    }
                )
            }
        }
    }

    /**
     * Handle successful sign-in
     */
    fun onSignedIn(account: SignedInAccount) {
        viewModelScope.launch {
            suspendRunCatching { signInAndLoad(account) }
                .onFailure { error -> handleSignInLoadFailure(error) }
        }
    }

    private suspend fun signInAndLoad(account: SignedInAccount) {
        signInMutex.withLock {
            consecutiveSyncFailures.set(0)
            val currentAccount = authManager.getCurrentAccount()
            val calendarAccount = sequenceOf(account, currentAccount)
                .filterNotNull()
                .firstOrNull { authManager.hasCalendarScope(it) }
            val hasCalendarScope = calendarAccount != null
            _uiState.update { it.copy(
                authState = AuthState.Authenticated(account),
                isLoading = true,
                hasCalendarScope = hasCalendarScope,
                calendarError = null,
                signInMessage = null
            ) }

            // Initialize the repository
            tasksRepository.initialize(account.androidAccount)

            if (calendarAccount != null) {
                calendarRepository.initialize(calendarAccount.androidAccount)
                loadCalendars()
            }

            // Load saved task list preference
            val savedTaskListId = settingsRepository.selectedTaskListId()

            // Load task lists
            loadTaskLists(savedTaskListId)

            if (hasCalendarScope) {
                loadCalendarRange(_uiState.value.calendarViewMode, _uiState.value.selectedCalendarDate)
            } else {
                _uiState.update { it.copy(
                    calendars = emptyList(),
                    eventsForRange = emptyMap(),
                    calendarError = "Calendar access needed - press Enter to grant"
                ) }
            }

            // Weather otherwise waits for the first periodic sync; the repository cache
            // limits real network calls to one per few hours.
            refreshWeather()

            // Start auto-sync
            startAutoSync()
        }
    }

    /**
     * The first load after sign-in threw. An auth error means the sign-in no longer works, so the
     * wall goes to the sign-in screen with a message. Anything else leaves the wall signed in, says
     * the tasks could not be loaded, and keeps the sync timer running so it tries again.
     */
    private fun handleSignInLoadFailure(error: Throwable) {
        Log.e(TAG, "Loading after sign-in failed", error)
        if (isAuthFailure(error)) {
            signOutLocally(SESSION_EXPIRED_MESSAGE)
            return
        }
        val reason = plainLoadFailureReason(error)
        _uiState.update { it.copy(
            isLoading = false,
            lastSyncSuccess = false,
            error = "Couldn't load your tasks. $reason",
            taskLoadFailure = if (it.allTaskLists.isEmpty()) reason else it.taskLoadFailure
        ) }
        startAutoSync()
    }

    /** Back to the sign-in screen without calling Google, showing [message] there if given. */
    private fun signOutLocally(message: String?) {
        autoSyncJob?.cancel()
        _uiState.update { it.copy(
            authState = AuthState.NotAuthenticated,
            isLoading = false,
            isSyncing = false,
            signInMessage = message
        ) }
    }

    /**
     * Load available task lists
     */
    private suspend fun loadTaskLists(preferredTaskListId: String? = null): Boolean {
        val changeMark = inFlightChanges.mark()
        // The repository already leaves out the nightly job's log list; this keeps it out whatever repository is behind.
        val result = tasksRepository.getTaskLists().map { it.withoutLedgerLog() }

        return result.fold(
            onSuccess = { taskLists ->
                val fetch = fetchAllLists(taskLists)
                // The merge and sort run off the main thread. They read the wall as it was at the
                // start, so once back on Main the result is used only if the wall has not changed
                // since; otherwise it is built again right here, with no suspension in between.
                var local = _uiState.value.allTaskLists
                var reorderingTaskId = _uiState.value.reorderModeTaskId
                var protectedIds = inFlightChanges.protectedSince(changeMark)
                val today = LocalDate.now()
                var sortedTaskLists = withContext(Dispatchers.Default) {
                    buildSyncedLists(fetch.lists, local, protectedIds, reorderingTaskId, today)
                }
                if (_uiState.value.allTaskLists !== local ||
                    _uiState.value.reorderModeTaskId != reorderingTaskId ||
                    inFlightChanges.protectedSince(changeMark) != protectedIds
                ) {
                    local = _uiState.value.allTaskLists
                    reorderingTaskId = _uiState.value.reorderModeTaskId
                    protectedIds = inFlightChanges.protectedSince(changeMark)
                    sortedTaskLists = buildSyncedLists(fetch.lists, local, protectedIds, reorderingTaskId, today)
                }

                // The folder on screen now wins over the one read before the fetch started, so a
                // sync that lands after he moved on does not point voice adds at the old folder.
                val selectedId = pickSelectedTaskListId(
                    currentId = _uiState.value.selectedTaskListId,
                    preferredId = preferredTaskListId,
                    lists = sortedTaskLists
                )

                val selectedList = sortedTaskLists.find { it.taskList.id == selectedId }?.taskList
                val selectedTasks = sortedTaskLists.find { it.taskList.id == selectedId }?.tasks.orEmpty()

                // The sync counts as good, and its time is stamped, only when every list loaded.
                val allLoaded = fetch.failures.isEmpty()
                val reason = fetch.failures.firstOrNull()?.let(::plainLoadFailureReason)
                _uiState.update { it.copy(
                    taskLists = sortedTaskLists.map { it.taskList },
                    allTaskLists = sortedTaskLists,
                    selectedTaskListId = selectedId,
                    selectedTaskListTitle = selectedList?.title ?: "Tasks",
                    tasks = selectedTasks,
                    isLoading = false,
                    lastSyncTime = if (allLoaded) LocalDateTime.now() else it.lastSyncTime,
                    lastSyncSuccess = allLoaded,
                    error = if (allLoaded) actionError else "Couldn't update every list. $reason",
                    taskLoadFailure = if (sortedTaskLists.isEmpty() && !allLoaded) reason else null
                ) }
                scheduleSyncFeedbackClear()
                allLoaded
            },
            onFailure = { error ->
                // If this is an auth error, re-throw so performRefresh can attempt re-auth
                if (isAuthFailure(error)) {
                    _uiState.update { it.copy(isLoading = false) }
                    throw error
                }
                val reason = plainLoadFailureReason(error)
                _uiState.update { it.copy(
                    error = "Couldn't load your lists. $reason",
                    isLoading = false,
                    lastSyncSuccess = false,
                    // Only when there is nothing earlier to show; otherwise the old tasks stay.
                    taskLoadFailure = if (it.allTaskLists.isEmpty()) reason else null
                ) }
                scheduleSyncFeedbackClear()
                false
            }
        )
    }

    /** What one pass over every list brought back. A failed list has null tasks. */
    private class TaskFetch(val lists: List<FetchedList>, val failures: List<Throwable>)

    /**
     * Fetches the tasks of every list. A failed list is reported, not turned into an empty one.
     * An auth error is re-thrown for [performRefresh] to catch and renew the sign-in.
     */
    private suspend fun fetchAllLists(taskLists: List<TaskList>): TaskFetch {
        val results = coroutineScope {
            taskLists.map { taskList ->
                async {
                    taskList to tasksRepository.getTasks(taskList.id)
                }
            }
        }.awaitAll()

        // Check if any task fetch failed with an auth error — if so, re-throw for re-auth
        val authError = results.firstNotNullOfOrNull { (_, tasksResult) ->
            tasksResult.exceptionOrNull()?.takeIf { isAuthFailure(it) }
        }
        if (authError != null) throw authError

        return TaskFetch(
            lists = results.map { (taskList, tasksResult) ->
                FetchedList(taskList, tasksResult.getOrNull())
            },
            failures = results.mapNotNull { (_, tasksResult) -> tasksResult.exceptionOrNull() }
        )
    }

    /**
     * Auto-clear sync success indicator after 3 seconds
     */
    private fun scheduleSyncFeedbackClear() {
        syncFeedbackJob?.cancel()
        syncFeedbackJob = viewModelScope.launch {
            delay(SYNC_FEEDBACK_CLEAR_MS)
            // Only clear success feedback; keep failure visible so staleness is apparent
            _uiState.update { state ->
                if (state.lastSyncSuccess == true) state.copy(lastSyncSuccess = null) else state
            }
        }
    }

    /** True when [error] is the 401 kind that a silent re-sign-in can fix. */
    private fun isAuthFailure(error: Throwable): Boolean =
        error is Exception && GoogleTasksRepository.isAuthError(error)

    /**
     * If [error] is an expired-token failure, starts a silent re-sign-in followed by a refresh.
     * Returns true when it did, so the caller shows no error message of its own.
     */
    private suspend fun retryAfterAuthFailure(error: Throwable): Boolean {
        if (!isAuthFailure(error)) return false
        attemptReauthAndRetry { performRefresh(false) }
        return true
    }

    /**
     * Attempt silent re-authentication and retry the failed operation.
     * Uses isReauthenticating flag to prevent re-auth loops.
     *
     * If Google refuses, the wall goes to the sign-in screen with a message. If Google just could
     * not be reached, the wall stays signed in with the data it has: the next sync tick, or the
     * network coming back, tries again.
     *
     * @return true when the sign-in was renewed.
     */
    private suspend fun attemptReauthAndRetry(action: suspend () -> Unit): Boolean {
        if (!isReauthenticating.compareAndSet(false, true)) return false
        try {
            Log.d(TAG, "Auth token expired, attempting silent re-authentication")
            val result = authManager.silentSignIn()
            val failure = result.exceptionOrNull()
            if (failure == null) {
                Log.d(TAG, "Silent re-auth succeeded, retrying operation")
                onSignedIn(result.getOrThrow())
                consecutiveSyncFailures.set(0)
                action()
                return true
            }
            Log.e(TAG, "Silent re-auth failed: ${failure.message}")
            if (isTransientSignInFailure(failure, isOnline.value)) {
                _uiState.update { it.copy(
                    error = "Couldn't reach Google to sign in. Trying again soon.",
                    lastSyncSuccess = false
                ) }
                scheduleSyncFeedbackClear()
            } else {
                signOutLocally(SESSION_EXPIRED_MESSAGE)
            }
            return false
        } finally {
            isReauthenticating.set(false)
        }
    }

    /**
     * Refresh tasks from the API
     */
    fun refresh() {
        viewModelScope.launch {
            performRefresh(showSyncIndicator = true)
        }
    }

    fun refreshWeather() {
        val repo = weatherRepository ?: return
        viewModelScope.launch {
            _weatherForecast.value = repo.getForecast()
        }
    }

    /** Drops the shown forecast (and so the weather tint) at once, e.g. when the key is cleared. */
    fun clearWeather() {
        _weatherForecast.value = emptyMap()
    }

    /**
     * @param queueIfBusy when a sync is already running, remember the request and run one more
     *   pass when it ends. The re-sign-in retry runs inside the sync's own lock and passes false.
     */
    private suspend fun performRefresh(showSyncIndicator: Boolean, queueIfBusy: Boolean = true): Boolean {
        if (_uiState.value.authState !is AuthState.Authenticated) return false

        if (refreshMutex.isLocked) {
            // The running sync may have read the lists before the change that asked for this
            // refresh was saved, so dropping it left a just-saved voice task missing for 5 minutes.
            if (queueIfBusy) syncRerun.request()
            return false
        }

        if (!isOnline.value) {
            if (showSyncIndicator) {
                _uiState.update { it.copy(
                    isSyncing = false,
                    error = "Offline: waiting for connection to sync",
                    lastSyncSuccess = false
                ) }
                scheduleSyncFeedbackClear()
            }
            return false
        }

        return refreshMutex.withLock {
            runPassesWhileRequested(
                rerun = syncRerun,
                maxExtraPasses = 1,
                canRun = { isOnline.value }
            ) { syncPass(showSyncIndicator) }
        }
    }

    /** One locked sync pass, with the sync indicator and the re-sign-in on an expired token. */
    private suspend fun syncPass(showSyncIndicator: Boolean): Boolean {
        if (showSyncIndicator) {
            _uiState.update { it.copy(isSyncing = true) }
        }
        return try {
            suspendRunCatching { syncTasksAndCalendar() }.getOrElse { error ->
                // Auth errors are re-thrown from loadTaskLists/loadTasksForAllLists
                if (isAuthFailure(error)) {
                    Log.w(TAG, "Auth error during sync, attempting re-authentication", error)
                    _uiState.update { it.copy(isSyncing = false) }
                    val renewed = attemptReauthAndRetry {
                        performRefresh(showSyncIndicator, queueIfBusy = false)
                    }
                    if (!renewed) consecutiveSyncFailures.updateAndGet { (it + 1).coerceAtMost(3) }
                } else {
                    consecutiveSyncFailures.updateAndGet { (it + 1).coerceAtMost(3) }
                }
                false
            }
        } finally {
            _uiState.update { it.copy(isSyncing = false) }
        }
    }

    /** One sync pass: tasks and (when granted) calendar in parallel. Returns whether both loaded. */
    private suspend fun syncTasksAndCalendar(): Boolean {
        val selectedTaskListId = _uiState.value.selectedTaskListId
        val selectedCalendarDate = _uiState.value.selectedCalendarDate
        val hasCalendarScope = _uiState.value.hasCalendarScope

        val (tasksLoaded, calendarLoaded) = coroutineScope {
            val tasksDeferred = async { loadTaskLists(selectedTaskListId) }
            val calendarDeferred = async {
                if (hasCalendarScope) {
                    loadCalendarRangeInternal(_uiState.value.calendarViewMode, selectedCalendarDate)
                } else {
                    true
                }
            }
            tasksDeferred.await() to calendarDeferred.await()
        }

        val syncSuccess = tasksLoaded && calendarLoaded
        if (syncSuccess) {
            consecutiveSyncFailures.set(0)
        } else {
            consecutiveSyncFailures.updateAndGet { (it + 1).coerceAtMost(3) }
        }
        // Refresh weather (cache handles throttling — only hits API every 3h)
        if (syncSuccess) refreshWeather()
        return syncSuccess
    }

    /**
     * Select a different task list
     */
    fun selectTaskList(taskListId: String) {
        val selectedListWithTasks = _uiState.value.allTaskLists.find { it.taskList.id == taskListId }
        val taskList = selectedListWithTasks?.taskList
        val tasks = selectedListWithTasks?.tasks.orEmpty()
        val title = taskList?.title ?: "Tasks"

        val current = _uiState.value
        if (current.selectedTaskListId != taskListId ||
            current.selectedTaskListTitle != title ||
            current.tasks !== tasks
        ) {
            _uiState.update { it.copy(
                selectedTaskListId = taskListId,
                selectedTaskListTitle = title,
                tasks = tasks
            ) }
        }

        // Save the preference once the folder has stayed put for a moment, not on every step of
        // the encoder through the folders. The last one is always written.
        if (taskListId == lastSavedTaskListId && selectedListSaveJob == null) return
        selectedListSaveJob?.cancel()
        selectedListSaveJob = viewModelScope.launch {
            delay(SELECTED_LIST_SAVE_DELAY_MS)
            settingsRepository.setSelectedTaskListId(taskListId)
            lastSavedTaskListId = taskListId
            selectedListSaveJob = null
        }
    }

    private var selectedListSaveJob: Job? = null
    private var lastSavedTaskListId: String? = null

    /**
     * Mark a task as completed. A repeating task gets its next occurrence.
     */
    fun completeTask(task: Task) = completeAndRepeat(task, makeNextCopy = true)

    /**
     * Completes [task] through the one shared step ([completeWithNextCopy]) that also makes the
     * next occurrence of a repeating task, and remembers that copy so Undo can delete it.
     * [makeNextCopy] false ends the series ("skip occurrence").
     */
    private fun completeAndRepeat(task: Task, makeNextCopy: Boolean) {
        viewModelScope.launch {
            val taskListId = findTaskListIdForTask(task.id) ?: return@launch

            // Save undo state before completing
            showUndo(task, taskListId, UndoAction.COMPLETE)

            val completedTask = task.copy(isCompleted = true, completedAt = LocalDateTime.now())

            // Optimistic update
            inFlightChanges.begin(task.id)
            applyTaskUpdate(task.id) { completedTask }

            // API call. An Undo clicked now waits here until this save, and the copy it may have
            // made, are done.
            val result = taskSaves.withLock(task.id) {
                val saved = tasksRepository.completeWithNextCopy(taskListId, task, makeNextCopy)
                saved.onSuccess { completion ->
                    inFlightChanges.end(task.id)
                    // Not drawn done if an Undo is already waiting: it has put the task back.
                    if (task.id !in undoWaiting) applyTaskUpdate(task.id) { completion.serverTask }
                    rememberNextCopy(task.id, completion.nextCopy?.id)
                }
                saved.onFailure { inFlightChanges.end(task.id) }
                saved
            }

            result.onSuccess { completion ->
                if (completion.nextCopyError != null) {
                    Log.w(TAG, "Failed to make next copy of '${task.title}': ${completion.nextCopyError.message}")
                    reportActionFailure(
                        "Marked done, but couldn't make the next \"${task.title}\". It won't come back on its own."
                    )
                }
                // Bring the new copy onto the screen.
                if (completion.nextCopy != null || completion.nextCopyError != null) {
                    performRefresh(showSyncIndicator = false)
                }
            }
            result.onFailure { error ->
                // Revert on failure
                applyTaskUpdate(task.id) { task }
                _undoState.value = null
                nextCopies.forgetExcept(undoWaiting)
                undoTimeoutJob?.cancel()
                if (retryAfterAuthFailure(error)) return@launch
                reportActionFailure(
                    if (makeNextCopy) "Couldn't mark that done. Check the connection and try again."
                    else "Couldn't skip that one. Check the connection and try again."
                )
            }
        }
    }

    /**
     * Undo the last task completion
     */
    fun undoCompletion() {
        val undo = _undoState.value ?: return
        undoTimeoutJob?.cancel()
        _undoState.value = null
        when (undo.action) {
            UndoAction.COMPLETE -> undoCompletedTask(undo.task)
            UndoAction.RESCHEDULE -> {
                // Puts back the due date the task had before the voice reschedule (none included).
                viewModelScope.launch {
                    val target = VoiceTarget(undo.task.id, undo.taskListId)
                    when (voiceCommandExecutor.reschedule(target, undo.task.dueDate)) {
                        is VoiceOutcome.Failed ->
                            reportActionFailure("Couldn't move \"${undo.task.title}\" back. It keeps the new date.")
                        else -> refresh()
                    }
                }
            }
            UndoAction.DELETE -> {
                // Re-create the deleted task
                viewModelScope.launch {
                    val encodedNotes = TaskMetadata.encode(
                        undo.task.cleanNotes,
                        undo.task.recurrenceRule,
                        undo.task.priority,
                        undo.task.preferredTime,
                        undo.task.purchase
                    )
                    tasksRepository.createTask(
                        taskListId = undo.taskListId,
                        title = undo.task.title,
                        dueDate = undo.task.dueDate,
                        parentId = undo.task.parentId,
                        notes = encodedNotes.ifEmpty { null }
                    ).onSuccess { refresh() }.onFailure { error ->
                        if (retryAfterAuthFailure(error)) return@onFailure
                        reportActionFailure("Couldn't bring back \"${undo.task.title}\". It is still deleted.")
                    }
                }
            }
        }
    }

    /**
     * Undoes a completion: the task goes back to open and the next copy that completion made, if
     * any, is deleted, so one task is left.
     */
    private fun undoCompletedTask(original: Task) {
        viewModelScope.launch {
            val taskListId = findTaskListIdForTask(original.id) ?: return@launch
            val restored = original.copy(isCompleted = false, completedAt = null)
            // What is on screen now, so a failed undo can put exactly that back.
            val stillDone = findTask(original.id)?.takeIf { it.isCompleted }
                ?: original.copy(isCompleted = true, completedAt = LocalDateTime.now())

            // Optimistic update
            inFlightChanges.begin(original.id)
            undoWaiting += original.id
            applyTaskUpdate(original.id) { restored }

            // Waits for the completion's own save when it is still on its way, so this one is
            // sent after it. The copy that completion made is known only once it has finished.
            val result = taskSaves.withLock(original.id) {
                val copyId = nextCopies.take(original.id)
                copyId?.let { inFlightChanges.begin(it) }
                applyTaskUpdate(original.id) { restored }
                undoWaiting -= original.id
                val undone = tasksRepository.undoCompletionWithCopy(taskListId, original.id, copyId)
                undone.onSuccess { done ->
                    applyTaskUpdate(original.id) { done.restored }
                    // The copy is gone from Google; a sync that began earlier must not bring it back.
                    if (copyId != null && done.nextCopyError == null) applyTaskRemoval(copyId)
                }
                copyId?.let { inFlightChanges.end(it) }
                undone
            }
            inFlightChanges.end(original.id)
            result.onSuccess { undone ->
                if (undone.nextCopyError != null) {
                    reportActionFailure("Undone, but the next \"${original.title}\" is still there. Delete it by hand.")
                    performRefresh(showSyncIndicator = false)
                }
            }
            result.onFailure { error ->
                // Google still has it done, so the screen shows it done.
                applyTaskUpdate(original.id) { stillDone }
                if (retryAfterAuthFailure(error)) return@launch
                reportActionFailure("Couldn't undo that. \"${original.title}\" is still marked done.")
            }
        }
    }

    /** Shows the undo snackbar for [task] and hides it again after [UNDO_TIMEOUT_MS]. */
    private fun showUndo(task: Task, taskListId: String, action: UndoAction) {
        // The earlier offer is replaced, so its completion's copy can no longer be undone.
        nextCopies.forgetExcept(undoWaiting)
        _undoState.value = UndoState(task = task, taskListId = taskListId, action = action, serial = ++undoSerial)
        undoTimeoutJob?.cancel()
        undoTimeoutJob = viewModelScope.launch {
            delay(UNDO_TIMEOUT_MS)
            _undoState.value = null
            nextCopies.forgetExcept(undoWaiting)
        }
    }

    /**
     * Remembers the next copy a completion of [taskId] made, only while that completion's Undo is
     * still on offer or already waiting for the save. A completion that made no copy clears any
     * earlier record, so a later Undo cannot delete a copy from an earlier completion.
     */
    private fun rememberNextCopy(taskId: String, copyId: String?) {
        val offer = _undoState.value
        val offerOpen = offer != null && offer.action == UndoAction.COMPLETE && offer.task.id == taskId
        nextCopies.record(taskId, copyId, undoCanUseIt = offerOpen || taskId in undoWaiting)
    }

    /**
     * Dismiss the undo snackbar without undoing
     */
    fun dismissUndo() {
        undoTimeoutJob?.cancel()
        _undoState.value = null
        nextCopies.forgetExcept(undoWaiting)
    }

    /**
     * Mark a task as not completed
     */
    fun uncompleteTask(task: Task) {
        viewModelScope.launch {
            val taskListId = findTaskListIdForTask(task.id) ?: return@launch
            val uncompletedTask = task.copy(isCompleted = false, completedAt = null)

            // Optimistic update
            inFlightChanges.begin(task.id)
            applyTaskUpdate(task.id) { uncompletedTask }

            // API call, after any save still running for this task
            val result = taskSaves.withLock(task.id) { tasksRepository.uncompleteTask(taskListId, task.id) }

            result.onSuccess { serverTask ->
                inFlightChanges.end(task.id)
                applyTaskUpdate(task.id) { serverTask }
            }
            result.onFailure { error ->
                inFlightChanges.end(task.id)
                // Revert on failure
                applyTaskUpdate(task.id) { task }
                if (retryAfterAuthFailure(error)) return@launch
                reportActionFailure("Couldn't mark that as not done. Check the connection and try again.")
            }
        }
    }

    fun deleteTask(task: Task) {
        viewModelScope.launch {
            val taskListId = findTaskListIdForTask(task.id) ?: return@launch

            // Save state before removing for local revert on failure
            val snapshotLists = _uiState.value.allTaskLists
            // While the delete is saving, a sync must not bring the task back.
            inFlightChanges.begin(task.id)
            applyTaskRemoval(task.id)

            val result = tasksRepository.deleteTask(taskListId, task.id)

            // On failure the task goes back first, then the protection ends, so a sync cannot
            // slip in between and drop it.
            result.onFailure {
                // Re-insert the task by restoring the snapshot
                updateUiWithLists(_uiState.value, normalizeTaskLists(snapshotLists, LocalDate.now()))
            }
            inFlightChanges.end(task.id)
            result.onFailure { error ->
                if (retryAfterAuthFailure(error)) return@launch
                reportActionFailure("Couldn't delete \"${task.title}\". Check the connection and try again.")
            }
        }
    }

    /**
     * Toggle task completion
     */
    fun toggleTaskCompletion(task: Task) {
        if (task.isCompleted) {
            uncompleteTask(task)
        } else {
            completeTask(task)
        }
    }

    /**
     * Unified voice capture: starts listening, then routes the transcription
     * to either task voice (ADD/COMPLETE/etc.) or day planning based on what
     * the user said. This is the single entry point for all mic buttons.
     */
    fun startUnifiedVoiceCapture() {
        if (!isOnline.value) {
            setTransientMessage("No internet connection — voice input requires network access.")
            return
        }
        voiceParsingCoordinator.cancelParse()
        voiceParsingCoordinator.clearMetadata()
        restoreVoicePipelineCallback()
        voiceCaptureManager.startListening()
    }

    fun stopVoiceInput() {
        voiceCaptureManager.stopListening()
    }

    fun retryVoiceParse() {
        voiceParsingCoordinator.retryLastParse()
    }

    fun cancelVoiceInput() {
        voiceParsingCoordinator.cancelParse()
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.cancel()
        restoreVoicePipelineCallback()
    }

    /**
     * Runs the voice command the user is previewing. The Tasks API calls for ADD, COMPLETE, DELETE
     * and AMEND go through [VoiceCommandExecutor]; the messages, undo and refresh stay here.
     */
    /** The one task the last voice add saved, for a follow-up amendment. */
    private val lastSavedVoiceTask = LastSavedVoiceTask()

    fun confirmVoiceTasks(overrideListId: String? = null) {
        val currentState = voiceCaptureManager.state.value
        if (currentState !is VoiceInputState.Preview) return
        val response = currentState.response
        // Leave Preview before the first API call. While the draft stayed on screen during
        // the save, a second click (or encoder bounce) ran the whole command again and
        // saved every task twice.
        voiceCaptureManager.setProcessing()

        // Only an amendment may change the task the last add saved; anything else forgets it.
        if (response.intent != VoiceIntent.ADD && response.intent != VoiceIntent.AMEND) {
            lastSavedVoiceTask.clear()
        }
        viewModelScope.launch {
            when (response.intent) {
                VoiceIntent.ADD -> addTasksFromVoice(response, overrideListId)
                VoiceIntent.COMPLETE -> completeTaskFromVoice(response)
                VoiceIntent.DELETE -> deleteTaskFromVoice(response)
                VoiceIntent.RESCHEDULE -> rescheduleFromVoice(response)
                VoiceIntent.QUERY -> answerQueryFromVoice()
                VoiceIntent.AMEND -> amendTaskFromVoice(response, overrideListId)
                VoiceIntent.DAY_PLAN -> planDayFromVoice(response)
            }
        }
    }

    /**
     * "Save and plan my day" on the draft card: saves the draft exactly as the plain save does,
     * then, only if everything saved, opens the day planner for the new tasks. Offered only for
     * an add with at least two items for today (see [offersSaveAndPlan]) and with calendar access.
     * Like [confirmVoiceTasks] it leaves Preview before saving, so a second click cannot run twice.
     */
    fun confirmVoiceTasksAndPlan() {
        val currentState = voiceCaptureManager.state.value
        if (currentState !is VoiceInputState.Preview) return
        val response = currentState.response
        if (!_uiState.value.hasCalendarScope || !offersSaveAndPlan(response, LocalDate.now())) return
        voiceCaptureManager.setProcessing()
        viewModelScope.launch { addTasksFromVoice(response, overrideListId = null, planAfter = true) }
    }

    /** Switches the draft's suggested new list on or off. */
    fun toggleVoiceNewListOffer() {
        voiceCaptureManager.toggleNewListOffer()
    }

    /** Switches a spoken purchase between the Purchases list and an ordinary task. */
    fun toggleVoicePurchase() {
        voiceCaptureManager.togglePurchaseDestination()
    }

    /** Clears the parsed command and returns the voice overlay to idle, after a command succeeded. */
    private fun finishVoiceCommand() {
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.resetToIdle()
    }

    private fun voiceAddOptions(overrideListId: String?) = buildVoiceAddOptions(
        lists = _uiState.value.allTaskLists,
        onScreenListId = _uiState.value.selectedTaskListId,
        overrideListId = overrideListId,
        calendarAvailable = _uiState.value.hasCalendarScope,
        // The event goes where the wall's calendar page looks, so it shows up there.
        calendarId = _uiState.value.selectedCalendarId
    )

    /**
     * @param planAfter "Save and plan my day": once everything has saved, wait for the task lists
     *   to come back and open the day planner for the new tasks. A partial or failed save never
     *   opens it.
     */
    private suspend fun addTasksFromVoice(
        response: ParsedVoiceResponse,
        overrideListId: String?,
        planAfter: Boolean = false
    ) {
        val summary = VoiceAddSummary()
        val options = voiceAddOptions(overrideListId)
        val outcome = voiceCommandExecutor.add(response, options, summary)
        lastSavedVoiceTask.set(
            if (outcome == VoiceOutcome.Done) LastSavedVoiceTask.from(summary) else null
        )
        val goOnToPlan = planAfter && plansAfterSave(outcome)
        when (outcome) {
            VoiceOutcome.Done -> try {
                if (goOnToPlan) {
                    // "Save and plan my day": the overlay stays on Processing through the refresh
                    // until the planner has opened, so no capture or Plan my day can start in
                    // between. The planner reads the task lists, so it waits for the refresh.
                    performRefresh(showSyncIndicator = true)
                } else {
                    finishVoiceCommand()
                    refresh()
                }
                // One calm line saying where things went, since the folder may be closed and
                // an event is on another page.
                val lists = _uiState.value.allTaskLists
                voiceAddMessage(summary) { id -> lists.firstOrNull { it.taskList.id == id }?.taskList?.title }
                    ?.let(::setTransientMessage)
                // An item with a clock time was saved as an event, so the calendar page
                // needs it too.
                if (_uiState.value.hasCalendarScope && response.tasks.any { it.startTime != null }) {
                    loadCalendarRange(_uiState.value.calendarViewMode, _uiState.value.selectedCalendarDate)
                }
                if (goOnToPlan) planJustSavedTasks(response, summary, eventsOnCalendar = options.calendarAvailable)
            } finally {
                // Whether the planner opened or not, the overlay ends in Idle.
                if (goOnToPlan && voiceCaptureManager.state.value is VoiceInputState.Processing) {
                    finishVoiceCommand()
                }
            }
            VoiceOutcome.NothingToDo ->
                voiceCaptureManager.setError("Nothing was saved — your task lists haven't loaded yet")
            is VoiceOutcome.Failed -> {
                refresh()
                if (outcome.unsaved.isEmpty()) {
                    // Every task saved; only a new list or a parent task could not be made.
                    finishVoiceCommand()
                    setTransientMessage("Saved, but not grouped the way you asked")
                } else {
                    // Put the tasks that did not save back on the draft card, so one more
                    // click retries just those and nothing said is lost.
                    val total = response.tasks.count { it.title.isNotBlank() }
                    voiceCaptureManager.showPreview(
                        response.copy(
                            tasks = outcome.unsaved,
                            clarification = "Couldn't save ${outcome.unsaved.size} of $total — confirm to try again"
                        )
                    )
                }
            }
        }
    }

    private suspend fun completeTaskFromVoice(response: ParsedVoiceResponse) {
        val target = voiceCommandExecutor.resolveTarget(response, ::findTaskListId) ?: run {
            voiceCaptureManager.setError("Couldn't tell which task you meant — try its name again")
            return
        }
        // Find the actual Task object for undo support
        val actualTask = findTask(target.taskId)
        voiceCommandExecutor.complete(target, actualTask).fold(
            onSuccess = { completion ->
                finishVoiceCommand()
                // Set undo state like encoder completion does, with the next copy it made
                if (actualTask != null) {
                    showUndo(actualTask, target.taskListId, UndoAction.COMPLETE)
                    rememberNextCopy(actualTask.id, completion.nextCopy?.id)
                    if (completion.nextCopyError != null) {
                        reportActionFailure(
                            "Marked done, but couldn't make the next \"${actualTask.title}\". It won't come back on its own."
                        )
                    }
                }
                refresh()
            },
            onFailure = { voiceCaptureManager.setError("Failed to complete task") }
        )
    }

    private suspend fun deleteTaskFromVoice(response: ParsedVoiceResponse) {
        val target = voiceCommandExecutor.resolveTarget(response, ::findTaskListId) ?: run {
            voiceCaptureManager.setError("Couldn't tell which task you meant — try its name again")
            return
        }
        // Find the actual Task object for undo support
        val actualTask = findTask(target.taskId)
        if (voiceCommandExecutor.delete(target) is VoiceOutcome.Done) {
            finishVoiceCommand()
            // Set undo state so deletion can be reversed
            if (actualTask != null) showUndo(actualTask, target.taskListId, UndoAction.DELETE)
            refresh()
        } else {
            voiceCaptureManager.setError("Failed to delete task")
        }
    }

    /**
     * Moves a task's due date, from either the preview card's confirm or the automatic
     * high-confidence path in [observeVoiceState].
     */
    private suspend fun rescheduleFromVoice(response: ParsedVoiceResponse) {
        val task = response.tasks.firstOrNull() ?: run {
            voiceCaptureManager.setError("Couldn't find that task")
            return
        }
        val targetId = task.parentTaskId ?: run {
            voiceCaptureManager.setError("Couldn't identify which task to reschedule")
            return
        }
        val targetListId = findTaskListId(targetId) ?: run {
            voiceCaptureManager.setError("Couldn't find that task in your lists")
            return
        }
        // The task as it was, so Undo can put its old date back.
        val original = findTask(targetId)
        finishVoiceCommand()
        when (voiceCommandExecutor.reschedule(VoiceTarget(targetId, targetListId), task.dueDate)) {
            is VoiceOutcome.Failed -> voiceCaptureManager.setError("Failed to reschedule task")
            else -> {
                setTransientMessage(voiceRescheduleMessage(task.dueDate))
                if (original != null) showUndo(original, targetListId, UndoAction.RESCHEDULE)
                refresh()
            }
        }
    }

    /** QUERY: shows a one-line summary of the pending tasks. */
    private fun answerQueryFromVoice() {
        finishVoiceCommand()
        val allPending = _uiState.value.allTaskLists
            .flatMap { it.tasks }
            .filter { !it.isCompleted }
        val today = LocalDate.now()
        val overdue = allPending.count { it.getUrgencyLevel(today) == TaskUrgency.OVERDUE }
        val dueToday = allPending.count { it.getUrgencyLevel(today) == TaskUrgency.DUE_TODAY }
        val nextDue = allPending
            .filter { it.dueDate != null }
            .minByOrNull { it.dueDate ?: LocalDate.MAX }
        val summary = buildString {
            append("${allPending.size} pending task${if (allPending.size != 1) "s" else ""}")
            if (overdue > 0) append(" \u00B7 $overdue overdue")
            if (dueToday > 0) append(" \u00B7 $dueToday due today")
            if (nextDue != null) {
                append(" \u00B7 Next: ${nextDue.title}")
            }
        }
        setTransientMessage(summary)
    }

    /**
     * AMEND: changes the task the last voice add saved (within two minutes), or saves the
     * corrected task as a new one when there is none.
     */
    private suspend fun amendTaskFromVoice(response: ParsedVoiceResponse, overrideListId: String?) {
        val outcome = voiceCommandExecutor.amend(
            response,
            voiceAddOptions(overrideListId),
            lastSaved = lastSavedVoiceTask.current(),
            onSaved = lastSavedVoiceTask::set
        )
        when (outcome) {
            VoiceOutcome.Done -> {
                finishVoiceCommand()
                refresh()
            }
            is VoiceOutcome.Failed -> voiceCaptureManager.setError("Failed to save task")
            VoiceOutcome.NothingToDo -> voiceCaptureManager.setError("Nothing was saved — try again")
        }
    }

    private fun planDayFromVoice(response: ParsedVoiceResponse) {
        if (!_uiState.value.hasCalendarScope) {
            voiceCaptureManager.setError(PLAN_NEEDS_CALENDAR_MESSAGE)
            return
        }
        finishVoiceCommand()
        launchWallPlanner(response.rawTranscript)
    }

    /**
     * The planner step of "Save and plan my day". The request says the items were just saved and
     * the planner is shown those tasks first, with their real ids, so each block links to its task.
     */
    private fun planJustSavedTasks(
        response: ParsedVoiceResponse,
        summary: VoiceAddSummary,
        eventsOnCalendar: Boolean
    ) {
        if (!_uiState.value.hasCalendarScope) {
            setTransientMessage(PLAN_NEEDS_CALENDAR_MESSAGE)
            return
        }
        launchWallPlanner(
            transcription = saveAndPlanRequestText(response, LocalDate.now(), eventsOnCalendar),
            justSaved = summary.savedTasks.toList(),
            // The request text names the saved items, which may say "tomorrow"; it plans today.
            targetDate = LocalDate.now()
        )
    }

    /**
     * Opens the day planner with [transcription] as the request. The day planned is the one the
     * words name ("plan my day tomorrow"), or [targetDate] when given, else today. Tasks due that
     * day, and any [justSaved] by "Save and plan my day", are shown to the planner first (see
     * [dayPlanTaskRefs]).
     */
    private fun launchWallPlanner(
        transcription: String,
        justSaved: List<ExistingTaskRef> = emptyList(),
        targetDate: LocalDate? = null
    ) {
        dayOrganizerCoordinator.generatePlan(
            transcription = transcription,
            scope = viewModelScope,
            listProvider = ::existingListRefs,
            taskProvider = { date -> dayPlanTaskRefs(_uiState.value.allTaskLists, date, justSaved) },
            eventsProvider = { date -> eventSummaries(date, mustRead = true) },
            selectedCalendarId = _uiState.value.selectedCalendarId,
            weatherProvider = { date -> weatherNameFor(date) },
            wakeHour = _sleepEndHour.value,
            sleepHour = _sleepStartHour.value,
            focusedListTitle = _uiState.value.selectedTaskListTitle.takeIf {
                _uiState.value.selectedTaskListId != null
            },
            energyProfile = _energyProfile.value,
            purchaseContext = dayPlanPurchaseContext(_uiState.value.allTaskLists),
            targetDate = targetDate
        )
    }

    private fun findTask(taskId: String): Task? =
        _uiState.value.allTaskLists
            .flatMap { it.tasks }
            .firstOrNull { it.id == taskId }

    private fun findTaskListId(taskId: String): String? {
        return _uiState.value.allTaskLists
            .firstOrNull { list -> list.tasks.any { it.id == taskId } }
            ?.taskList?.id
    }

    fun dismissVoiceError() {
        // A Retry may still be parsing; without this its draft would appear after the dismiss.
        voiceParsingCoordinator.cancelParse()
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.resetToIdle()
    }

    // ── Transient message (auto-dismissing 2-second banner) ──────────────────

    private var transientMessageJob: Job? = null

    private fun setTransientMessage(message: String) {
        _uiState.update { it.copy(transientMessage = message) }
        transientMessageJob?.cancel()
        transientMessageJob = viewModelScope.launch {
            delay(TRANSIENT_MESSAGE_MS)
            _uiState.update { it.copy(transientMessage = null) }
        }
    }

    /** A short line on the wall for something that happened outside the view model, such as a cancelled grant. */
    fun showMessage(message: String) = setTransientMessage(message)

    /** Starts picking photos from Google Photos (asks for permission first if needed). */
    fun startPhotoPicking() = photoPickingCoordinator.start()

    /** Stops a picking run, closes its session and clears a finished or failed one. */
    fun cancelPhotoPicking() = photoPickingCoordinator.cancel()

    fun setWallPhotosEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setWallPhotosEnabled(enabled) }
    }

    /** Deletes the wall's saved copies of the photos. Google Photos is untouched. */
    fun removeWallPhotos() {
        viewModelScope.launch { wallPhotoStore.clear() }
    }

    // ── Voice state observer: auto-confirm high-confidence RESCHEDULE ─────────

    private fun observeVoiceState() {
        viewModelScope.launch {
            voiceCaptureManager.state.collect { state ->
                if (state is VoiceInputState.Preview &&
                    state.response.intent == VoiceIntent.RESCHEDULE &&
                    (state.response.tasks.firstOrNull()?.confidence ?: 0f) > 0.70f) {
                    rescheduleFromVoice(state.response)
                }
            }
        }
    }

    /**
     * Called when the user taps Retry on a low-confidence reschedule preview card.
     * Arms the coordinator with retry context, then starts a new listening session.
     */
    fun retryReschedule() {
        val response = voiceParsingCoordinator.lastResponse ?: return
        val task = response.tasks.firstOrNull() ?: return
        val targetId = task.parentTaskId ?: return
        val ctx = RescheduleRetryContext(
            originalTranscript = response.rawTranscript,
            targetTaskTitle = task.title,
            targetTaskId = targetId,
            firstParsedDate = task.dueDate
        )
        voiceParsingCoordinator.armRescheduleRetry(ctx)
        voiceCaptureManager.resetToIdle()
        voiceCaptureManager.startListening()
    }

    private fun resolveKnownTaskListId(candidateId: String?): String? {
        return candidateId?.takeIf { id ->
            _uiState.value.taskLists.any { list -> list.id == id }
        }
    }

    // ── Day Organizer ──────────────────────────────────────────────────

    fun startDayOrganizer() {
        if (dayOrganizerCoordinator.state.value !is DayOrganizerState.Idle) return

        if (!isOnline.value) {
            setTransientMessage("No internet connection — day planner requires network access.")
            return
        }

        val voice = voiceCaptureManager.state.value
        if (voice is VoiceInputState.Preview || voice is VoiceInputState.Listening ||
            voice is VoiceInputState.Processing
        ) return

        if (!_uiState.value.hasCalendarScope) {
            voiceCaptureManager.setError(PLAN_NEEDS_CALENDAR_MESSAGE)
            return
        }

        // Listen once and hand the words straight to the planner, as the phone does. They skip
        // the voice parser, so a spoken list is planned instead of being saved as tasks. The
        // parser gets the recognizer back afterwards, also when nothing was heard or the listen
        // was cancelled.
        listenForDayPlannerReply(
            onNothingHeard = { wasError -> if (wasError) voiceCaptureManager.setError(DIDNT_CATCH_MESSAGE) }
        ) { rawText -> launchWallPlanner(rawText) }
    }

    fun acceptDayPlan() {
        viewModelScope.launch {
            dayOrganizerCoordinator.acceptPlan()
                .onSuccess {
                    offerPlanUndo()
                    loadCalendarRangeInternal(_uiState.value.calendarViewMode, _uiState.value.selectedCalendarDate)
                }
                // A failed write leaves the planner's own card up, with Retry and Dismiss rows.
            // Only restore voice pipeline when coordinator has fully finished (not PartialSuccess)
            if (dayOrganizerCoordinator.state.value is DayOrganizerState.Idle) {
                restoreVoicePipelineCallback()
            }
        }
    }

    /**
     * Opens the 8-second undo for every event the plan has written so far, including any that a
     * "Retry failed" wrote later, and lights them up for 3 seconds.
     */
    private fun offerPlanUndo() {
        val createdIds = dayOrganizerCoordinator.getLastCreatedEventIds()
        if (createdIds.isEmpty()) return

        // Set recently-created IDs for highlight animation (clear after 3s)
        _recentlyCreatedEventIds.value = createdIds.toSet()
        viewModelScope.launch {
            delay(NEW_EVENT_HIGHLIGHT_MS)
            _recentlyCreatedEventIds.value = emptySet()
        }

        startPlanUndo(
            PlanUndoState(
                eventCount = createdIds.size,
                eventIds = createdIds,
                calendarId = dayOrganizerCoordinator.getTargetCalendarId(),
                serial = ++planUndoSerial
            )
        )
    }

    /** Shows [offer] and takes it away after 8 seconds. */
    private fun startPlanUndo(offer: PlanUndoState) {
        _planUndoState.value = offer
        planUndoTimeoutJob?.cancel()
        planUndoTimeoutJob = viewModelScope.launch {
            delay(PLAN_UNDO_TIMEOUT_MS)
            _planUndoState.value = null
        }
    }

    /**
     * Deletes the plan's events and says what really happened. If some could not be removed, the
     * toast offers one more try for just those; a second failure is reported and not offered again.
     */
    fun undoPlanAcceptance() {
        val state = _planUndoState.value ?: return
        planUndoTimeoutJob?.cancel()
        _planUndoState.value = null
        _recentlyCreatedEventIds.value = emptySet()
        viewModelScope.launch {
            val outcome = deletePlanEvents(calendarRepository, state.calendarId, state.eventIds)
            // Tasks the plan had scheduled are no longer scheduled.
            clearScheduledMarksForEvents(outcome.removedIds.toSet())
            when {
                outcome.allRemoved -> setTransientMessage(outcome.message())
                state.isRetry -> reportActionFailure(outcome.stillThereMessage())
                else -> startPlanUndo(
                    PlanUndoState(
                        eventCount = outcome.failedIds.size,
                        eventIds = outcome.failedIds,
                        calendarId = state.calendarId,
                        serial = ++planUndoSerial,
                        isRetry = true,
                        message = outcome.message()
                    )
                )
            }
            loadCalendarRangeInternal(_uiState.value.calendarViewMode, _uiState.value.selectedCalendarDate)
        }
    }

    /** Drops the "scheduled" mark of every task whose event is in [eventIds]. */
    private fun clearScheduledMarksForEvents(eventIds: Set<String>) {
        if (eventIds.isEmpty()) return
        _uiState.update { state ->
            val taskIds = state.scheduledTaskEventIds.filterValues { it in eventIds }.keys
            if (taskIds.isEmpty()) {
                state
            } else {
                state.copy(
                    scheduledTaskEventIds = state.scheduledTaskEventIds - taskIds,
                    scheduledTaskTimes = state.scheduledTaskTimes - taskIds,
                    scheduledTaskCalendarIds = state.scheduledTaskCalendarIds - taskIds
                )
            }
        }
    }

    fun dismissPlanUndo() {
        planUndoTimeoutJob?.cancel()
        _planUndoState.value = null
    }

    fun adjustDayPlan() {
        startDayOrganizerAdjustment()
    }

    fun startDayOrganizerAdjustment() {
        listenForDayPlannerReply { rawText -> dayOrganizerCoordinator.adjustPlan(rawText) }
    }

    /** Starts a voice capture whose words answer the day planner's clarifying question. */
    fun answerDayPlanQuestion() {
        if (dayOrganizerCoordinator.state.value !is DayOrganizerState.AwaitingAnswer) return
        listenForDayPlannerReply { rawText -> dayOrganizerCoordinator.answerQuestion(rawText) }
    }

    /** "Just plan it": skips the clarifying question and lets Claude plan on its best guess. */
    fun planDayWithoutAnswer() {
        dayOrganizerCoordinator.planWithoutAnswer()
    }

    /**
     * Listens once and hands the words to [onText] instead of the voice parser, then puts the
     * normal voice callback back. Used for a plan adjustment and for the answer to the question.
     */
    private fun listenForDayPlannerReply(
        // Called when the listen ends with no words: wasError is true when nothing was heard and
        // false when the listen was cancelled. By default the planner card says so.
        onNothingHeard: (wasError: Boolean) -> Unit = { showPlannerNotice(DIDNT_CATCH_MESSAGE) },
        onText: (String) -> Unit
    ) {
        val vs = voiceCaptureManager.state.value
        if (vs is VoiceInputState.Listening || vs is VoiceInputState.Processing) return
        // An error left by an earlier capture is not this one's.
        if (vs is VoiceInputState.Error) voiceCaptureManager.resetToIdle()
        voiceParsingCoordinator.cancelParse()
        voiceParsingCoordinator.clearMetadata()

        // Temporarily replace the callback to route to the day planner
        val originalCallback = voiceCaptureManager.rawResultCallback
        var delivered = false
        voiceCaptureManager.rawResultCallback = { rawText ->
            delivered = true
            voiceCaptureManager.rawResultCallback = originalCallback
            voiceCaptureManager.resetToIdle()
            onText(rawText)
        }
        voiceCaptureManager.startListening()

        // A capture that ends with nothing heard never calls back. Say so in the card, and give the
        // recognizer back, so the next voice command does not land in the planner.
        plannerReplyWatch?.cancel()
        plannerReplyWatch = viewModelScope.launch {
            var heard = false
            voiceCaptureManager.state.collect { s ->
                if (delivered) {
                    plannerReplyWatch?.cancel()
                    return@collect
                }
                if (s is VoiceInputState.Listening) heard = true
                val ended = s is VoiceInputState.Error || (s is VoiceInputState.Idle && heard)
                if (ended) {
                    voiceCaptureManager.rawResultCallback = originalCallback
                    voiceCaptureManager.resetToIdle()
                    plannerReplyWatch?.cancel()
                    onNothingHeard(s is VoiceInputState.Error)
                }
            }
        }
    }

    private var plannerReplyWatch: Job? = null

    /**
     * Cancel on any planner card. While Claude is thinking it stops the request and goes back to
     * the plan or question that was on screen; everywhere else it closes the planner.
     */
    fun cancelDayOrganizer() {
        plannerReplyWatch?.cancel()
        if (!dayOrganizerCoordinator.cancelProcessing()) dayOrganizerCoordinator.cancel()
        restoreVoicePipelineCallback()
    }

    /**
     * Retry on the planner's error card. It repeats only the step that failed, so a plan that
     * already exists is kept: a failed calendar write writes again, a failed request is sent again.
     * Only an error with nothing to repeat starts over by voice.
     */
    fun retryDayOrganizer() {
        val failed = dayOrganizerCoordinator.state.value as? DayOrganizerState.Error
        if (failed == null || !failed.canRetry || failed.retry == PlannerRetry.LISTEN_AGAIN) {
            cancelDayOrganizer()
            startDayOrganizer()
            return
        }
        when (failed.retry) {
            PlannerRetry.WRITE_EVENTS -> acceptDayPlan()
            PlannerRetry.WRITE_FAILED_BLOCKS -> retryFailedDayPlanBlocks(failed.failedBlocks)
            else -> dayOrganizerCoordinator.retryFailedStep()
        }
    }

    /** "Plan anyway" on the calendar card: plan the day without reading the calendar. */
    fun planDayAnyway() {
        dayOrganizerCoordinator.planAnyway()
    }

    fun setDayOrganizerFocus(index: Int) {
        dayOrganizerCoordinator.setFocusedIndex(index)
    }

    fun setPendingRemoveBlock(index: Int?) {
        dayOrganizerCoordinator.setPendingRemove(index)
    }

    fun confirmRemoveBlock(index: Int) {
        dayOrganizerCoordinator.confirmRemoveBlock(index)
    }

    fun setEnergyProfile(profile: EnergyProfile) {
        _energyProfile.value = profile
        viewModelScope.launch { settingsRepository.setEnergyProfile(profile) }
        refreshDayPlanningContext()
    }

    /** Derived task name lookup from allTaskLists for display in plan preview. */
    val taskNameById: StateFlow<Map<String, String>> = _uiState
        .map { it.allTaskLists }
        .distinctUntilChanged()
        .map { lists -> lists.flatMap { it.tasks.map { t -> t.id to t.title } }.toMap() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    // A short line inside the planner card (see the declarations near the top of the class).
    private fun showPlannerNotice(message: String) {
        _dayPlannerNotice.value = message
        plannerNoticeJob?.cancel()
        plannerNoticeJob = viewModelScope.launch {
            delay(PLANNER_NOTICE_MS)
            _dayPlannerNotice.value = null
        }
    }

    private fun observePlanner() {
        viewModelScope.launch {
            dayOrganizerCoordinator.adjustmentErrors.collect { showPlannerNotice(it) }
        }
        viewModelScope.launch {
            // The notice belongs to the plan or question it was said about.
            dayOrganizerCoordinator.state.collect { state ->
                // The calendar shows a plan in 3-day view and goes back to his view afterwards.
                planViewTracker.onPlannerState(
                    state,
                    _uiState.value.calendarViewMode,
                    _uiState.value.selectedCalendarDate
                )?.let { showPlanView(it) }
                if (state !is DayOrganizerState.PlanReady && state !is DayOrganizerState.AwaitingAnswer) {
                    plannerNoticeJob?.cancel()
                    _dayPlannerNotice.value = null
                }
            }
        }
    }

    fun retryFailedDayPlanBlocks(blocks: List<PlanBlock>) {
        viewModelScope.launch {
            dayOrganizerCoordinator.retryFailedBlocks(blocks)
                .onSuccess { count ->
                    setTransientMessage("${eventCountLabel(count)} added")
                    // The events this wrote join the plan's undo, so one Undo removes them all.
                    offerPlanUndo()
                    loadCalendarRangeInternal(_uiState.value.calendarViewMode, _uiState.value.selectedCalendarDate)
                }
                // Every block failing again leaves the planner's card up, with Retry and Dismiss.
            if (dayOrganizerCoordinator.state.value is DayOrganizerState.Idle) {
                restoreVoicePipelineCallback()
            }
        }
    }

    private fun restoreVoicePipelineCallback() {
        voiceParsingCoordinator.configure(
            scope = viewModelScope,
            listProvider = ::existingListRefs,
            taskProvider = ::openTaskRefs,
            listIdValidator = ::resolveKnownTaskListId
        )
    }

    fun completeTaskById(taskId: String) {
        val task = findTask(taskId) ?: return
        completeTask(task)
    }

    fun deleteCalendarEvent(eventId: String, calendarId: String) {
        viewModelScope.launch {
            val result = calendarRepository.deleteEvent(calendarId, eventId)
            result.fold(
                onSuccess = {
                    _uiState.update { state ->
                        val taskId = state.scheduledTaskEventIds.entries.firstOrNull { it.value == eventId }?.key
                        val updatedEventIds = state.scheduledTaskEventIds.toMutableMap()
                        val updatedTimes = state.scheduledTaskTimes.toMutableMap()
                        val updatedCalendars = state.scheduledTaskCalendarIds.toMutableMap()
                        if (taskId != null) {
                            updatedEventIds.remove(taskId)
                            updatedTimes.remove(taskId)
                            updatedCalendars.remove(taskId)
                        }
                        state.copy(
                            scheduledTaskEventIds = updatedEventIds,
                            scheduledTaskTimes = updatedTimes,
                            scheduledTaskCalendarIds = updatedCalendars
                        )
                    }
                    loadCalendarRangeInternal(_uiState.value.calendarViewMode, _uiState.value.selectedCalendarDate)
                },
                onFailure = { error ->
                    Log.w(TAG, "Failed to delete calendar event", error)
                    _uiState.update { it.copy(
                        calendarError = "Couldn't delete that event. Check the connection and try again."
                    ) }
                }
            )
        }
    }

    fun reschedulePromotedEvent(event: CalendarEvent) {
        val sourceTaskId = event.sourceTaskId ?: return
        val task = findTask(sourceTaskId) ?: return
        openPromotionDraft(task, event.startDateTime)
    }

    /**
     * Shows [date] on the calendar. It is not saved, because the wall opens the calendar on
     * today. [reload] false leaves fetching the events to a later [reloadCalendarRange], so the
     * wall can pick the date as the page slide starts and fetch once the slide has finished.
     */
    fun selectCalendarDate(date: LocalDate, reload: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(selectedCalendarDate = date) }
            if (reload) loadCalendarRangeInternal(_uiState.value.calendarViewMode, date)
        }
    }

    /** Fetches the events for the calendar's current view and date again. */
    fun reloadCalendarRange() {
        loadCalendarRange(_uiState.value.calendarViewMode, _uiState.value.selectedCalendarDate)
    }

    fun selectCalendar(calendarId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(selectedCalendarId = calendarId) }
            settingsRepository.setSelectedCalendarId(calendarId)
            loadCalendarRangeInternal(_uiState.value.calendarViewMode, _uiState.value.selectedCalendarDate)
        }
    }

    /**
     * Changes the calendar view. Only user actions call this. [persist] saves it as the view to
     * start in next time; Plan Day passes false because it shows 3-day without the user choosing it.
     */
    fun setCalendarViewMode(mode: CalendarViewMode, persist: Boolean = true) {
        calendarViewModeChosen = true
        if (persist) planViewTracker.userChose()
        showCalendarView(mode)
        if (persist) {
            viewModelScope.launch {
                suspendRunCatching { settingsRepository.setCalendarViewMode(mode) }
                    .onFailure { error -> Log.e(TAG, "Saving the calendar view failed", error) }
            }
        }
    }

    /**
     * Shows the planner's view of the calendar: 3-day view from the plan's day, or the view and day
     * he had when the planner closes. Neither is saved or counted as his choice.
     */
    private fun showPlanView(change: PlanViewChange) {
        _uiState.update { it.copy(calendarViewMode = change.mode, selectedCalendarDate = change.date) }
        loadCalendarRange(change.mode, change.date)
    }

    /** Shows [mode] without saving it or counting it as his choice (the planner uses this). */
    private fun showCalendarView(mode: CalendarViewMode) {
        _uiState.update { it.copy(calendarViewMode = mode) }
        loadCalendarRange(mode, _uiState.value.selectedCalendarDate)
    }

    private fun loadCalendarRange(mode: CalendarViewMode, anchor: LocalDate) {
        viewModelScope.launch { loadCalendarRangeInternal(mode, anchor) }
    }

    /** Only the newest calendar load writes its answer (see LatestRequestGate). */
    private val calendarLoadGate = LatestRequestGate()

    private suspend fun loadCalendarRangeInternal(mode: CalendarViewMode, anchor: LocalDate): Boolean {
        if (_uiState.value.authState !is AuthState.Authenticated) return false
        if (!_uiState.value.hasCalendarScope) return false
        val ticket = calendarLoadGate.begin()
        _uiState.update { it.copy(isCalendarLoading = true, calendarError = null) }
        val calendarId = _uiState.value.selectedCalendarId

        val (start, end) = when (mode) {
            CalendarViewMode.MONTH -> {
                val firstOfMonth = anchor.withDayOfMonth(1)
                val gridStart = firstOfMonth.with(
                    TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY)
                )
                val lastOfMonth = firstOfMonth.with(
                    TemporalAdjusters.lastDayOfMonth()
                )
                val gridEnd = lastOfMonth.with(
                    TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY)
                )
                Pair(gridStart, gridEnd)
            }
            CalendarViewMode.WEEK -> {
                // The Sunday-to-Saturday week holding the anchor, the same week the view draws.
                val weekStart = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
                Pair(weekStart, weekStart.plusDays(6))
            }
            CalendarViewMode.THREE_DAY -> {
                Pair(anchor, anchor.plusDays(2))
            }
        }

        val fetched = calendarRepository.getEventsForDateRange(start, end, calendarId)
        // A newer load started while this one was fetching: its answer replaces this one, so this
        // one writes nothing. It is not a failure, so a sync does not count it as one.
        if (!calendarLoadGate.isLatest(ticket)) return true

        return fetched.fold(
            onSuccess = { grouped ->
                val allEvents = grouped.values.flatten()
                val promotedEventIds = mutableMapOf<String, String>()
                val promotedStartTimes = mutableMapOf<String, LocalDateTime>()
                for (event in allEvents) {
                    val taskId = event.sourceTaskId
                    if (!event.isPromotedTask || taskId.isNullOrBlank()) continue
                    promotedEventIds[taskId] = event.id
                    val startTime = event.startDateTime
                        ?: event.allDayStartDate?.atStartOfDay()
                        ?: continue
                    promotedStartTimes[taskId] = startTime
                }
                _uiState.update { state ->
                    // Marks for events this load could see and did not find are dropped.
                    val marks = reconcileScheduledMarks(
                        current = ScheduledMarks(
                            state.scheduledTaskEventIds,
                            state.scheduledTaskTimes,
                            state.scheduledTaskCalendarIds
                        ),
                        loaded = ScheduledMarks(
                            promotedEventIds,
                            promotedStartTimes,
                            promotedEventIds.keys.associateWith { calendarId }
                        ),
                        rangeStart = start,
                        rangeEnd = end,
                        loadedCalendarId = calendarId
                    )
                    state.copy(
                        eventsForRange = grouped,
                        scheduledTaskEventIds = marks.eventIds,
                        scheduledTaskTimes = marks.startTimes,
                        scheduledTaskCalendarIds = marks.calendarIds,
                        isCalendarLoading = false,
                        calendarError = null
                    )
                }
                true
            },
            onFailure = { error ->
                if (isCalendarForbidden(error)) {
                    handleCalendarForbidden(error)
                } else {
                    _uiState.update { it.copy(
                        isCalendarLoading = false,
                        // Days that did not load are not days with nothing on them.
                        calendarError = CALENDAR_LOAD_FAILED_MESSAGE
                    ) }
                }
                false
            }
        )
    }

    fun openPromotionDraft(
        task: Task,
        prefilledStartTime: LocalDateTime? = null,
        prefilledDurationMinutes: Int? = null
    ) {
        if (_uiState.value.authState !is AuthState.Authenticated) return
        if (!_uiState.value.hasCalendarScope) {
            _uiState.update { it.copy(
                calendarError = "Calendar access needed - press Enter to grant"
            ) }
            return
        }

        val currentState = _uiState.value
        val selectedCalendarId = currentState.selectedCalendarId
            .takeIf { id -> currentState.calendars.any { it.id == id && it.isWritable } }
            ?: currentState.calendars.firstOrNull { it.isWritable }?.id
            ?: GoogleCalendarRepository.PRIMARY_CALENDAR_ID

        val defaultStart = prefilledStartTime
            ?: promotionAnchor?.endsAt
            ?: nextQuarterHour(LocalDateTime.now())

        val duration = prefilledDurationMinutes
            ?: currentState.promotionDraft?.durationMinutes
                ?.takeIf { it in PROMOTION_DURATION_OPTIONS_MINUTES }
            ?: 30

        _uiState.update { it.copy(
            promotionDraft = PromotionDraft(
                task = task,
                startDateTime = defaultStart,
                durationMinutes = duration,
                calendarId = selectedCalendarId
            )
        ) }
    }

    fun dismissPromotionDraft() {
        _uiState.update { it.copy(promotionDraft = null) }
    }

    fun cyclePromotionDuration(forward: Boolean) {
        _uiState.update { state ->
            val draft = state.promotionDraft ?: return@update state
            state.copy(
                promotionDraft = draft.copy(
                    durationMinutes = cyclePromotionDuration(draft.durationMinutes, forward)
                )
            )
        }
    }

    fun shiftPromotionStartByMinutes(minutes: Long) {
        _uiState.update { state ->
            val draft = state.promotionDraft ?: return@update state
            state.copy(
                promotionDraft = draft.copy(startDateTime = draft.startDateTime.plusMinutes(minutes))
            )
        }
    }

    fun cyclePromotionCalendar(forward: Boolean) {
        var chosenId: String? = null
        _uiState.update { state ->
            chosenId = null
            val draft = state.promotionDraft ?: return@update state
            val nextCalendarId = cycleWritableCalendarId(state.calendars, draft.calendarId, forward)
                ?: return@update state
            chosenId = nextCalendarId
            state.copy(
                selectedCalendarId = nextCalendarId,
                promotionDraft = draft.copy(calendarId = nextCalendarId)
            )
        }
        // Saved like the Settings "Calendar" row, so the phone and the next launch use it too.
        chosenId?.let { id ->
            viewModelScope.launch { suspendRunCatching { settingsRepository.setSelectedCalendarId(id) } }
        }
    }

    /** True from the Confirm press until the create call returns, so a second press adds nothing. */
    private var promotionConfirmInFlight = false

    fun confirmPromotion() {
        val draft = _uiState.value.promotionDraft ?: return
        if (promotionConfirmInFlight) return
        promotionConfirmInFlight = true
        viewModelScope.launch {
            try {
                confirmPromotionInternal(draft)
            } finally {
                promotionConfirmInFlight = false
            }
        }
    }

    private suspend fun confirmPromotionInternal(draft: PromotionDraft) {
        if (_uiState.value.authState !is AuthState.Authenticated) return
        if (!_uiState.value.hasCalendarScope) {
            _uiState.update { it.copy(
                calendarError = "Calendar access needed - press Enter to grant",
                promotionDraft = null
            ) }
            return
        }

        _uiState.update { it.copy(isCalendarLoading = true, calendarError = null) }

        val result = calendarRepository.createEvent(
            task = draft.task,
            startDateTime = draft.startDateTime,
            endDateTime = draft.endDateTime,
            calendarId = draft.calendarId
        )

        result.fold(
            onSuccess = { event ->
                loadCalendarRangeInternal(_uiState.value.calendarViewMode, _uiState.value.selectedCalendarDate)
                _uiState.update { state ->
                    val updatedScheduleMap = state.scheduledTaskEventIds.toMutableMap()
                    updatedScheduleMap[draft.task.id] = event.id
                    val updatedScheduleTimes = state.scheduledTaskTimes.toMutableMap()
                    updatedScheduleTimes[draft.task.id] = draft.startDateTime
                    val updatedScheduleCalendars = state.scheduledTaskCalendarIds.toMutableMap()
                    updatedScheduleCalendars[draft.task.id] = draft.calendarId
                    promotionAnchor = PromotionAnchor(
                        previousEventTitle = event.title,
                        endsAt = event.endDateTime ?: draft.endDateTime
                    )
                    state.copy(
                        promotionDraft = null,
                        scheduledTaskEventIds = updatedScheduleMap,
                        scheduledTaskTimes = updatedScheduleTimes,
                        scheduledTaskCalendarIds = updatedScheduleCalendars,
                        promotionSuccessMessage = "Scheduled \"${draft.task.title}\" at ${
                            draft.startDateTime.format(promotionTimeFormatter)
                        }"
                    )
                }
                schedulePromotionAnchorExpiry()
            },
            onFailure = { error ->
                if (isCalendarForbidden(error)) {
                    handleCalendarForbidden(error)
                    return@fold
                }
                val message = "Couldn't schedule \"${draft.task.title}\". Check the connection and try again."
                _uiState.update { it.copy(
                    promotionDraft = null,
                    isCalendarLoading = false,
                    promotionSuccessMessage = null,
                    calendarError = message
                ) }
                // The tasks page shows its own error badge, the calendar page shows calendarError.
                reportActionFailure(message)
            }
        )
    }

    fun clearPromotionSuccessMessage() {
        _uiState.update { it.copy(promotionSuccessMessage = null) }
    }

    fun clearCalendarError() {
        _uiState.update { it.copy(calendarError = null) }
    }

    /** Shows [message] as the error badge. A sync that lands after it does not erase it. */
    private fun reportActionFailure(message: String) {
        actionError = message
        _uiState.update { it.copy(error = message) }
    }

    /**
     * Clear error message
     */
    fun clearError() {
        actionError = null
        _uiState.update { it.copy(error = null) }
    }

    /**
     * Sign out the user
     */
    fun signOut() {
        viewModelScope.launch {
            autoSyncJob?.cancel()
            consecutiveSyncFailures.set(0)
            authManager.signOut()
            _uiState.update { TaskWallUiState(authState = AuthState.NotAuthenticated) }
        }
    }

    /**
     * Update sleep schedule and persist to DataStore
     */
    fun updateSleepSchedule(startHour: Int, endHour: Int) {
        _sleepStartHour.value = startHour
        _sleepEndHour.value = endHour
        viewModelScope.launch { settingsRepository.setSleepSchedule(startHour, endHour) }
        refreshDayPlanningContext()
    }

    /**
     * Update theme mode/light-hour schedule and persist to DataStore
     */
    fun updateThemeSettings(
        mode: ThemeMode,
        lightStart: Int = 8,
        lightEnd: Int = 19
    ) {
        _themeMode.value = mode
        _lightStartHour.value = lightStart
        _lightEndHour.value = lightEnd
        viewModelScope.launch { settingsRepository.setThemeSettings(mode, lightStart, lightEnd) }
    }

    fun dismissPlanDayHint() {
        _hasSeenPlanDayHint.value = true
        viewModelScope.launch { settingsRepository.markPlanDayHintSeen() }
    }

    /**
     * Update sync interval and persist to DataStore, restarting auto-sync
     */
    fun updateSyncInterval(minutes: Int) {
        _syncIntervalMinutes.value = minutes
        viewModelScope.launch { settingsRepository.setSyncIntervalMinutes(minutes) }
        // Restart auto-sync with the new interval
        startAutoSync()
    }

    /**
     * Start auto-sync timer
     */
    private fun startAutoSync() {
        autoSyncJob?.cancel()
        autoSyncJob = viewModelScope.launch {
            while (true) {
                delay(nextAutoSyncDelayMillis(_syncIntervalMinutes.value, consecutiveSyncFailures.get()))
                if (_uiState.value.authState !is AuthState.Authenticated) continue
                if (!isOnline.value) continue

                performRefresh(showSyncIndicator = false)
            }
        }
    }

    private suspend fun loadCalendars() {
        calendarRepository.getCalendars().fold(
            onSuccess = { calendars ->
                val writableCalendars = calendars.filter { it.isWritable }
                _uiState.update { state ->
                    val selected = state.selectedCalendarId
                        .takeIf { id -> writableCalendars.any { it.id == id } }
                        ?: writableCalendars.firstOrNull { it.isPrimary }?.id
                        ?: writableCalendars.firstOrNull()?.id
                        ?: GoogleCalendarRepository.PRIMARY_CALENDAR_ID
                    state.copy(
                        calendars = calendars,
                        selectedCalendarId = selected
                    )
                }
            },
            onFailure = { error ->
                if (isCalendarForbidden(error)) {
                    handleCalendarForbidden(error)
                    return@fold
                }
                Log.w(TAG, "Failed to load calendars", error)
                _uiState.update { it.copy(
                    calendars = emptyList(),
                    selectedCalendarId = GoogleCalendarRepository.PRIMARY_CALENDAR_ID,
                    calendarError = "Couldn't load your calendars. Check the connection and try again."
                ) }
            }
        )
    }

    private fun schedulePromotionAnchorExpiry() {
        promotionAnchorExpiryJob?.cancel()
        promotionAnchorExpiryJob = viewModelScope.launch {
            delay(PROMOTION_ANCHOR_EXPIRY_MS)
            promotionAnchor = null
        }
    }

    private fun isCalendarForbidden(error: Throwable): Boolean {
        return when (error) {
            is GoogleJsonResponseException -> error.statusCode == 403
            else -> {
                val message = error.message.orEmpty()
                "403" in message || "forbidden" in message.lowercase()
            }
        }
    }

    private fun handleCalendarForbidden(error: Throwable) {
        val account = (_uiState.value.authState as? AuthState.Authenticated)?.account
        val hasScopeNow = authManager.hasCalendarScope(account)

        if (!hasScopeNow) {
            _uiState.update { it.copy(
                hasCalendarScope = false,
                calendars = emptyList(),
                eventsForRange = emptyMap(),
                promotionDraft = null,
                isCalendarLoading = false,
                calendarError = "Calendar access needed - press Enter to grant"
            ) }
            return
        }

        val detail = error.message?.takeIf { it.isNotBlank() } ?: "Forbidden"
        _uiState.update { it.copy(
            promotionDraft = null,
            isCalendarLoading = false,
            calendarError = "Calendar API denied access (403). Verify Calendar API is enabled for your OAuth client. $detail"
        ) }
    }

    private fun updateUiWithLists(
        currentState: TaskWallUiState,
        normalizedTaskLists: List<TaskListWithTasks>
    ) {
        _uiState.update { state ->
            state.copy(
                allTaskLists = normalizedTaskLists,
                taskLists = normalizedTaskLists.map { it.taskList },
                tasks = normalizedTaskLists
                    .find { it.taskList.id == state.selectedTaskListId }
                    ?.tasks
                    .orEmpty()
            )
        }
    }

    private fun applyTaskUpdate(taskId: String, update: (Task) -> Task) {
        val currentState = _uiState.value
        val updatedLists = updateTaskAcrossLists(
            lists = currentState.allTaskLists,
            taskId = taskId,
            today = LocalDate.now(),
            update = update
        ) ?: return

        updateUiWithLists(
            currentState = currentState,
            normalizedTaskLists = updatedLists
        )
    }

    private fun applyTaskRemoval(taskId: String) {
        val currentState = _uiState.value
        val updatedLists = removeTaskAcrossLists(currentState.allTaskLists, taskId) ?: return

        updateUiWithLists(
            currentState = currentState,
            normalizedTaskLists = updatedLists
        )
    }

    // ─── Search & Filter ───

    fun toggleFilter(filter: TaskFilter) {
        _uiState.update { state ->
            val newFilters = if (filter in state.activeFilters) {
                state.activeFilters - filter
            } else {
                state.activeFilters + filter
            }
            state.copy(
                activeFilters = newFilters,
                isSearchActive = newFilters.isNotEmpty()
            )
        }
    }

    fun clearSearch() {
        _uiState.update { it.copy(activeFilters = emptySet(), isSearchActive = false) }
    }

    /**
     * Returns tasks matching the current search query and/or filters,
     * paired with their parent list name. Cross-list.
     */
    fun getFilteredTasks(): List<Pair<Task, String>> {
        val state = _uiState.value
        if (!state.isSearchActive) return emptyList()
        return filterTasks(
            allTaskLists = state.allTaskLists,
            searchQuery = null,
            activeFilters = state.activeFilters,
            today = LocalDate.now()
        )
    }

    // ─── Priority ───

    fun setTaskPriority(task: Task, newPriority: TaskPriority) {
        viewModelScope.launch {
            val taskListId = findTaskListIdForTask(task.id) ?: return@launch

            // Optimistic update, kept safe from a sync until the save returns
            inFlightChanges.begin(task.id)
            try {
                applyTaskUpdate(task.id) { it.copy(priority = newPriority) }

                val encodedNotes = TaskMetadata.encode(
                    task.cleanNotes, task.recurrenceRule, newPriority,
                    task.preferredTime, task.purchase
                )
                val result = tasksRepository.updateTaskNotes(taskListId, task.id, encodedNotes)
                result.onFailure { error ->
                    // Revert
                    applyTaskUpdate(task.id) { it.copy(priority = task.priority) }
                    reportActionFailure("Couldn't change the priority. Check the connection and try again.")
                }
            } finally {
                inFlightChanges.end(task.id)
            }
        }
    }

    // ─── Purchases ───

    /**
     * Marks a purchase as ordered (or not ordered yet again). Only the ordered tag in the notes
     * changes, so this does not set the "manually set" flag, which is for category, link or list
     * changes. The screen updates first and goes back if the save fails.
     */
    fun setPurchaseOrdered(task: Task, ordered: Boolean) {
        viewModelScope.launch {
            val taskListId = findTaskListIdForTask(task.id) ?: return@launch
            val inPurchasesList = _uiState.value.allTaskLists
                .any { it.taskList.id == taskListId && it.taskList.isPurchasesList() }
            if (!inPurchasesList) return@launch

            // Optimistic update, kept safe from a sync until the save returns
            inFlightChanges.begin(task.id)
            try {
                applyTaskUpdate(task.id) { it.copy(purchase = it.purchase.copy(ordered = ordered)) }

                val encodedNotes = TaskMetadata.encode(
                    task.cleanNotes, task.recurrenceRule, task.priority,
                    task.preferredTime, task.purchase.copy(ordered = ordered)
                )
                val result = tasksRepository.updateTaskNotes(taskListId, task.id, encodedNotes)
                result.onFailure { _ ->
                    // Revert
                    applyTaskUpdate(task.id) { it.copy(purchase = it.purchase.copy(ordered = task.purchase.ordered)) }
                    reportActionFailure("Couldn't change the order status. Check the connection and try again.")
                }
            } finally {
                inFlightChanges.end(task.id)
            }
        }
    }

    // ─── Reorder ───

    fun enterReorderMode(taskId: String) {
        _uiState.update { it.copy(reorderModeTaskId = taskId) }
    }

    fun cancelReorderMode() {
        _uiState.update { it.copy(reorderModeTaskId = null) }
    }

    /**
     * Move the reordering task one step up (-1) or down (1) among the tasks shown beside it.
     * Returns false when it cannot move that way (see moveTaskOneStep).
     */
    fun moveReorder(direction: Int): Boolean {
        val state = _uiState.value
        val taskId = state.reorderModeTaskId ?: return false

        val listWithTasks = state.allTaskLists.firstOrNull { lwt ->
            lwt.tasks.any { it.id == taskId }
        } ?: return false

        // The wall sorts by Google position, so the move trades positions with the neighbour.
        // Swapping list slots alone never changed what was shown.
        val movedTasks = moveTaskOneStep(
            listWithTasks.tasks, taskId, direction, LocalDate.now(),
            isPurchasesList = listWithTasks.taskList.isPurchasesList()
        ) ?: return false

        val updatedLists = state.allTaskLists.map { lwt ->
            if (lwt.taskList.id == listWithTasks.taskList.id) {
                lwt.copy(tasks = movedTasks)
            } else lwt
        }
        // A sync that began before this move must not put the tasks back.
        inFlightChanges.touch(orderKey(listWithTasks.taskList.id))
        _uiState.update { it.copy(allTaskLists = updatedLists) }
        return true
    }

    fun confirmReorder() {
        val state = _uiState.value
        val taskId = state.reorderModeTaskId ?: return
        // The move is saving from here, so a sync keeps the order on screen until it returns.
        val savingOrderKey = state.allTaskLists
            .firstOrNull { lwt -> lwt.tasks.any { it.id == taskId } }
            ?.let { orderKey(it.taskList.id) }
        savingOrderKey?.let(inFlightChanges::begin)
        _uiState.update { it.copy(reorderModeTaskId = null) }

        viewModelScope.launch {
            var savingKey = savingOrderKey
            fun finishSaving() {
                savingKey?.let(inFlightChanges::end)
                savingKey = null
            }
            try {
                val taskListId = findTaskListIdForTask(taskId) ?: return@launch
                val listWithTasks = state.allTaskLists.firstOrNull { lwt ->
                    lwt.tasks.any { it.id == taskId }
                } ?: return@launch
                val parentTaskId = listWithTasks.tasks.firstOrNull { it.id == taskId }?.parentId
                val previousTaskId = previousOpenSibling(listWithTasks.tasks, taskId)

                val result = tasksRepository.moveTask(taskListId, taskId, previousTaskId, parentTaskId)
                result.onFailure {
                    reportActionFailure("Couldn't save the new order. Check the connection and try again.")
                    // Google still has the old order, so stop protecting ours and show that one.
                    finishSaving()
                    performRefresh(showSyncIndicator = false)
                }
            } finally {
                finishSaving()
            }
        }
    }

    fun pinTaskToTop(task: Task) {
        viewModelScope.launch {
            val taskListId = findTaskListIdForTask(task.id) ?: return@launch
            // A subtask goes to the top of its parent's subtasks, not out to the top level.
            val result = tasksRepository.moveTask(taskListId, task.id, null, task.parentId)
            result.onSuccess { performRefresh(showSyncIndicator = false) }
            result.onFailure {
                reportActionFailure("Couldn't move that to the top. Check the connection and try again.")
            }
        }
    }

    // ─── Recurrence management ───

    fun setTaskRecurrence(task: Task, rule: RecurrenceRule) {
        viewModelScope.launch {
            val taskListId = findTaskListIdForTask(task.id) ?: return@launch

            // Optimistic update, kept safe from a sync until the save returns
            inFlightChanges.begin(task.id)
            try {
                applyTaskUpdate(task.id) { it.copy(recurrenceRule = rule) }

                val encodedNotes = TaskMetadata.encode(
                    task.cleanNotes, rule, task.priority, task.preferredTime, task.purchase
                )
                val result = tasksRepository.updateTaskNotes(taskListId, task.id, encodedNotes)
                result.onFailure { error ->
                    applyTaskUpdate(task.id) { it.copy(recurrenceRule = task.recurrenceRule) }
                    reportActionFailure("Couldn't set the repeat. Check the connection and try again.")
                }
            } finally {
                inFlightChanges.end(task.id)
            }
        }
    }

    fun removeTaskRecurrence(task: Task) {
        viewModelScope.launch {
            val taskListId = findTaskListIdForTask(task.id) ?: return@launch

            inFlightChanges.begin(task.id)
            try {
                applyTaskUpdate(task.id) { it.copy(recurrenceRule = null) }

                val encodedNotes = TaskMetadata.encode(
                    task.cleanNotes, null, task.priority, task.preferredTime, task.purchase
                )
                val result = tasksRepository.updateTaskNotes(taskListId, task.id, encodedNotes)
                result.onFailure { error ->
                    applyTaskUpdate(task.id) { it.copy(recurrenceRule = task.recurrenceRule) }
                    reportActionFailure("Couldn't remove the repeat. Check the connection and try again.")
                }
            } finally {
                inFlightChanges.end(task.id)
            }
        }
    }

    fun skipRecurrence(task: Task) = completeAndRepeat(task, makeNextCopy = false)

    override fun onCleared() {
        autoSyncJob?.cancel()
        voiceParsingCoordinator.destroy()
        undoTimeoutJob?.cancel()
        syncFeedbackJob?.cancel()
        promotionAnchorExpiryJob?.cancel()
        voiceCaptureManager.rawResultCallback = null
        voiceCaptureManager.destroy()
        connectivityMonitor.destroy()
    }

    private fun findTaskListIdForTask(taskId: String): String? {
        return _uiState.value.allTaskLists
            .firstOrNull { listWithTasks -> listWithTasks.tasks.any { it.id == taskId } }
            ?.taskList
            ?.id
            ?: _uiState.value.selectedTaskListId
    }

    // ── Claude key management (for wall-mode settings) ──

    fun validateAndSaveClaudeKey(rawKey: String) {
        val key = rawKey.trim()
        if (key.isBlank()) {
            _claudeKeyError.value = "Claude key cannot be blank"
            return
        }
        viewModelScope.launch {
            _isValidatingClaudeKey.value = true
            _claudeKeyError.value = null
            claudeCaptureRepository.validateApiKey(key).fold(
                onSuccess = {
                    claudeKeyStore.setApiKey(key)
                    _isValidatingClaudeKey.value = false
                    _claudeKeyPresent.value = true
                    _claudeKeyError.value = null
                },
                onFailure = { error ->
                    _isValidatingClaudeKey.value = false
                    _claudeKeyPresent.value = claudeKeyStore.hasApiKey()
                    _claudeKeyError.value = "Validation failed: ${error.message ?: error.javaClass.simpleName}"
                }
            )
        }
    }

    /** Re-reads the saved key, for when phone mode saved or cleared it. */
    fun refreshClaudeKeyPresent() {
        _claudeKeyPresent.value = claudeKeyStore.hasApiKey()
    }

    fun clearClaudeKey() {
        claudeKeyStore.clearApiKey()
        _claudeKeyPresent.value = false
        _claudeKeyError.value = null
    }
}
