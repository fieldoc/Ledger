package com.example.todowallapp.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.capture.planAddedMessage
import com.example.todowallapp.ui.components.TransientMessageToast
import com.example.todowallapp.ui.components.UndoToast
import com.example.todowallapp.viewmodel.TaskWallViewModel
import com.example.todowallapp.capture.visibleNewListOffer
import com.example.todowallapp.capture.visiblePurchase
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.CalendarViewMode
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskUrgency
import com.example.todowallapp.data.model.WeatherCondition
import com.example.todowallapp.ui.components.Calendar3DayView
import com.example.todowallapp.ui.components.CalendarMonthView
import com.example.todowallapp.ui.components.CalendarWeekView
import com.example.todowallapp.ui.components.CalendarTimeSlot
import com.example.todowallapp.ui.components.ClockHeader
import com.example.todowallapp.ui.components.EVENT_ACTION_COUNT
import com.example.todowallapp.ui.components.SettingsPanel
import com.example.todowallapp.ui.components.SlotDragRange
import com.example.todowallapp.ui.components.ViewSwitcherOption
import com.example.todowallapp.ui.components.ViewSwitcherPill
import com.example.todowallapp.ui.components.wallPillFocus
import com.example.todowallapp.ui.components.taskPickerCloseIndex
import com.example.todowallapp.ui.components.taskPickerFocusableCount
import com.example.todowallapp.ui.components.taskPickerHeaderFocusIndex
import com.example.todowallapp.ui.components.taskPickerResolveHeaderListIndex
import com.example.todowallapp.ui.components.taskPickerResolveTask
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.utils.rememberLayoutDimensions
import com.example.todowallapp.data.model.ThemeMode
import com.example.todowallapp.voice.VoiceInputState
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit


@Composable
fun CalendarScreen(
    selectedDate: LocalDate,
    events: List<CalendarEvent>,
    calendars: List<GoogleCalendar>,
    selectedCalendarId: String,
    hasCalendarScope: Boolean,
    isLoading: Boolean,
    error: String?,
    isOnline: Boolean,
    lastSyncTime: LocalDateTime?,
    lastSyncSuccess: Boolean?,
    /**
     * The pager's current page, read through a function so a page flip halfway through the slide
     * recomposes only the parts that show it, not this whole screen.
     */
    currentPage: () -> Int,
    /** The pager's settled page. Key focus is taken again once a page change has finished. */
    settledPage: () -> Int = currentPage,
    onSwitchPage: (Int) -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onSelectCalendar: (String) -> Unit,
    onRequestCalendarAccess: () -> Unit,
    modifier: Modifier = Modifier,
    isPromotionDraftOpen: Boolean = false,
    slotAnchorTime: LocalDateTime? = null,
    pendingTasksByList: List<Pair<String, List<Task>>> = emptyList(),
    taskListTitleByTaskId: Map<String, String> = emptyMap(),
    taskUrgencyByTaskId: Map<String, TaskUrgency> = emptyMap(),
    onScheduleTaskAtTime: (Task, LocalDateTime) -> Unit = { _, _ -> },
    onScheduleTaskForRange: (Task, LocalDateTime, Int) -> Unit = { _, _, _ -> },
    onCompletePromotedTask: (String) -> Unit = {},
    onRescheduleEvent: (CalendarEvent) -> Unit = {},
    onDeleteCalendarEvent: (CalendarEvent) -> Unit = {},
    calendarViewMode: CalendarViewMode = CalendarViewMode.MONTH,
    eventsForRange: Map<LocalDate, List<CalendarEvent>> = emptyMap(),
    onViewModeChange: (CalendarViewMode) -> Unit = {},
    onDaySelectedFromGrid: (LocalDate) -> Unit = {},
    weatherForecast: Map<LocalDate, WeatherCondition> = emptyMap(),
    // Settings
    themeMode: ThemeMode = ThemeMode.AUTO,
    lightStartHour: Int = 8,
    lightEndHour: Int = 19,
    sleepStartHour: Int = 23,
    sleepEndHour: Int = 7,
    syncIntervalMinutes: Int = 5,
    onThemeSettingsChange: (ThemeMode, Int, Int) -> Unit = { _, _, _ -> },
    onSleepScheduleChange: (Int, Int) -> Unit = { _, _ -> },
    onSyncIntervalChange: (Int) -> Unit = {},
    claudeKeyPresent: Boolean = false,
    isValidatingClaudeKey: Boolean = false,
    claudeKeyError: String? = null,
    onSaveClaudeKey: (String) -> Unit = {},
    onClearClaudeKey: () -> Unit = {},
    weatherLocation: String = "",
    weatherApiKeyPresent: Boolean = false,
    onSaveWeatherLocation: (String) -> Unit = {},
    onSaveWeatherApiKey: (String) -> Unit = {},
    onClearWeatherApiKey: () -> Unit = {},
    onSearchCities: (suspend (String) -> List<String>) = { emptyList() },
    onDismissCalendarError: () -> Unit = {},
    onSwitchMode: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onPlanDay: () -> Unit = {},
    onRefresh: (() -> Unit)? = null,
    // Day Organizer
    dayOrganizerState: DayOrganizerState = DayOrganizerState.Idle,
    onStartDayOrganizer: () -> Unit = {},
    onAcceptDayPlan: () -> Unit = {},
    onAdjustDayPlan: () -> Unit = {},
    onAnswerDayPlanQuestion: () -> Unit = {},
    onPlanDayWithoutAnswer: () -> Unit = {},
    onCancelDayOrganizer: () -> Unit = {},
    onRetryDayOrganizer: () -> Unit = {},
    onPlanAnywayDayOrganizer: () -> Unit = {},
    onRetryFailedDayPlanBlocks: (List<PlanBlock>) -> Unit = {},
    onDayOrganizerFocusChange: (Int) -> Unit = {},
    // Unified voice
    voiceState: VoiceInputState = VoiceInputState.Idle,
    voiceAmplitude: StateFlow<Float> = SilentVoiceAmplitude,
    // True when the host already paints the same page colour behind this screen.
    hostPaintsPageColour: Boolean = false,
    onStartUnifiedVoice: () -> Unit = {},
    onStopVoice: () -> Unit = {},
    onRetryVoice: () -> Unit = {},
    onCancelVoice: () -> Unit = {},
    onConfirmVoice: (targetListId: String?) -> Unit = {},
    onDismissVoiceError: () -> Unit = {},
    onToggleVoiceNewList: () -> Unit = {},
    onToggleVoicePurchase: () -> Unit = {},
    voiceDefaultListName: String? = null,
    onSaveAndPlanVoice: () -> Unit = {},
    voiceStateIdle: Boolean = true,
    hasSeenPlanDayHint: Boolean = true,
    onDismissPlanDayHint: () -> Unit = {},
    // Day Organizer block management
    onSetPendingRemoveBlock: (Int?) -> Unit = {},
    onConfirmRemoveBlock: (Int) -> Unit = {},
    taskNameById: Map<String, String> = emptyMap(),
    planBlocks: List<PlanBlock> = emptyList(),
    recentlyCreatedEventIds: Set<String> = emptySet(),
    // Energy profile for SettingsPanel
    energyProfile: EnergyProfile = EnergyProfile.BALANCED,
    onEnergyProfileChange: (EnergyProfile) -> Unit = {},
    // True while an overlay on this page owns the encoder, so the wall's idle timer pauses, as it
    // does for the tasks page's overlays.
    onHoldAwakeChange: (Boolean) -> Unit = {},
    // Undo for an accepted day plan. Shown on this page as well as the tasks page. It is a focus
    // stop one detent counter-clockwise from where focus was; a click on it undoes (UndoFocus).
    planUndoState: TaskWallViewModel.PlanUndoState? = null,
    onUndoPlanAcceptance: () -> Unit = {},
    onDismissPlanUndo: () -> Unit = {},
    // The wall's short messages (undo results, "Removed 5 events"), drawn here as on the tasks page.
    transientMessage: String? = null,
    // A short line for the day planner's card (an answer not heard, a change that failed).
    plannerNotice: String? = null
) {
    val startDayOrganizerWithPermission = rememberMicPermissionAction(
        onGranted = onStartDayOrganizer,
        beforeCheck = onDismissPlanDayHint
    )
    val startUnifiedVoiceWithPermission = rememberMicPermissionAction(onGranted = onStartUnifiedVoice)
    val plannerHandlers = PlannerHandlers(
        onMoveFocus = onDayOrganizerFocusChange,
        onSetPendingRemove = onSetPendingRemoveBlock,
        onConfirmRemove = onConfirmRemoveBlock,
        onAccept = onAcceptDayPlan,
        onAdjust = onAdjustDayPlan,
        onCancel = onCancelDayOrganizer,
        onRetry = onRetryDayOrganizer,
        onPlanAnyway = onPlanAnywayDayOrganizer,
        onRetryFailedBlocks = onRetryFailedDayPlanBlocks,
        onAnswerQuestion = onAnswerDayPlanQuestion,
        onPlanWithoutAnswer = onPlanDayWithoutAnswer
    )

    val focusRequester = remember { FocusRequester() }
    val displayMonth = remember(selectedDate) { selectedDate.withDayOfMonth(1) }
    val dims = rememberLayoutDimensions()
    var selectedEventId by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    // The header control that holds encoder focus, or null while focus is in the grid.
    // Order and rules: see CalendarHeaderStop and calendarHeaderStep. Focus starts on the
    // Tasks/Calendar switcher each time the page opens, as on the tasks page.
    var headerFocus by remember { mutableStateOf<CalendarHeaderStop?>(CalendarHeaderStop.PAGE_SWITCHER) }
    var showTaskPicker by remember { mutableStateOf(false) }
    var taskPickerSlotTime by remember { mutableStateOf<LocalDateTime?>(null) }
    var taskPickerFocusIndex by remember { mutableIntStateOf(0) }
    var taskPickerExpandedList by remember { mutableIntStateOf(0) }
    var pendingDragRange by remember { mutableStateOf<SlotDragRange?>(null) }
    var showEventAction by remember { mutableStateOf(false) }
    var eventActionTarget by remember { mutableStateOf<CalendarEvent?>(null) }
    var eventActionFocus by remember { mutableIntStateOf(0) }
    // When an encoder click opened the event menu, so the tail of that click (a double press)
    // cannot run its first row, "Complete task".
    var eventMenuOpenedAtMs by remember { mutableLongStateOf(Long.MIN_VALUE) }
    var voicePreviewFocus by remember { mutableIntStateOf(0) }
    // The voice draft's task list. The encoder scrolls it when the draft is longer than the card.
    val voiceDraftScrollState = remember { ScrollState(0) }
    val voiceDraftScrollStepPx = with(LocalDensity.current) { 96.dp.toPx() }
    val voiceScrollScope = rememberCoroutineScope()
    val voiceDraftTasks = (voiceState as? VoiceInputState.Preview)?.response?.tasks
    LaunchedEffect(voiceState is VoiceInputState.Preview, voiceDraftTasks) {
        if (voiceState is VoiceInputState.Preview) voiceDraftScrollState.scrollTo(0)
    }
    var voiceErrorFocus by remember { mutableIntStateOf(0) } // 0=Retry, 1=Dismiss

    // 3-day view state — columns are [selectedDate, +1, +2]. The cursor is placed where the view
    // opens and where the grid gains encoder focus (see threeDayEntryCursor), and moved by the
    // dial; the view scrolls to keep it on screen.
    var threeDayCursor by remember {
        mutableStateOf(threeDayEntryCursor(selectedDate, LocalDateTime.now(), firstVisibleSlot = 0))
    }
    // The first whole row the 3-day view has on screen, reported by the view.
    var threeDayFirstVisibleSlot by remember { mutableIntStateOf(0) }
    val threeDaySelectedColumn = threeDayCursor.column
    val threeDaySlotIndex = threeDayCursor.slot
    // The slots are built only while the 3-day view is the one shown. The last set is kept, so
    // the 3-day view that is fading out when the user leaves it still has its rows to draw.
    val lastThreeDaySlots = remember { arrayOfNulls<List<List<CalendarTimeSlot>>>(1) }
    val threeDaySlots = if (calendarViewMode == CalendarViewMode.THREE_DAY) {
        remember(selectedDate, eventsForRange) {
            buildThreeDaySlots(selectedDate, eventsForRange.values.flatten())
        }.also { lastThreeDaySlots[0] = it }
    } else {
        lastThreeDaySlots[0] ?: emptyList()
    }
    val threeDaySlotCount = threeDaySlots.firstOrNull()?.size ?: 0

    // The view only changes when the user changes it. A switch to 3-day on entering landscape
    // used to sit here; every view now lays itself out for landscape on its own.

    // The date the encoder is on. See CalendarDateCursor: stepping from the composed date
    // dropped detents when the dial was turned faster than the screen recomposed.
    val dateCursor = remember { CalendarDateCursor(selectedDate) }
    SideEffect { dateCursor.sync(selectedDate) }

    fun resetThreeDayCursor(start: LocalDate, firstVisibleSlot: Int = 0) {
        threeDayCursor = threeDayEntryCursor(start, LocalDateTime.now(), firstVisibleSlot)
    }

    // Which date the user picked on purpose this visit, and the date to keep when a turn back
    // leaves the grid. See CalendarSelectionMemory.
    val selectionMemory = remember { CalendarSelectionMemory() }

    // Moves the selection to [target] through the date cursor, so the next detent counts from it.
    fun selectThrough(target: LocalDate) {
        val from = dateCursor.current
        if (target != from) onSelectDate(dateCursor.step(ChronoUnit.DAYS.between(from, target)))
    }

    // The view mode changes only here: a click on the view-mode control, or a click on a day,
    // which drills in. Rotation never changes it.
    fun changeViewMode(mode: CalendarViewMode, date: LocalDate = dateCursor.current) {
        if (mode == CalendarViewMode.THREE_DAY) resetThreeDayCursor(date)
        onViewModeChange(mode)
    }

    // From the header (click or tap on the view-mode control): the new view shows the period
    // holding the date the user chose this visit, otherwise today. In 3-day the cursor then starts
    // on the current time when today is one of the three days.
    fun changeViewModeFromHeader(mode: CalendarViewMode) {
        val target = selectionMemory.dateForNewView(dateCursor.current, LocalDate.now())
        selectThrough(target)
        changeViewMode(mode, target)
    }

    // Previous and next, from the encoder or a tap: a month, a week or a day, as the view draws.
    fun stepPeriod(forward: Boolean) {
        selectionMemory.onChosen()
        val from = dateCursor.current
        val target = calendarPeriodStep(from, calendarViewMode, forward)
        onSelectDate(dateCursor.step(ChronoUnit.DAYS.between(from, target)))
        if (calendarViewMode == CalendarViewMode.THREE_DAY) {
            // Keep the rows on screen where they are unless today comes into view.
            resetThreeDayCursor(target, threeDayFirstVisibleSlot)
        }
    }

    // Key focus. The encoder's keys only reach this page while the Column below holds Compose
    // focus. It used to be requested once, on first composition, and never again, so once a trip
    // to the tasks page and back left it without focus the dial stayed dead until a touch on the
    // tasks tab. Now, while this is the current page and nothing else owns the encoder, focus is
    // requested after every page change, rotation, resume, window focus gain and overlay close,
    // and again whenever it is lost.
    val configuration = LocalConfiguration.current
    val isWindowFocused = LocalWindowInfo.current.isWindowFocused
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeCount by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeCount++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var hasKeyFocus by remember { mutableStateOf(false) }
    val onCalendarPageEntered = {
        selectionMemory.onPageEntered()
        headerFocus = CalendarHeaderStop.PAGE_SWITCHER
    }
    // Settings, the task picker and the event actions hold the wall awake while this page is in
    // front. (Voice, the day planner and the promotion sheet are held awake by MainActivity.)
    CalendarPageEffects(
        currentPage = currentPage,
        settledPage = settledPage,
        overlayOpen = showSettings || showTaskPicker || showEventAction,
        orientation = configuration.orientation,
        screenWidthDp = configuration.screenWidthDp,
        resumeCount = resumeCount,
        isWindowFocused = isWindowFocused,
        showSettings = showSettings,
        isPromotionDraftOpen = isPromotionDraftOpen,
        hasKeyFocus = hasKeyFocus,
        focusRequester = focusRequester,
        onPageEntered = onCalendarPageEntered,
        onHoldAwakeChange = onHoldAwakeChange
    )

    // Scheduling onto a day that has already gone is blocked with a quiet line, not the picker.
    var showPastDayNotice by remember { mutableStateOf(false) }
    LaunchedEffect(showPastDayNotice) {
        if (showPastDayNotice) {
            delay(3_000)
            showPastDayNotice = false
        }
    }
    fun openTaskPicker(time: LocalDateTime, range: SlotDragRange? = null) {
        if (time.toLocalDate().isBefore(LocalDate.now())) {
            pendingDragRange = null
            showPastDayNotice = true
            return
        }
        pendingDragRange = range
        showTaskPicker = true
        taskPickerSlotTime = time
        taskPickerFocusIndex = 0
        taskPickerExpandedList = 0
    }

    val currentOnHoldAwakeChange by rememberUpdatedState(onHoldAwakeChange)
    DisposableEffect(Unit) {
        onDispose { currentOnHoldAwakeChange(false) }
    }

    // Only the element that has encoder focus shows the coral ring. While focus is in the
    // header or an overlay, the selected day falls back to a neutral outline.
    // While the plan's undo toast holds the encoder, nothing else shows focus.
    var undoFocus by remember { mutableStateOf(UndoFocus()) }
    val undoToastIds = listOfNotNull(planUndoState?.let { planUndoStopId(it.serial) })
    val toastHoldsFocus = undoFocus.focusedAmong(undoToastIds) != null
    val shownHeaderFocus = headerFocus.takeIf { !toastHoldsFocus }
    val isContentFocused = headerFocus == null && !showSettings && !showTaskPicker && !showEventAction &&
        !toastHoldsFocus

    // Reset voice error focus when entering Error state
    LaunchedEffect(voiceState) {
        if (voiceState is VoiceInputState.Error) {
            voiceErrorFocus = 0
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            // Warm page colour, the same as the tasks page, so the tone holds across pages.
            .then(
                if (hostPaintsPageColour) Modifier
                else Modifier.background(LocalWallColors.current.surfaceBackground)
            )
            .onFocusChanged { hasKeyFocus = it.hasFocus }
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onKeyEvent false

                // Dismiss first-use hint on any encoder input
                if (!hasSeenPlanDayHint) onDismissPlanDayHint()
                if (showPastDayNotice) showPastDayNotice = false

                // Plan undo toast as a focus stop (see UndoFocus): counter-clockwise from where focus
                // was puts the glow on it, a click there undoes, clockwise goes back, and a further
                // counter-clockwise turn releases it and moves one item up. A click
                // anywhere else is never Undo. Overlays that own the encoder come first.
                if (planUndoState != null &&
                    voiceState is VoiceInputState.Idle &&
                    dayOrganizerState is DayOrganizerState.Idle &&
                    !showSettings && !showTaskPicker && !showEventAction && !isPromotionDraftOpen
                ) {
                    if (keyEvent.key in ROTATION_KEYS) {
                        val result = undoFocusTurn(
                            state = undoFocus,
                            toasts = undoToastIds,
                            focusKey = headerFocus?.name ?: "grid:${dateCursor.current}:$threeDayCursor",
                            counterClockwise = isCounterClockwiseKey(keyEvent.key)
                        )
                        undoFocus = result.state
                        if (result.turn != UndoTurn.NOT_HANDLED) return@onKeyEvent true
                    } else if (keyEvent.key in listOf(Key.Enter, Key.NumPadEnter, Key.Spacebar) &&
                        undoFocusClick(undoFocus, undoToastIds) != null
                    ) {
                        undoFocus = undoFocus.copy(focused = null)
                        onUndoPlanAcceptance()
                        return@onKeyEvent true
                    }
                }

                // Voice overlay active — handle encoder navigation
                if (voiceState !is VoiceInputState.Idle) {
                    when (voiceState) {
                        is VoiceInputState.Listening -> {
                            if (keyEvent.key in listOf(Key.Enter, Key.NumPadEnter, Key.Spacebar)) {
                                onStopVoice()
                            }
                        }
                        is VoiceInputState.Preview -> {
                            val hasNewListRow = voiceState.response.visibleNewListOffer() != null
                            val hasPlanRow = showsSaveAndPlanRow(voiceState.response, hasCalendarScope)
                            val hasPurchaseRow = voiceState.response.visiblePurchase() != null
                            when (keyEvent.key) {
                                Key.DirectionRight, Key.DirectionDown, Key.DirectionLeft, Key.DirectionUp -> {
                                    val forward = keyEvent.key == Key.DirectionRight || keyEvent.key == Key.DirectionDown
                                    when (val turn = voicePreviewTurn(
                                        current = voicePreviewFocus,
                                        forward = forward,
                                        hasNewListRow = hasNewListRow,
                                        canScrollDown = voiceDraftScrollState.canScrollForward,
                                        canScrollUp = voiceDraftScrollState.canScrollBackward,
                                        hasPlanRow = hasPlanRow,
                                        hasPurchaseRow = hasPurchaseRow
                                    )) {
                                        is VoicePreviewTurn.Focus -> voicePreviewFocus = turn.row
                                        VoicePreviewTurn.ScrollDown -> voiceScrollScope.launch {
                                            voiceDraftScrollState.animateScrollBy(voiceDraftScrollStepPx)
                                        }
                                        VoicePreviewTurn.ScrollUp -> voiceScrollScope.launch {
                                            voiceDraftScrollState.animateScrollBy(-voiceDraftScrollStepPx)
                                        }
                                    }
                                }
                                Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                                    when (voicePreviewFocus) {
                                        // Switching the row keeps focus on it.
                                        VOICE_FOCUS_NEW_LIST -> onToggleVoiceNewList()
                                        VOICE_FOCUS_PURCHASE -> onToggleVoicePurchase()
                                        VOICE_FOCUS_SAVE_AND_PLAN -> {
                                            onSaveAndPlanVoice()
                                            voicePreviewFocus = VOICE_FOCUS_CONFIRM
                                        }
                                        VOICE_FOCUS_CANCEL -> {
                                            onCancelVoice()
                                            voicePreviewFocus = VOICE_FOCUS_CONFIRM
                                        }
                                        else -> {
                                            onConfirmVoice(null)
                                            voicePreviewFocus = VOICE_FOCUS_CONFIRM
                                        }
                                    }
                                }
                                else -> {}
                            }
                        }
                        is VoiceInputState.Error -> {
                            val errorState = voiceState
                            when (keyEvent.key) {
                                Key.DirectionRight, Key.DirectionDown, Key.DirectionLeft, Key.DirectionUp -> {
                                    if (errorState.canRetry) {
                                        voiceErrorFocus = if (voiceErrorFocus == 0) 1 else 0
                                    }
                                }
                                Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                                    if (errorState.canRetry && voiceErrorFocus == 0) {
                                        onRetryVoice()
                                    } else {
                                        onDismissVoiceError()
                                    }
                                }
                                else -> {}
                            }
                        }
                        else -> {}
                    }
                    return@onKeyEvent true  // Consume all input when voice overlay is active
                }

                // Day Organizer active — consume all encoder input. One key map for every card
                // (see plannerKeyAction): rotate moves the focus mark, click runs the focused row.
                val orgState = dayOrganizerState
                if (orgState !is DayOrganizerState.Idle) {
                    val plannerKey = when (keyEvent.key) {
                        Key.DirectionDown, Key.DirectionRight -> PlannerKey.NEXT
                        Key.DirectionUp, Key.DirectionLeft -> PlannerKey.PREVIOUS
                        Key.Enter, Key.NumPadEnter, Key.Spacebar -> PlannerKey.CLICK
                        Key.Escape, Key.Back -> PlannerKey.BACK
                        else -> null
                    }
                    if (plannerKey != null) {
                        runPlannerAction(plannerKeyAction(orgState, plannerKey), plannerHandlers)
                    }
                    return@onKeyEvent true  // Consume all input when overlay is active
                }

                // Settings panel open — encoder click dismisses, all other keys consumed
                if (showSettings) {
                    if (keyEvent.key in listOf(Key.Enter, Key.NumPadEnter, Key.Spacebar)) {
                        showSettings = false
                    }
                    return@onKeyEvent true
                }

                // Task picker and event action menu come before the header and view-mode
                // handlers: THREE_DAY returns for every key, so placed after it these
                // overlays never saw the encoder and could not be used or closed.
                // Task picker overlay intercepts keys when visible
                if (showTaskPicker) {
                    val focusCount = taskPickerFocusableCount(pendingTasksByList, taskPickerExpandedList)
                    when (keyEvent.key) {
                        Key.DirectionUp, Key.DirectionLeft -> {
                            if (taskPickerFocusIndex > 0) {
                                taskPickerFocusIndex -= 1
                                // Auto-expand if focus lands on a different list header
                                val headerIdx = taskPickerResolveHeaderListIndex(
                                    pendingTasksByList, taskPickerExpandedList, taskPickerFocusIndex
                                )
                                if (headerIdx >= 0 && headerIdx != taskPickerExpandedList) {
                                    taskPickerExpandedList = headerIdx
                                    // Recalc focus: we moved up onto a header that just expanded.
                                    // The header's position shifts because the old list collapsed.
                                    taskPickerFocusIndex = taskPickerHeaderFocusIndex(
                                        pendingTasksByList, headerIdx, headerIdx
                                    )
                                }
                            }
                            return@onKeyEvent true
                        }
                        Key.DirectionDown, Key.DirectionRight -> {
                            if (taskPickerFocusIndex < focusCount - 1) {
                                taskPickerFocusIndex += 1
                                val headerIdx = taskPickerResolveHeaderListIndex(
                                    pendingTasksByList, taskPickerExpandedList, taskPickerFocusIndex
                                )
                                if (headerIdx >= 0 && headerIdx != taskPickerExpandedList) {
                                    taskPickerExpandedList = headerIdx
                                    taskPickerFocusIndex = taskPickerHeaderFocusIndex(
                                        pendingTasksByList, headerIdx, headerIdx
                                    )
                                }
                            }
                            return@onKeyEvent true
                        }
                        Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                            // Close row (always last): click closes without scheduling.
                            if (taskPickerFocusIndex ==
                                taskPickerCloseIndex(pendingTasksByList, taskPickerExpandedList)
                            ) {
                                showTaskPicker = false
                                taskPickerSlotTime = null
                                taskPickerFocusIndex = 0
                                taskPickerExpandedList = 0
                                pendingDragRange = null
                                return@onKeyEvent true
                            }
                            val selectedTask = taskPickerResolveTask(
                                pendingTasksByList, taskPickerExpandedList, taskPickerFocusIndex
                            )
                            if (selectedTask != null) {
                                // Task row confirmed — schedule it
                                val time = taskPickerSlotTime
                                if (time != null) {
                                    val dragDuration = pendingDragRange?.durationMinutes
                                    if (dragDuration != null && dragDuration > 0) {
                                        onScheduleTaskForRange(selectedTask, time, dragDuration)
                                    } else {
                                        onScheduleTaskAtTime(selectedTask, time)
                                    }
                                }
                                showTaskPicker = false
                                taskPickerSlotTime = null
                                taskPickerFocusIndex = 0
                                taskPickerExpandedList = 0
                                pendingDragRange = null
                            } else {
                                // Header confirmed — move focus to first task in this list
                                val headerIdx = taskPickerResolveHeaderListIndex(
                                    pendingTasksByList, taskPickerExpandedList, taskPickerFocusIndex
                                )
                                if (headerIdx >= 0) {
                                    taskPickerExpandedList = headerIdx
                                    taskPickerFocusIndex = taskPickerHeaderFocusIndex(
                                        pendingTasksByList, headerIdx, headerIdx
                                    ) + 1 // move past header to first task
                                }
                            }
                            return@onKeyEvent true
                        }
                        Key.Escape, Key.Back -> {
                            showTaskPicker = false
                            taskPickerSlotTime = null
                            taskPickerFocusIndex = 0
                            taskPickerExpandedList = 0
                            pendingDragRange = null
                            return@onKeyEvent true
                        }
                        else -> {
                            showTaskPicker = false
                            taskPickerSlotTime = null
                            taskPickerFocusIndex = 0
                            taskPickerExpandedList = 0
                            return@onKeyEvent true
                        }
                    }
                }

                // Event action menu intercepts keys when visible
                val actionTarget = eventActionTarget
                if (showEventAction && actionTarget != null) {
                    when (keyEvent.key) {
                        Key.DirectionUp, Key.DirectionLeft -> {
                            if (eventActionFocus > 0) eventActionFocus -= 1
                            return@onKeyEvent true
                        }
                        Key.DirectionDown, Key.DirectionRight -> {
                            if (eventActionFocus < EVENT_ACTION_COUNT - 1) eventActionFocus += 1
                            return@onKeyEvent true
                        }
                        Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                            val sinceOpenMs = keyEvent.nativeKeyEvent.eventTime - eventMenuOpenedAtMs
                            if (sinceOpenMs in 0 until DOUBLE_CLICK_WINDOW_MS) return@onKeyEvent true
                            val target = actionTarget
                            when (eventActionFocus) {
                                0 -> target.sourceTaskId?.let { onCompletePromotedTask(it) }
                                1 -> onRescheduleEvent(target)
                                2 -> onDeleteCalendarEvent(target)
                            }
                            showEventAction = false
                            eventActionTarget = null
                            eventActionFocus = 0
                            return@onKeyEvent true
                        }
                        else -> {
                            showEventAction = false
                            eventActionTarget = null
                            eventActionFocus = 0
                            return@onKeyEvent true
                        }
                    }
                }

                val isCw = keyEvent.key == Key.DirectionRight || keyEvent.key == Key.DirectionDown
                val isCcw = keyEvent.key == Key.DirectionLeft || keyEvent.key == Key.DirectionUp
                val isClick = keyEvent.key in listOf(Key.Enter, Key.NumPadEnter, Key.Spacebar)

                // Header. Encoder order: view switcher, Voice, Settings, previous, next, view mode,
                // then the grid. Counter-clockwise at the view switcher stays there. The voice and
                // day-organizer guards above return first, so the Voice button is always visible here.
                val focusedStop = headerFocus
                if (focusedStop != null) {
                    if (isCw || isCcw) {
                        val nextStop = calendarHeaderStep(
                            current = focusedStop,
                            clockwise = isCw,
                            stops = calendarHeaderStops(voiceVisible = true)
                        )
                        headerFocus = nextStop
                        if (nextStop == null && calendarViewMode == CalendarViewMode.THREE_DAY) {
                            // Entering the 3-day grid: start on the current time when today is
                            // shown, otherwise on the first row on screen.
                            resetThreeDayCursor(selectedDate, threeDayFirstVisibleSlot)
                        }
                    } else if (isClick) {
                        when (focusedStop) {
                            CalendarHeaderStop.PAGE_SWITCHER -> { onSwitchPage(0) }
                            CalendarHeaderStop.VOICE -> { startUnifiedVoiceWithPermission() }
                            CalendarHeaderStop.SETTINGS -> { showSettings = true }
                            CalendarHeaderStop.PREVIOUS -> { stepPeriod(forward = false) }
                            CalendarHeaderStop.NEXT -> { stepPeriod(forward = true) }
                            CalendarHeaderStop.VIEW_MODE -> {
                                changeViewModeFromHeader(nextCalendarViewMode(calendarViewMode))
                            }
                        }
                    }
                    return@onKeyEvent true
                }

                // Without calendar access the grid is the access card: a click asks for access,
                // counter-clockwise goes back to the header's last control.
                if (!hasCalendarScope) {
                    if (isCcw) {
                        headerFocus = CalendarHeaderStop.VIEW_MODE
                    } else if (isClick) {
                        onRequestCalendarAccess()
                    }
                    return@onKeyEvent isCw || isCcw || isClick
                }

                // MONTH and WEEK: one detent moves one day. Clockwise past the last drawn day moves
                // into the next month or week; counter-clockwise before the first drawn day (the 1st,
                // or the Sunday) goes to the header's last control. A click drills in a level.
                if (calendarViewMode == CalendarViewMode.MONTH || calendarViewMode == CalendarViewMode.WEEK) {
                    val eventTimeMs = keyEvent.nativeKeyEvent.eventTime
                    if (isCw) {
                        selectionMemory.onChosen()
                        onSelectDate(dateCursor.step(1))
                    } else if (isCcw) {
                        if (isFirstGridDay(dateCursor.current, calendarViewMode)) {
                            // Leaving for the header. The days walked back on the way here were
                            // the route, not a choice: the selection goes back to where the turn began.
                            selectThrough(selectionMemory.onLeaveGrid(dateCursor.current, eventTimeMs))
                            headerFocus = CalendarHeaderStop.VIEW_MODE
                        } else {
                            selectionMemory.onStepBack(dateCursor.current, eventTimeMs)
                            onSelectDate(dateCursor.step(-1))
                        }
                    } else if (isClick) {
                        selectionMemory.onChosen()
                        val day = dateCursor.current
                        onDaySelectedFromGrid(day)
                        changeViewMode(
                            if (calendarViewMode == CalendarViewMode.MONTH) CalendarViewMode.WEEK
                            else CalendarViewMode.THREE_DAY,
                            day
                        )
                    } else {
                        return@onKeyEvent false
                    }
                    return@onKeyEvent true
                }

                // THREE_DAY: one detent moves one half-hour row, wrapping into the next or previous
                // day column. Clockwise past the third day's last row moves the view on one day;
                // counter-clockwise before the first day's first row goes to the header. A click on
                // an empty row opens the task picker.
                if (calendarViewMode == CalendarViewMode.THREE_DAY) {
                    if (isCw || isCcw) {
                        when (val move = threeDayRotate(threeDayCursor, clockwise = isCw, slotCount = threeDaySlotCount)) {
                            is ThreeDayMove.To -> { threeDayCursor = move.cursor }
                            is ThreeDayMove.NextDay -> {
                                selectionMemory.onChosen()
                                onSelectDate(dateCursor.step(1))
                                threeDayCursor = ThreeDayCursor(column = 2, slot = 0)
                            }
                            is ThreeDayMove.ToHeader -> { headerFocus = CalendarHeaderStop.VIEW_MODE }
                        }
                    } else if (isClick) {
                        val slot = threeDaySlots.getOrNull(threeDaySelectedColumn)
                            ?.getOrNull(threeDaySlotIndex)
                        if (slot != null && slot.events.isEmpty()) {
                            openTaskPicker(slot.start)
                        } else {
                            // A scheduled task on this row opens its menu (Complete, Reschedule,
                            // Remove, Cancel), as a tap on the block does. An ordinary event has
                            // no menu.
                            slot?.events?.firstOrNull { it.isPromotedTask }?.let { event ->
                                eventActionTarget = event
                                eventActionFocus = 0
                                showEventAction = true
                                eventMenuOpenedAtMs = keyEvent.nativeKeyEvent.eventTime
                            }
                        }
                    } else {
                        return@onKeyEvent false
                    }
                    return@onKeyEvent true
                }

                false
            }
            .padding(
                top = dims.topPadding,
                start = dims.horizontalPadding,
                end = dims.horizontalPadding,
                // The page dots sit over the bottom of the screen (8 dp up, about 14 dp tall), so
                // every view stops above them in both orientations.
                bottom = 32.dp
            ),
        verticalArrangement = Arrangement.spacedBy(dims.calendarElementSpacing)
    ) {
        // One row, left to right in the encoder's order: view switcher, Voice, the clock (not a
        // stop), Settings. The fixed-size controls are measured first and the clock gets only the
        // width that is left, so at 600 dp nothing can sit on top of anything else.
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PageSwitcherPill(
                    currentPage = currentPage,
                    focused = shownHeaderFocus == CalendarHeaderStop.PAGE_SWITCHER,
                    onSelect = { key ->
                        headerFocus = CalendarHeaderStop.PAGE_SWITCHER
                        onSwitchPage(if (key == "tasks") 0 else 1)
                    }
                )
                if (voiceState is VoiceInputState.Idle && dayOrganizerState is DayOrganizerState.Idle) {
                    VoiceButton(
                        isFocused = shownHeaderFocus == CalendarHeaderStop.VOICE,
                        onClick = startUnifiedVoiceWithPermission
                    )
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    ClockHeader(
                        isAmbientMode = false,
                        // Portrait (600 dp wide) has no room for the full date and sync text.
                        compact = configuration.screenWidthDp < 720,
                        isOnline = isOnline,
                        lastSyncTime = lastSyncTime,
                        lastSyncSuccess = lastSyncSuccess,
                        onSyncClick = onRefresh
                    )
                }
                CalendarSettingsButton(
                    isFocused = shownHeaderFocus == CalendarHeaderStop.SETTINGS,
                    onClick = { showSettings = true }
                )
            }

            // First-use discovery hint for Voice button
            val voiceBtnVisible = voiceState is VoiceInputState.Idle &&
                dayOrganizerState is DayOrganizerState.Idle
            if (voiceBtnVisible && !hasSeenPlanDayHint) {
                PlanDayHint(onDismiss = onDismissPlanDayHint)
            }
        }

        // Title on the left, previous and next together on the right: the next two stops.
        DateAndCalendarBar(
            selectedDate = selectedDate,
            calendars = calendars,
            selectedCalendarId = selectedCalendarId,
            hasCalendarScope = hasCalendarScope,
            calendarViewMode = calendarViewMode,
            isPreviousFocused = shownHeaderFocus == CalendarHeaderStop.PREVIOUS,
            isNextFocused = shownHeaderFocus == CalendarHeaderStop.NEXT,
            onPrevious = { stepPeriod(forward = false) },
            onNext = { stepPeriod(forward = true) }
        )

        // Calendar view mode: the header's last stop. A click moves Month, Week, 3-day, Month.
        ViewSwitcherPill(
            options = listOf(
                ViewSwitcherOption(key = "MONTH", label = "Month"),
                ViewSwitcherOption(key = "WEEK", label = "Week"),
                ViewSwitcherOption(key = "THREE_DAY", label = "3-Day")
            ),
            selectedKey = calendarViewMode.name,
            onSelect = { key -> changeViewModeFromHeader(CalendarViewMode.valueOf(key)) },
            modifier = Modifier.wallPillFocus(focused = shownHeaderFocus == CalendarHeaderStop.VIEW_MODE)
        )

        when {
            !hasCalendarScope -> {
                AccessRequiredCard(onRequestCalendarAccess = onRequestCalendarAccess)
            }

            // Only before anything has loaded. Every date change reloads the range, and a
            // spinner in place of the view then flashed on each detent and rebuilt the view.
            isLoading && eventsForRange.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = LocalWallColors.current.accentPrimary)
                }
            }

            else -> {
                if (!error.isNullOrBlank()) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalWallColors.current.textSecondary,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .clickable { onDismissCalendarError() }
                    )
                }
                if (showPastDayNotice) {
                    Text(
                        text = "That day has passed. Pick today or a later day.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalWallColors.current.textSecondary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
                AnimatedContent(
                    targetState = calendarViewMode,
                    transitionSpec = {
                        fadeIn(tween(220)) togetherWith fadeOut(tween(120))
                    },
                    label = "calendarViewMode",
                    modifier = Modifier.fillMaxSize()
                ) { mode ->
                    when (mode) {
                        CalendarViewMode.MONTH -> CalendarMonthView(
                            displayMonth = displayMonth,
                            selectedDate = selectedDate,
                            showFocus = isContentFocused,
                            eventsForRange = eventsForRange,
                            weatherForecast = weatherForecast,
                            onDaySelected = { date ->
                                selectionMemory.onChosen()
                                onDaySelectedFromGrid(date)
                                changeViewMode(CalendarViewMode.WEEK, date)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                        CalendarViewMode.WEEK -> CalendarWeekView(
                            eventsForRange = eventsForRange,
                            selectedDate = selectedDate,
                            showFocus = isContentFocused,
                            weatherForecast = weatherForecast,
                            onDaySelected = { date ->
                                selectionMemory.onChosen()
                                onDaySelectedFromGrid(date)
                                changeViewMode(CalendarViewMode.THREE_DAY, date)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                        CalendarViewMode.THREE_DAY -> Calendar3DayView(
                            startDate = selectedDate,
                            daySlots = threeDaySlots,
                            selectedDayOffset = threeDaySelectedColumn,
                            // The cursor row is always passed so the view keeps it on screen; it is
                            // only highlighted while encoder focus is in the grid (showFocus).
                            selectedSlotIndex = threeDaySlotIndex,
                            showFocus = isContentFocused,
                            onFirstVisibleSlotChange = { threeDayFirstVisibleSlot = it },
                            selectedEventId = selectedEventId,
                            taskListTitleByTaskId = taskListTitleByTaskId,
                            taskUrgencyByTaskId = taskUrgencyByTaskId,
                            onSlotActivated = { date, time ->
                                val daySlots = threeDaySlots.getOrNull(
                                    threeDayDates(selectedDate).indexOf(date)
                                )
                                val slot = daySlots?.firstOrNull { it.start == time }
                                if (slot != null && slot.events.isEmpty()) {
                                    openTaskPicker(time)
                                }
                            },
                            onEventActivated = { event ->
                                if (event.isPromotedTask) {
                                    eventActionTarget = event
                                    eventActionFocus = 0
                                    showEventAction = true
                                } else {
                                    selectedEventId = event.id
                                }
                            },
                            onSlotRangeSelected = { range ->
                                openTaskPicker(range.startTime, range)
                            },
                            weatherForecast = weatherForecast,
                            planBlocks = planBlocks,
                            recentlyCreatedEventIds = recentlyCreatedEventIds,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }

    val dismissTaskPicker = {
        showTaskPicker = false
        taskPickerSlotTime = null
        taskPickerFocusIndex = 0
        taskPickerExpandedList = 0
        pendingDragRange = null
    }
    val dismissEventAction = {
        showEventAction = false
        eventActionTarget = null
        eventActionFocus = 0
    }

    CalendarOverlayLayer(
        showTaskPicker = showTaskPicker,
        pendingTasksByList = pendingTasksByList,
        taskPickerFocusIndex = taskPickerFocusIndex,
        taskPickerExpandedList = taskPickerExpandedList,
        onTaskPickerFocusIndex = { taskPickerFocusIndex = it },
        onTaskPickerExpandList = { listIdx ->
            taskPickerExpandedList = listIdx
            taskPickerFocusIndex = taskPickerHeaderFocusIndex(
                pendingTasksByList, listIdx, listIdx
            )
        },
        onTaskPickerSelect = { task ->
            val time = taskPickerSlotTime
            if (time != null) {
                val dragDuration = pendingDragRange?.durationMinutes
                if (dragDuration != null && dragDuration > 0) {
                    onScheduleTaskForRange(task, time, dragDuration)
                } else {
                    onScheduleTaskAtTime(task, time)
                }
            }
            dismissTaskPicker()
        },
        onTaskPickerDismiss = dismissTaskPicker,
        showEventAction = showEventAction,
        eventActionTarget = eventActionTarget,
        eventActionFocus = eventActionFocus,
        onEventActionFocus = { eventActionFocus = it },
        onEventActionComplete = {
            eventActionTarget?.sourceTaskId?.let { onCompletePromotedTask(it) }
            dismissEventAction()
        },
        onEventActionReschedule = {
            eventActionTarget?.let { onRescheduleEvent(it) }
            dismissEventAction()
        },
        onEventActionRemove = {
            eventActionTarget?.let { onDeleteCalendarEvent(it) }
            dismissEventAction()
        },
        onEventActionDismiss = dismissEventAction,
        showSettings = showSettings,
        themeMode = themeMode,
        lightStartHour = lightStartHour,
        lightEndHour = lightEndHour,
        sleepStartHour = sleepStartHour,
        sleepEndHour = sleepEndHour,
        syncIntervalMinutes = syncIntervalMinutes,
        onThemeSettingsChange = onThemeSettingsChange,
        onSleepScheduleChange = onSleepScheduleChange,
        onSyncIntervalChange = onSyncIntervalChange,
        claudeKeyPresent = claudeKeyPresent,
        isValidatingClaudeKey = isValidatingClaudeKey,
        claudeKeyError = claudeKeyError,
        onSaveClaudeKey = onSaveClaudeKey,
        onClearClaudeKey = onClearClaudeKey,
        weatherLocation = weatherLocation,
        weatherApiKeyPresent = weatherApiKeyPresent,
        onSaveWeatherLocation = onSaveWeatherLocation,
        onSaveWeatherApiKey = onSaveWeatherApiKey,
        onClearWeatherApiKey = onClearWeatherApiKey,
        onSearchCities = onSearchCities,
        onSwitchMode = onSwitchMode,
        onSignOut = onSignOut,
        onDismissSettings = { showSettings = false },
        onPlanDay = startDayOrganizerWithPermission,
        hasCalendarScope = hasCalendarScope,
        energyProfile = energyProfile,
        onEnergyProfileChange = onEnergyProfileChange,
        dayOrganizerState = dayOrganizerState,
        onAcceptDayPlan = onAcceptDayPlan,
        onAdjustDayPlan = onAdjustDayPlan,
        onAnswerDayPlanQuestion = onAnswerDayPlanQuestion,
        onPlanDayWithoutAnswer = onPlanDayWithoutAnswer,
        onCancelDayOrganizer = onCancelDayOrganizer,
        onRetryDayOrganizer = onRetryDayOrganizer,
        onPlanAnywayDayOrganizer = onPlanAnywayDayOrganizer,
        onRetryFailedDayPlanBlocks = onRetryFailedDayPlanBlocks,
        onSetPendingRemoveBlock = onSetPendingRemoveBlock,
        onConfirmRemoveBlock = onConfirmRemoveBlock,
        taskNameById = taskNameById,
        plannerNotice = plannerNotice,
        voiceState = voiceState,
        voiceAmplitude = voiceAmplitude,
        voicePreviewFocus = voicePreviewFocus,
        calendars = calendars,
        selectedCalendarId = selectedCalendarId,
        onSelectCalendar = onSelectCalendar,
        voiceErrorFocus = voiceErrorFocus,
        onStopVoice = onStopVoice,
        onConfirmVoice = onConfirmVoice,
        onCancelVoice = onCancelVoice,
        onRetryVoice = onRetryVoice,
        onDismissVoiceError = onDismissVoiceError,
        onToggleVoiceNewList = onToggleVoiceNewList,
        onToggleVoicePurchase = onToggleVoicePurchase,
        voiceDefaultListName = voiceDefaultListName,
        onSaveAndPlanVoice = onSaveAndPlanVoice,
        voiceDraftScrollState = voiceDraftScrollState
    )
    // Bottom toast, as on the tasks page: the plan's undo stays reachable here, because Plan my day
    // from Settings always ends on this page.
    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TransientMessageToast(message = transientMessage)
        UndoToast(
            visible = planUndoState != null,
            overrideMessage = planUndoState?.let { it.message ?: planAddedMessage(it.eventCount) },
            actionLabel = if (planUndoState?.isRetry == true) "Try again" else "Undo",
            focused = toastHoldsFocus,
            onUndo = onUndoPlanAcceptance,
            onDismiss = onDismissPlanUndo
        )
    }
    } // end outer Box

    BackHandler(enabled = showSettings) { showSettings = false }
}

/** The Tasks/Calendar pill. It reads the page here, so only this pill redraws on a page flip. */
@Composable
private fun PageSwitcherPill(
    currentPage: () -> Int,
    focused: Boolean,
    onSelect: (String) -> Unit
) {
    ViewSwitcherPill(
        options = PageSwitcherOptions,
        selectedKey = if (currentPage() == 0) "tasks" else "calendar",
        onSelect = onSelect,
        modifier = Modifier.wallPillFocus(focused = focused)
    )
}

private val PageSwitcherOptions = listOf(
    ViewSwitcherOption(key = "tasks", label = "Tasks"),
    ViewSwitcherOption(key = "calendar", label = "Calendar")
)

/**
 * The effects that depend on which page is in front. They live here so that reading the pager's
 * page recomposes only this (it draws nothing), not the whole calendar screen.
 *
 * Key focus: the encoder's keys only reach this page while the Column holds Compose focus. While
 * this is the current page and nothing else owns the encoder, focus is requested after every page
 * change, rotation, resume, window focus gain and overlay close, and again whenever it is lost.
 */
@Composable
private fun CalendarPageEffects(
    currentPage: () -> Int,
    settledPage: () -> Int,
    overlayOpen: Boolean,
    orientation: Int,
    screenWidthDp: Int,
    resumeCount: Int,
    isWindowFocused: Boolean,
    showSettings: Boolean,
    isPromotionDraftOpen: Boolean,
    hasKeyFocus: Boolean,
    focusRequester: FocusRequester,
    onPageEntered: () -> Unit,
    onHoldAwakeChange: (Boolean) -> Unit
) {
    val isCalendarPageShowing = currentPage() == 1
    val settled = settledPage()
    val currentOnPageEntered by rememberUpdatedState(onPageEntered)
    // Entering the page puts the selection back on today (MainActivity), so nothing is chosen yet.
    LaunchedEffect(isCalendarPageShowing) {
        if (isCalendarPageShowing) currentOnPageEntered()
    }
    LaunchedEffect(
        orientation,
        screenWidthDp,
        resumeCount,
        isWindowFocused,
        isCalendarPageShowing,
        settled,
        showSettings,
        isPromotionDraftOpen,
        hasKeyFocus
    ) {
        // Settings and the promotion sheet hold their own focus while open.
        if (!isCalendarPageShowing || showSettings || isPromotionDraftOpen) return@LaunchedEffect
        // A few tries, because a request made while the pager is still moving can land before
        // this page is placed.
        repeat(6) { attempt ->
            delay(50L + 50L * attempt)
            if (hasKeyFocus) return@LaunchedEffect
            runCatching { focusRequester.requestFocus() }
        }
    }
    val holdsAwake = isCalendarPageShowing && overlayOpen
    LaunchedEffect(holdsAwake) { onHoldAwakeChange(holdsAwake) }
}
