package com.example.todowallapp.ui.screens

import com.example.todowallapp.ui.theme.LocalWallColors

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.data.model.isPurchasesList
import com.example.todowallapp.data.model.purchaseCountsByList
import com.example.todowallapp.data.model.purchaseCountsByTask
import com.example.todowallapp.ui.components.ClockHeader
import com.example.todowallapp.ui.components.FocusGlowEasing
import com.example.todowallapp.ui.components.wallFocusGlow
import com.example.todowallapp.ui.components.wallPillFocus
import com.example.todowallapp.ui.components.computeNextActions
import com.example.todowallapp.ui.components.staleAfterMinutes
import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.data.model.TaskFilter
import com.example.todowallapp.ui.components.RecurrencePickerOverlay
import com.example.todowallapp.ui.components.RecurrencePickerState
import com.example.todowallapp.ui.components.SearchFilterOverlay
import com.example.todowallapp.ui.components.SearchFilterRows
import com.example.todowallapp.ui.components.TaskContextMenu
import com.example.todowallapp.ui.components.MENU_PURCHASE_NOT_ORDERED
import com.example.todowallapp.ui.components.MENU_PURCHASE_ORDERED
import com.example.todowallapp.ui.components.TaskContextMenuAction
import com.example.todowallapp.ui.components.purchaseOrderedMenuAction
import com.example.todowallapp.ui.components.TaskDetailOverlay
import com.example.todowallapp.ui.components.ViewSwitcherOption
import com.example.todowallapp.ui.components.ViewSwitcherPill
import com.example.todowallapp.ui.components.SettingsPanel
import com.example.todowallapp.ui.components.TransientMessageToast
import com.example.todowallapp.ui.components.UndoToast
import com.example.todowallapp.ui.theme.WallAnimations
import com.example.todowallapp.ui.utils.AppHapticPattern
import com.example.todowallapp.ui.utils.performAppHaptic
import com.example.todowallapp.ui.utils.rememberLayoutDimensions
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.viewmodel.TaskWallViewModel
import com.example.todowallapp.viewmodel.narrowTaskListsToMatches
import com.example.todowallapp.data.model.ThemeMode
import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.capture.planAddedMessage
import com.example.todowallapp.capture.tasksIgnoringPurchaseSwitch
import com.example.todowallapp.capture.visibleNewListOffer
import com.example.todowallapp.capture.visiblePurchase
import com.example.todowallapp.ui.components.DayOrganizerOverlay
import com.example.todowallapp.voice.VoiceInputState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.random.Random

/** Vertical gap between toasts stacked at the bottom of the wall. */
private val ToastStackGap = 12.dp

/** Corner radius for the view switcher's focus glow; large enough to follow the pill's round ends. */

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun TaskWallScreen(
    taskLists: List<TaskListWithTasks>,
    onTaskToggle: (Task) -> Unit,
    modifier: Modifier = Modifier,
    onTaskDelete: (Task) -> Unit = {},
    onScheduleTask: (Task) -> Unit = {},
    onRefresh: () -> Unit,
    onSwitchToCalendar: () -> Unit = {},
    selectedViewKey: String = "tasks",
    scheduledTaskIds: Set<String> = emptySet(),
    scheduledTaskTimes: Map<String, LocalDateTime> = emptyMap(),
    onOpenScheduledTask: (Task, LocalDateTime?) -> Unit = { _, _ -> },
    onSelectTaskList: (String) -> Unit = {},
    voiceState: VoiceInputState = VoiceInputState.Idle,
    voiceAmplitude: StateFlow<Float> = SilentVoiceAmplitude,
    // True when the host already paints the page colour behind this screen, so the screen skips
    // its own full-screen fill (it still paints black for the sleep tier).
    hostPaintsPageColour: Boolean = false,
    onStartUnifiedVoice: () -> Unit = {},
    onStopVoice: () -> Unit = {},
    onRetryVoice: () -> Unit = {},
    onCancelVoice: () -> Unit = {},
    onConfirmVoice: (targetListId: String?) -> Unit = {},
    onDismissVoiceError: () -> Unit = {},
    onToggleVoiceNewList: () -> Unit = {},
    onToggleVoicePurchase: () -> Unit = {},
    // The list a switched-off purchase would be saved in, named on the purchase row.
    voiceDefaultListName: String? = null,
    onSaveAndPlanVoice: () -> Unit = {},
    onRetryRescheduleVoice: () -> Unit = {},
    // Day organizer (routed from unified voice)
    dayOrganizerState: DayOrganizerState = DayOrganizerState.Idle,
    onAcceptDayPlan: () -> Unit = {},
    onAdjustDayPlan: () -> Unit = {},
    onAnswerDayPlanQuestion: () -> Unit = {},
    onPlanDayWithoutAnswer: () -> Unit = {},
    onCancelDayOrganizer: () -> Unit = {},
    onRetryDayOrganizer: () -> Unit = {},
    onPlanAnywayDayOrganizer: () -> Unit = {},
    onRetryFailedDayPlanBlocks: (List<PlanBlock>) -> Unit = {},
    // Moves the day planner's focused row. Without it the encoder cannot leave the
    // first plan block, so MainActivity must pass it (as it does for CalendarScreen).
    onDayOrganizerFocusChange: (Int) -> Unit = {},
    onSetPendingRemoveBlock: (Int?) -> Unit = {},
    onConfirmRemoveBlock: (Int) -> Unit = {},
    taskNameById: Map<String, String> = emptyMap(),
    error: String? = null,
    onDismissError: () -> Unit = {},
    isSyncing: Boolean = false,
    isLoading: Boolean = false,
    // Why there are no tasks to show, when a load failed and there is nothing earlier to keep.
    loadFailureReason: String? = null,
    isOnline: Boolean = true,
    lastSyncTime: LocalDateTime? = null,
    lastSyncSuccess: Boolean? = null,
    undoVisible: Boolean = false,
    taskUndoToastId: String? = null,
    undoMessage: String? = null,
    onUndo: () -> Unit = {},
    onDismissUndo: () -> Unit = {},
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
    onSwitchMode: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onPlanDay: () -> Unit = {},
    hasCalendarScope: Boolean = false,
    energyProfile: EnergyProfile = EnergyProfile.BALANCED,
    onEnergyProfileChange: (EnergyProfile) -> Unit = {},
    ambientLightMonitoringEnabled: Boolean = true,
    onSetBrightness: (Float) -> Unit = {},
    transientMessage: String? = null,
    // A short line for the day planner's card (an answer not heard, a change that failed).
    plannerNotice: String? = null,
    // Search, filter, reorder, priority, recurrence
    isSearchActive: Boolean = false,
    activeFilters: Set<TaskFilter> = emptySet(),
    filteredTasks: List<Pair<Task, String>> = emptyList(),
    reorderModeTaskId: String? = null,
    onToggleFilter: (TaskFilter) -> Unit = {},
    onClearSearch: () -> Unit = {},
    // The calendar new events and day plans go to, chosen in Settings.
    calendars: List<GoogleCalendar> = emptyList(),
    selectedCalendarId: String? = null,
    onSelectCalendar: (String) -> Unit = {},
    onSetPriority: (Task, TaskPriority) -> Unit = { _, _ -> },
    // Marks a purchase ordered (true) or not ordered yet (false). Only the Purchases list offers it.
    onSetPurchaseOrdered: (Task, Boolean) -> Unit = { _, _ -> },
    onEnterReorder: (String) -> Unit = {},
    onMoveReorder: (Int) -> Boolean = { false },
    onConfirmReorder: () -> Unit = {},
    onCancelReorder: () -> Unit = {},
    onPinToTop: (Task) -> Unit = {},
    onSetRecurrence: (Task, RecurrenceRule) -> Unit = { _, _ -> },
    onRemoveRecurrence: (Task) -> Unit = {},
    onSkipRecurrence: (Task) -> Unit = {},
    // Plan undo
    planUndoState: TaskWallViewModel.PlanUndoState? = null,
    onUndoPlanAcceptance: () -> Unit = {},
    onDismissPlanUndo: () -> Unit = {},
    // Something outside this screen owns the encoder (the promotion sheet), so the screen must
    // not take key focus back while it is open.
    externalOverlayOpen: Boolean = false,
    // The wall's one idle state, owned by MainActivity outside the pager so its timer keeps
    // running while the calendar is in front (the pager stops composing this page then). The
    // owner runs the timer and sets the brightness. Null only when this screen stands alone
    // (the screenshot test), when it keeps a state of its own and runs the timer itself.
    wallIdle: AmbientTierState? = null,
    // True while an overlay on this page owns the encoder, so the owner pauses the idle timer.
    onHoldAwakeChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current
    val colors = LocalWallColors.current
    val dims = rememberLayoutDimensions()
    var today by remember { mutableStateOf(LocalDate.now()) }
    // Check the date twice a minute, so `today` moves on at midnight even if the clock jumps or
    // the tablet was asleep through it. Everything that shows a day, or an urgency, reads `today`.
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            val now = LocalDate.now()
            if (now != today) today = now
        }
    }
    var selectedFocusKey by remember { mutableStateOf<String?>(null) }
    // The undo toasts showing, top of the stack first, and which one (if any) the encoder is on.
    // A toast is a focus stop one detent counter-clockwise from where focus was (see UndoFocus).
    var undoFocus by remember { mutableStateOf(UndoFocus()) }
    val undoToastIds = listOfNotNull(
        planUndoState?.let { planUndoStopId(it.serial) },
        if (undoVisible) taskUndoToastId else null
    )
    val focusedUndoToast = undoFocus.focusedAmong(undoToastIds)
    // For the derived focus states below, which must not be rebuilt when the toast changes.
    val currentFocusedUndoToast by rememberUpdatedState(focusedUndoToast)
    val ownIdleState = rememberAmbientTierState()
    val ambient = wallIdle ?: ownIdleState
    val ownsIdleState = wallIdle == null
    val isAmbientMode = ambient.tier != AmbientTier.ACTIVE
    var showSettings by remember { mutableStateOf(false) }
    val isAnyOverlayOpen = showSettings ||
        voiceState !is VoiceInputState.Idle ||
        dayOrganizerState !is DayOrganizerState.Idle
    var ambientPromptOffsetXDp by remember { mutableIntStateOf(0) }
    var ambientPromptOffsetYDp by remember { mutableIntStateOf(0) }
    val clickScope = rememberCoroutineScope()
    var isViewSwitcherFocused by remember { mutableStateOf(false) }
    // Each header button reads its own flag, which flips only when focus reaches or leaves it, so a
    // detent among the tasks does not recompose this screen.
    val voiceButtonFocused = remember {
        derivedStateOf { !isViewSwitcherFocused && currentFocusedUndoToast == null && selectedFocusKey == VoiceButtonKey }
    }
    val searchButtonFocused = remember {
        derivedStateOf { !isViewSwitcherFocused && currentFocusedUndoToast == null && selectedFocusKey == SearchButtonKey }
    }
    val settingsButtonFocused = remember {
        derivedStateOf { !isViewSwitcherFocused && currentFocusedUndoToast == null && selectedFocusKey == SettingsButtonKey }
    }
    var contextMenuTask by remember { mutableStateOf<Task?>(null) }
    var contextMenuSelectedIndex by remember { mutableIntStateOf(0) }
    // Priority sub-menu opened by the encoder. Keyed on the task so every opening starts
    // at the top level. (Touch still uses the menu's own internal sub-menu.)
    var contextMenuSubMenuOpen by remember(contextMenuTask) { mutableStateOf(false) }
    var voicePreviewFocus by remember { mutableIntStateOf(0) } // 0=Confirm, 1=Cancel
    var voiceErrorFocus by remember { mutableIntStateOf(0) } // 0=Retry, 1=Dismiss
    // Single versus double click on a focused task. All the timing rules live in the detector;
    // the job only carries out a single click the detector has confirmed.
    val clickDetector = remember { EncoderClickDetector() }
    var pendingClickJob by remember { mutableStateOf<Job?>(null) }
    // New overlay states
    var showSearchOverlay by remember { mutableStateOf(false) }
    var searchOverlayIndex by remember { mutableIntStateOf(0) }
    var showDetailOverlay by remember { mutableStateOf(false) }
    var detailTask by remember { mutableStateOf<Task?>(null) }
    var detailListName by remember { mutableStateOf("") }
    // Hoisted so encoder rotation can scroll long notes; fresh for each task.
    val detailScrollState = remember(detailTask?.id) { ScrollState(0) }
    val detailScrollStepPx = with(LocalDensity.current) { 96.dp.toPx() }
    // The voice draft's task list. The encoder scrolls it when the draft is longer than the card.
    val voiceDraftScrollState = remember { ScrollState(0) }
    var showRecurrencePicker by remember { mutableStateOf(false) }
    var recurrencePickerTask by remember { mutableStateOf<Task?>(null) }
    // Screen, focused row, adjust mode and Custom field values; driven by both the
    // encoder (key handler below) and touch (the overlay's callbacks).
    val recurrencePickerState = remember { RecurrencePickerState() }
    val viewSwitcherOptions = remember {
        listOf(
            ViewSwitcherOption(key = "tasks", label = "Tasks"),
            ViewSwitcherOption(key = "calendar", label = "Calendar")
        )
    }
    // Only an open item in the Purchases list gets the ordered row.
    val contextMenuTaskInPurchases = contextMenuTask?.let { menuTask ->
        !menuTask.isCompleted && taskLists.any { listWithTasks ->
            listWithTasks.taskList.isPurchasesList() && listWithTasks.tasks.any { it.id == menuTask.id }
        }
    } == true
    val contextMenuActions = remember(contextMenuTask, contextMenuTaskInPurchases) {
        val task = contextMenuTask ?: return@remember emptyList()
        if (task.isCompleted) {
            listOf(
                TaskContextMenuAction(id = "details", label = "View details"),
                TaskContextMenuAction(id = "restore", label = "Restore to pending"),
                TaskContextMenuAction(id = "delete", label = "Delete task", isDestructive = true)
            )
        } else {
            buildList {
                add(TaskContextMenuAction(id = "details", label = "View details"))
                if (contextMenuTaskInPurchases) add(purchaseOrderedMenuAction(task))
                add(TaskContextMenuAction(
                    id = "priority",
                    label = "Priority",
                    trailingIndicator = when (task.priority) {
                        TaskPriority.HIGH -> "\u25CF"
                        TaskPriority.MEDIUM -> "\u25D0"
                        TaskPriority.NORMAL -> null
                    },
                    subActions = listOf(
                        TaskContextMenuAction(id = "priority_high", label = "\u25CF  High",
                            trailingIndicator = if (task.priority == TaskPriority.HIGH) "\u2713" else null),
                        TaskContextMenuAction(id = "priority_medium", label = "\u25D0  Medium",
                            trailingIndicator = if (task.priority == TaskPriority.MEDIUM) "\u2713" else null),
                        TaskContextMenuAction(id = "priority_normal", label = "\u25CB  Normal",
                            trailingIndicator = if (task.priority == TaskPriority.NORMAL) "\u2713" else null)
                    )
                ))
                add(TaskContextMenuAction(id = "reorder", label = "Reorder"))
                add(TaskContextMenuAction(id = "pin_top", label = "Pin to top"))
                if (task.recurrenceRule == null) {
                    add(TaskContextMenuAction(id = "set_recurrence", label = "Make recurring"))
                } else {
                    add(TaskContextMenuAction(id = "edit_recurrence", label = "Edit recurrence"))
                    add(TaskContextMenuAction(id = "skip_recurrence", label = "Skip this time"))
                    add(TaskContextMenuAction(id = "remove_recurrence", label = "Remove recurrence"))
                }
                if (claudeKeyPresent) {
                    add(TaskContextMenuAction(id = "voice", label = "Add by voice"))
                }
                add(TaskContextMenuAction(id = "schedule", label = "Schedule task"))
                add(TaskContextMenuAction(id = "delete", label = "Delete task", isDestructive = true))
            }
        }
    }
    // What the context menu actually shows. The encoder has no Escape, so the top level
    // ends with a Close row and the encoder-opened Priority sub-menu ends with a Back row.
    val contextMenuPriorityAction = contextMenuActions.firstOrNull { it.subActions != null }
    val contextMenuDisplayActions: List<TaskContextMenuAction> = when {
        contextMenuTask == null -> emptyList()
        contextMenuSubMenuOpen && contextMenuPriorityAction != null ->
            contextMenuPriorityAction.subActions.orEmpty() +
                TaskContextMenuAction(id = "menu_back", label = "◀  Back")
        else -> contextMenuActions + TaskContextMenuAction(id = "menu_close", label = "Close")
    }
    val contextMenuTitle = if (contextMenuSubMenuOpen && contextMenuPriorityAction != null) {
        contextMenuPriorityAction.label
    } else {
        contextMenuTask?.title ?: ""
    }

    // Focus breadcrumb state
    val breadcrumbVisible = remember { Animatable(0f) }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onStartUnifiedVoice()
        } else {
            Toast.makeText(context, "Microphone permission required for voice input", Toast.LENGTH_SHORT).show()
        }
    }

    val startVoiceWithPermission = remember(onStartUnifiedVoice) {
        {
            when (PackageManager.PERMISSION_GRANTED) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) -> {
                    onStartUnifiedVoice()
                }
                else -> {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }

    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    // The folders as they are, for the dimmed wall; an active search or filter chip narrows the
    // list on an awake wall to the tasks it names.
    val allSectionModels = remember(taskLists) { buildFolderSectionModels(taskLists) }
    // What waits on each task and each list, worked out once per change to the lists, not per row.
    val purchaseCountsForTasks = remember(taskLists) { purchaseCountsByTask(taskLists) }
    val purchaseCountsForLists = remember(taskLists) { purchaseCountsByList(taskLists) }
    val sectionModels = remember(taskLists, isSearchActive, filteredTasks, allSectionModels) {
        if (isSearchActive) {
            buildFolderSectionModels(narrowTaskListsToMatches(taskLists, filteredTasks))
        } else {
            allSectionModels
        }
    }
    var expandedFolderId by remember { mutableStateOf<String?>(null) }
    // The folder whose completed tasks are unfolded under its Completed row, or null (folded, the
    // default). A folder always reopens folded, so it is cleared whenever the open folder changes.
    var completedOpenFolderId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(expandedFolderId) { completedOpenFolderId = null }

    // The Completed row is one encoder stop. Its completed tasks are stops only while unfolded.
    val focusOrder = remember(sectionModels, expandedFolderId, completedOpenFolderId) {
        buildFocusOrder(sectionModels, expandedFolderId, completedOpenFolderId)
    }
    val focusIndexByKey = remember(focusOrder) {
        buildMap(focusOrder.size) {
            focusOrder.forEachIndexed { index, node ->
                put(node.key, index)
            }
        }
    }
    val selectedFolderId by remember(focusOrder, focusIndexByKey) {
        derivedStateOf {
            selectedFocusKey
                ?.let { key -> focusIndexByKey[key] }
                ?.let(focusOrder::getOrNull)
                ?.takeUnless { node -> node.type == FocusNodeType.SETTINGS_BUTTON || node.type == FocusNodeType.VOICE_BUTTON }
                ?.folderId
        }
    }
    val firstTaskFocusKey by remember(focusOrder) {
        derivedStateOf {
            focusOrder.firstOrNull { node ->
                node.type == FocusNodeType.PENDING_PARENT ||
                    node.type == FocusNodeType.PENDING_CHILD ||
                    node.type == FocusNodeType.COMPLETED_TASK
            }?.key
        }
    }
    // Quiet tier shows the next two or three upcoming or urgent tasks (design decision 9).
    val quietTasks = remember(allSectionModels, today) {
        val allTasksWithListName = allSectionModels.flatMap { model ->
            model.pendingGroups.flatMap { group ->
                listOf(model.taskList.title to group.parent) +
                    group.children.map { model.taskList.title to it }
            }
        }
        val subtaskCounts = allSectionModels.flatMap { model ->
            model.subtaskProgressMap.entries.map { (id, progress) ->
                id to (progress.total to progress.completed)
            }
        }.toMap()
        computeNextActions(allTasksWithListName, subtaskCounts, limit = 3)
    }

    // Breadcrumb: derive current folder name and task title from focus state
    // Segments, outermost first: list, then the parent task when the focused task is a subtask,
    // then the focused task. Null when focus is not on a task (header buttons, folder headers).
    val breadcrumbInfoState = remember(focusOrder, focusIndexByKey, sectionModels, focusedUndoToast) {
        derivedStateOf {
            val node = selectedFocusKey
                ?.let { key -> focusIndexByKey[key] }
                ?.let(focusOrder::getOrNull)
            val task = node?.task
            if (isViewSwitcherFocused || focusedUndoToast != null || node == null || task == null || task.title.isEmpty() ||
                node.type == FocusNodeType.SETTINGS_BUTTON || node.type == FocusNodeType.VOICE_BUTTON || node.type == FocusNodeType.SEARCH_BUTTON
            ) {
                null
            } else {
                val section = sectionModels.firstOrNull { it.taskList.id == node.folderId }
                val parentTitle = task.parentId?.let { parentId ->
                    section?.pendingGroups?.firstOrNull { it.parent.id == parentId }?.parent?.title
                }
                listOfNotNull(
                    section?.taskList?.title?.takeIf { it.isNotEmpty() },
                    parentTitle?.takeIf { it.isNotEmpty() },
                    task.title
                )
            }
        }
    }

    // Breadcrumb: stays visible for as long as a task has focus, and fades out only when focus
    // moves off the tasks. Its line is always laid out, so showing or hiding it never moves the
    // rest of the screen. The last text is kept so it can fade out instead of vanishing.
    val lastBreadcrumb = remember { mutableStateOf<List<String>?>(null) }
    // Collected rather than read in the body, so a detent does not recompose the whole screen.
    LaunchedEffect(breadcrumbInfoState) {
        snapshotFlow { breadcrumbInfoState.value }.collectLatest { info ->
            if (info != null) {
                lastBreadcrumb.value = info
                breadcrumbVisible.animateTo(1f, tween(WallAnimations.LONG, easing = FocusGlowEasing))
            } else {
                breadcrumbVisible.animateTo(0f, tween(WallAnimations.LONG, easing = FocusGlowEasing))
            }
        }
    }

    LaunchedEffect(sectionModels) {
        if (sectionModels.none { it.taskList.id == expandedFolderId }) {
            expandedFolderId = sectionModels.firstOrNull()?.taskList?.id
        }
    }

    LaunchedEffect(expandedFolderId) {
        expandedFolderId?.let(onSelectTaskList)
    }


    var lastFocusOrder by remember { mutableStateOf(focusOrder) }
    LaunchedEffect(focusOrder, focusIndexByKey) {
        val orderBefore = lastFocusOrder
        lastFocusOrder = focusOrder
        if (focusOrder.isEmpty()) {
            selectedFocusKey = null
            if (!isLoading) {
                isViewSwitcherFocused = true
            }
            return@LaunchedEffect
        }

        if (selectedFocusKey == null) {
            // Nothing has had focus yet (a fresh launch): the encoder starts on the view switcher,
            // where a careless click only changes page. It used to start on the voice button
            // (the first stop while tasks were still loading), so a click opened the microphone.
            // The first task is still remembered as the stop below, but is not shown as focused.
            isViewSwitcherFocused = true
            selectedFocusKey = focusOrder.firstOrNull { node ->
                node.type == FocusNodeType.PENDING_PARENT ||
                    node.type == FocusNodeType.PENDING_CHILD ||
                    node.type == FocusNodeType.COMPLETED_TASK
            }?.key ?: focusOrder.first().key
            return@LaunchedEffect
        }

        // A task just completed leaves the open list. Focus stays in the open list, on the task
        // that took its place, instead of riding down into Completed with the card.
        selectedFocusKey?.let { key ->
            focusKeyAfterCompletion(orderBefore, focusOrder, key)?.let { selectedFocusKey = it }
        }

        if (selectedFocusKey !in focusIndexByKey) {
            val fallback = focusOrder.firstOrNull { node ->
                node.folderId == expandedFolderId && (
                    node.type == FocusNodeType.PENDING_PARENT ||
                        node.type == FocusNodeType.PENDING_CHILD ||
                        node.type == FocusNodeType.COMPLETED_TASK
                    )
            }?.key ?: expandedFolderId?.let(::folderHeaderKey)
                ?: focusOrder.first().key
            selectedFocusKey = fallback
        }
    }

    LaunchedEffect(focusOrder, focusIndexByKey, expandedFolderId) {
        snapshotFlow { selectedFocusKey }.collect { focusKey ->
            val selectedNode = focusKey
                ?.let { key -> focusIndexByKey[key] }
                ?.let(focusOrder::getOrNull)
                ?: return@collect
            if (selectedNode.type != FocusNodeType.SETTINGS_BUTTON && selectedNode.type != FocusNodeType.VOICE_BUTTON && selectedNode.type != FocusNodeType.SEARCH_BUTTON && selectedNode.folderId != expandedFolderId) {
                expandedFolderId = selectedNode.folderId
            }
        }
    }

    // Coarse scroll: bring a folder that is entirely off screen back into the list window.
    // Fine scroll (keeping the focused task or header fully visible inside a tall open folder)
    // is done by each TaskItem and folder header through rememberFocusFollowModifier, because a
    // whole folder is a single lazy item and its rows are not separate scroll targets here.
    LaunchedEffect(selectedFolderId, sectionModels) {
        if (listState.isScrollInProgress) return@LaunchedEffect
        val folderId = selectedFolderId ?: return@LaunchedEffect
        val folderIndex = sectionModels.indexOfFirst { it.taskList.id == folderId }
        if (folderIndex < 0) return@LaunchedEffect

        val folderAlreadyVisible = listState.layoutInfo.visibleItemsInfo.any { item ->
            item.index == folderIndex
        }
        if (!folderAlreadyVisible) {
            listState.animateScrollToItem(folderIndex)
        }
    }

    // Every overlay that owns the encoder holds the wall awake, not only settings, voice and the
    // day planner. The context menu, task detail, search, recurrence picker and reorder used to
    // let the 30 s idle timer run out underneath them, and the next click was then eaten as a
    // wake click (see the click handling in onKeyEvent).
    val holdsAwake = isAnyOverlayOpen || contextMenuTask != null || showDetailOverlay ||
        showSearchOverlay || showRecurrencePicker || reorderModeTaskId != null
    if (ownsIdleState) {
        AmbientTierEffects(
            state = ambient,
            isAnyOverlayOpen = holdsAwake,
            sleepStartHour = sleepStartHour,
            sleepEndHour = sleepEndHour,
            lightMonitoringEnabled = ambientLightMonitoringEnabled
        )
    }

    LaunchedEffect(isAmbientMode) {
        if (!isAmbientMode) {
            ambientPromptOffsetXDp = 0
            ambientPromptOffsetYDp = 0
            return@LaunchedEffect
        }

        while (true) {
            ambientPromptOffsetXDp = Random.nextInt(-20, 21)
            ambientPromptOffsetYDp = Random.nextInt(-10, 11)
            delay(180_000)
        }
    }

    // Key focus. The encoder's key events only reach this screen while the Box below holds
    // Compose focus, and after a rotation (the activity handles orientation changes itself, so
    // nothing is recreated) the wall was seen losing it until a tap. So focus is requested again
    // on first composition, after every rotation, on resume, when the window regains focus and
    // when an overlay closes, but only while this page is showing and nothing else owns the encoder.
    val isTasksPageShowing = selectedViewKey == "tasks"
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

    // Every call comes from a key or a touch on this page. Restarts the wall's idle timer.
    // The last brightness this screen sent, so a turn of the encoder does not rewrite the window
    // attributes (a relayout) when the screen is already at full brightness. A dimmed tier always
    // sends, whatever was sent last, because the activity dimmed it.
    val lastBrightnessSent = remember { floatArrayOf(Float.NaN) }
    fun sendBrightness(value: Float) {
        lastBrightnessSent[0] = value
        onSetBrightness(value)
    }
    fun wakeUp() {
        val wasDimmed = ambient.tier != AmbientTier.ACTIVE
        ambient.reset(WallIdleReset.TASKS_INPUT, System.currentTimeMillis())
        if (wasDimmed || lastBrightnessSent[0] != -1f) sendBrightness(-1f)
    }

    // Overlays on this page hold the whole wall awake, but only while this page is in front, and
    // never after the pager stops composing it.
    LaunchedEffect(holdsAwake, isTasksPageShowing) {
        onHoldAwakeChange(holdsAwake && isTasksPageShowing)
    }
    val currentOnHoldAwakeChange by rememberUpdatedState(onHoldAwakeChange)
    DisposableEffect(Unit) {
        onDispose { currentOnHoldAwakeChange(false) }
    }

    // Focus lands on the view switcher when this page comes to the front (a click there only
    // switches pages) rather than the voice button, unless a task already had focus. The page
    // change itself restarts the idle timer once, in MainActivity.
    LaunchedEffect(isTasksPageShowing) {
        if (!isTasksPageShowing) return@LaunchedEffect
        if (selectedFocusKey == null || selectedFocusKey == VoiceButtonKey) {
            isViewSwitcherFocused = true
        }
    }

    fun navigateUp() {
        wakeUp()
        if (isViewSwitcherFocused) return
        val currentIndex = selectedFocusKey?.let(focusIndexByKey::get) ?: 0
        val selectedNode = focusOrder.getOrNull(currentIndex)

        // Voice button (index 0) → ViewSwitcher
        if (selectedNode?.type == FocusNodeType.VOICE_BUTTON) {
            isViewSwitcherFocused = true
            performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
            return
        }
        // Search → Voice
        if (selectedNode?.type == FocusNodeType.SEARCH_BUTTON) {
            selectedFocusKey = focusOrder.firstOrNull { it.type == FocusNodeType.VOICE_BUTTON }?.key
                ?: run { isViewSwitcherFocused = true; null }
            performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
            return
        }
        // Settings → Search
        if (selectedNode?.type == FocusNodeType.SETTINGS_BUTTON) {
            selectedFocusKey = SearchButtonKey
            performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
            return
        }
        // First folder header → Settings
        val firstFolderHeader = focusOrder.firstOrNull { it.type == FocusNodeType.FOLDER_HEADER }
        if (selectedNode?.type == FocusNodeType.FOLDER_HEADER && selectedNode.key == firstFolderHeader?.key) {
            selectedFocusKey = focusOrder.firstOrNull { it.type == FocusNodeType.SETTINGS_BUTTON }?.key
                ?: run { isViewSwitcherFocused = true; null }
            performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
            return
        }
        if (focusOrder.isNotEmpty()) {
            val nextIndex = (currentIndex - 1).coerceAtLeast(0)
            if (nextIndex != currentIndex) {
                selectedFocusKey = focusOrder[nextIndex].key
                performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
            }
        }
    }

    fun navigateDown() {
        wakeUp()
        if (isViewSwitcherFocused) {
            // ViewSwitcher → Voice button (first in focusOrder)
            isViewSwitcherFocused = false
            selectedFocusKey = focusOrder.firstOrNull { it.type == FocusNodeType.VOICE_BUTTON }?.key
                ?: focusOrder.firstOrNull()?.key
            performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
            return
        }
        val currentIndex = selectedFocusKey?.let(focusIndexByKey::get) ?: 0
        val selectedNode = focusOrder.getOrNull(currentIndex)
        // Voice → Search
        if (selectedNode?.type == FocusNodeType.VOICE_BUTTON) {
            selectedFocusKey = SearchButtonKey
            performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
            return
        }
        // Search → Settings
        if (selectedNode?.type == FocusNodeType.SEARCH_BUTTON) {
            selectedFocusKey = SettingsButtonKey
            performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
            return
        }
        // Settings → first folder header
        if (selectedNode?.type == FocusNodeType.SETTINGS_BUTTON) {
            selectedFocusKey = focusOrder.firstOrNull { it.type == FocusNodeType.FOLDER_HEADER }?.key
                ?: firstTaskFocusKey ?: selectedFocusKey ?: focusOrder.firstOrNull()?.key
            performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
            return
        }
        if (focusOrder.isNotEmpty()) {
            val nextIndex = (currentIndex + 1).coerceAtMost(focusOrder.size - 1)
            if (nextIndex != currentIndex) {
                selectedFocusKey = focusOrder[nextIndex].key
                performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
            }
        }
    }

    fun selectCurrent() {
        wakeUp()
        if (isViewSwitcherFocused) {
            performAppHaptic(view, context, AppHapticPattern.CONFIRM)
            onSwitchToCalendar()
            return
        }
        val selectedNode = selectedFocusKey?.let(focusIndexByKey::get)?.let(focusOrder::getOrNull) ?: return
        when (selectedNode.type) {
            FocusNodeType.VOICE_BUTTON -> {
                performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                startVoiceWithPermission()
            }
            FocusNodeType.SEARCH_BUTTON -> {
                performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                showSearchOverlay = true
                searchOverlayIndex = 0
            }
            FocusNodeType.SETTINGS_BUTTON -> {
                performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                showSettings = true
            }
            FocusNodeType.FOLDER_HEADER -> {
                expandedFolderId = selectedNode.folderId
                selectedFocusKey = focusOrder.firstOrNull { node ->
                    node.folderId == selectedNode.folderId && (node.type == FocusNodeType.PENDING_PARENT || node.type == FocusNodeType.PENDING_CHILD || node.type == FocusNodeType.COMPLETED_TASK)
                }?.key ?: selectedNode.key
            }
            FocusNodeType.COMPLETED_HEADER -> {
                // Folds or unfolds this folder's completed tasks. Focus stays on the row.
                performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                completedOpenFolderId =
                    if (completedOpenFolderId == selectedNode.folderId) null else selectedNode.folderId
            }
            FocusNodeType.PENDING_PARENT -> {
                val parentTask = selectedNode.task ?: return
                performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                onTaskToggle(parentTask)
            }
            FocusNodeType.PENDING_CHILD, FocusNodeType.COMPLETED_TASK -> {
                selectedNode.task?.let { task ->
                    performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                    onTaskToggle(task)
                }
            }
            else -> Unit
        }
    }

    fun closeContextMenu() {
        contextMenuTask = null
        contextMenuSelectedIndex = 0
    }

    // One path for both encoder click and touch, so they cannot drift apart.
    fun runContextMenuAction(task: Task, action: TaskContextMenuAction) {
        if (action.subActions != null) {
            // Encoder only: touch opens the menu's own sub-menu and never reaches here.
            contextMenuSubMenuOpen = true
            contextMenuSelectedIndex = 0
            return
        }
        if (action.id == "menu_back") {
            contextMenuSubMenuOpen = false
            contextMenuSelectedIndex = contextMenuActions.indexOfFirst { it.subActions != null }.coerceAtLeast(0)
            return
        }
        when (action.id) {
            "details" -> {
                detailTask = task
                detailListName = taskLists
                    .firstOrNull { lwt -> lwt.tasks.any { it.id == task.id } }
                    ?.taskList?.title ?: "Unknown"
                showDetailOverlay = true
            }
            MENU_PURCHASE_ORDERED -> onSetPurchaseOrdered(task, true)
            MENU_PURCHASE_NOT_ORDERED -> onSetPurchaseOrdered(task, false)
            "priority_high" -> onSetPriority(task, TaskPriority.HIGH)
            "priority_medium" -> onSetPriority(task, TaskPriority.MEDIUM)
            "priority_normal" -> onSetPriority(task, TaskPriority.NORMAL)
            "reorder" -> onEnterReorder(task.id)
            "pin_top" -> onPinToTop(task)
            "set_recurrence", "edit_recurrence" -> {
                recurrencePickerTask = task
                recurrencePickerState.reset(task.recurrenceRule, task.dueDate)
                showRecurrencePicker = true
            }
            "skip_recurrence" -> onSkipRecurrence(task)
            "remove_recurrence" -> onRemoveRecurrence(task)
            "voice" -> startVoiceWithPermission()
            "schedule" -> onScheduleTask(task)
            "restore" -> onTaskToggle(task)
            "delete" -> onTaskDelete(task)
            // "menu_close" just closes, below.
        }
        closeContextMenu()
    }

    // Any modal surface that owns the encoder. The undo toast must not steal a click
    // from one of these (the click's key-up used to undo while the key-down acted).
    val isModalOverlayOpen = contextMenuTask != null || showDetailOverlay || showSearchOverlay ||
        showRecurrencePicker || reorderModeTaskId != null || showSettings ||
        voiceState !is VoiceInputState.Idle || dayOrganizerState !is DayOrganizerState.Idle

    // An overlay that takes the encoder ends the toast's focus, so no glow sits behind it.
    LaunchedEffect(isModalOverlayOpen) {
        if (isModalOverlayOpen) undoFocus = undoFocus.copy(focused = null)
    }

    // See the key focus note above. Settings and the promotion sheet hold their own focus while
    // open; every other overlay is driven from this screen's key handler, so taking focus back
    // while one of those is open is harmless.
    LaunchedEffect(
        configuration.orientation,
        configuration.screenWidthDp,
        resumeCount,
        isWindowFocused,
        isModalOverlayOpen,
        showSettings,
        externalOverlayOpen,
        isTasksPageShowing
    ) {
        if (!isTasksPageShowing || showSettings || externalOverlayOpen) return@LaunchedEffect
        // Let the new layout settle first, so the request lands on the attached Box.
        delay(50)
        try {
            focusRequester.requestFocus()
        } catch (notAttached: IllegalStateException) {
            // The Box is not attached yet. The next trigger above asks again.
        }
    }

    // After a rotation or any size change the list keeps its first visible item, so the focused
    // item can end up off screen (seen: a focused completed task scrolled away on turning to
    // landscape). Once the new layout has settled, bring the focused folder back on screen; the
    // focused row inside it then pulls itself fully into view (rememberFocusFollowModifier also
    // listens for the size change).
    val layoutSize = LocalWindowInfo.current.containerSize
    var lastLayoutSize by remember { mutableStateOf(layoutSize) }
    val currentFolderId by rememberUpdatedState(selectedFolderId)
    val currentSectionModels by rememberUpdatedState(sectionModels)
    LaunchedEffect(layoutSize) {
        if (layoutSize == lastLayoutSize) return@LaunchedEffect
        lastLayoutSize = layoutSize
        delay(100)
        val folderId = currentFolderId ?: return@LaunchedEffect
        val folderIndex = currentSectionModels.indexOfFirst { it.taskList.id == folderId }
        if (folderIndex < 0) return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == folderIndex }) {
            listState.scrollToItem(folderIndex)
        }
    }

    // A key-down this screen swallowed (a wake, the tail of a double-click, an undo) must not
    // have its key-up act either. Every action here runs on key-down.
    var swallowNextKeyUp by remember { mutableStateOf(false) }
    // Until when every key-down is the rest of the gesture that woke the wall (all of a turn's
    // detents, not just the first), as on the calendar page.
    var wakeGuardUntilMs by remember { mutableLongStateOf(Long.MIN_VALUE) }
    // Read at the moment the deferred single click fires, not when the click arrived.
    val modalOverlayOpenNow by rememberUpdatedState(isModalOverlayOpen)
    // The delayed single click reads these when it fires, not when the click arrived, so a sync
    // inside the 350 ms cannot redirect it to another task (see taskForDeferredClick).
    val latestFocusOrder by rememberUpdatedState(focusOrder)
    val latestOnTaskToggle by rememberUpdatedState(onTaskToggle)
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

    fun cancelPendingClickJob() {
        pendingClickJob?.cancel()
        pendingClickJob = null
    }

    val screenAlpha by animateFloatAsState(
        targetValue = when (ambient.tier) {
            AmbientTier.ACTIVE -> 1f
            // Dark stays at 0.42. In light theme the same fade leaves text near 1.5:1 to 2.6:1 on the
            // page, so it fades less: textSecondary reaches 3.4:1 and textPrimary 8.6:1 at 0.8.
            AmbientTier.QUIET -> if (colors.isDark) 0.42f else 0.8f
            AmbientTier.SLEEP -> 0f
        },
        animationSpec = tween(durationMillis = 1000),
        label = "screenAlpha"
    )

    // LCD brightness control for ambient tiers, here only when this screen owns its idle state.
    // On the wall MainActivity does it, so it holds while the calendar is in front.
    LaunchedEffect(ambient.tier, ownsIdleState) {
        if (!ownsIdleState) return@LaunchedEffect
        when (ambient.tier) {
            AmbientTier.SLEEP -> sendBrightness(0.01f)
            AmbientTier.QUIET -> sendBrightness(0.15f)
            AmbientTier.ACTIVE -> sendBrightness(-1f)
        }
    }

    // Reset voice preview focus when a new draft appears. Keyed on the draft's tasks, not the
    // whole state, so switching the "New list" row on or off leaves focus on that row.
    val previewTasks = (voiceState as? VoiceInputState.Preview)?.response?.tasksIgnoringPurchaseSwitch()
    LaunchedEffect(voiceState is VoiceInputState.Preview, previewTasks) {
        if (voiceState is VoiceInputState.Preview) {
            voicePreviewFocus = VOICE_FOCUS_CONFIRM
            voiceDraftScrollState.scrollTo(0)
        }
    }
    LaunchedEffect(voiceState) {
        if (voiceState is VoiceInputState.Error) {
            voiceErrorFocus = 0
        }
    }

    BackHandler(enabled = dayOrganizerState !is DayOrganizerState.Idle) { onCancelDayOrganizer() }
    BackHandler(enabled = voiceState is VoiceInputState.Preview) { onCancelVoice() }
    BackHandler(enabled = voiceState is VoiceInputState.Error) { onDismissVoiceError() }
    BackHandler(enabled = contextMenuTask != null) { contextMenuTask = null }
    BackHandler(enabled = showSettings) { showSettings = false }

    Box(
        modifier = modifier
            .fillMaxSize()
            // Warm page background while active. True black only for the sleep tier (design
            // decision 9). The background sits outside the alpha layer below, so it never fades.
            .then(
                when {
                    ambient.tier == AmbientTier.SLEEP -> Modifier.background(Color.Black)
                    hostPaintsPageColour -> Modifier
                    else -> Modifier.background(colors.surfaceBackground)
                }
            )
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { keyEvent ->
                // Event time on the uptime clock, so a wall-clock adjustment cannot skew the window.
                val eventTimeMs = keyEvent.nativeKeyEvent.eventTime
                val isClickDown = keyEvent.type == KeyEventType.KeyDown &&
                    (keyEvent.key in CONFIRM_KEYS || keyEvent.key == Key.Spacebar || keyEvent.key == Key.DirectionCenter)
                // Ambient wake: the first input of any kind only wakes the screen. A click must
                // not act on the hidden focused task and a turn must not move focus. A click that
                // follows inside the double-click window is the second half of the same gesture
                // and is swallowed too (the detector's guard). Reads the tier at event time.
                if (ambient.tier != AmbientTier.ACTIVE) {
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        cancelPendingClickJob()
                        if (isClickDown) clickDetector.onClickConsumed(eventTimeMs) else clickDetector.cancelArmed()
                        swallowNextKeyUp = true
                        wakeGuardUntilMs = eventTimeMs + WALL_WAKE_GUARD_MS
                        wakeUp()
                    }
                    return@onKeyEvent true
                }
                if (swallowNextKeyUp && keyEvent.type == KeyEventType.KeyUp) {
                    swallowNextKeyUp = false
                    return@onKeyEvent true
                }
                if (keyEvent.type == KeyEventType.KeyDown) {
                    swallowNextKeyUp = false
                    // Any input keeps the wall awake, overlays included.
                    wakeUp()
                    // The rest of the gesture that woke the wall: every key-down, turns included.
                    if (WallIdleRules.keyDown(AmbientTier.ACTIVE, eventTimeMs, wakeGuardUntilMs) ==
                        WallKeyDecision.SWALLOW_TAIL
                    ) {
                        cancelPendingClickJob()
                        clickDetector.cancelArmed()
                        swallowNextKeyUp = true
                        return@onKeyEvent true
                    }
                }
                // The tail of a click gesture that was already used (wake, double-click, overlay
                // row, undo, non-task row) is ignored wherever it lands.
                if (isClickDown && clickDetector.isGuarded(eventTimeMs)) {
                    cancelPendingClickJob()
                    clickDetector.onClickConsumed(eventTimeMs)
                    swallowNextKeyUp = true
                    return@onKeyEvent true
                }
                // The undo toast is a focus stop of its own (see UndoFocus). A turn counter-clockwise
                // from where focus was puts the glow on the toast, and a click there undoes. A further
                // counter-clockwise turn releases the toast and moves one item up. A click
                // anywhere else acts on what has focus; it is never taken for Undo. Acts on key-down
                // and swallows the key-up.
                if (!isModalOverlayOpen && undoToastIds.isNotEmpty()) {
                    if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key in ROTATION_KEYS) {
                        val result = undoFocusTurn(
                            state = undoFocus,
                            toasts = undoToastIds,
                            focusKey = if (isViewSwitcherFocused) "view-switcher" else selectedFocusKey ?: "none",
                            counterClockwise = isCounterClockwiseKey(keyEvent.key)
                        )
                        undoFocus = result.state
                        if (result.turn != UndoTurn.NOT_HANDLED) {
                            cancelPendingClickJob()
                            clickDetector.cancelArmed()
                            performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                            return@onKeyEvent true
                        }
                    } else if (isClickDown) {
                        val toast = undoFocusClick(undoFocus, undoToastIds)
                        if (toast != null) {
                            cancelPendingClickJob()
                            clickDetector.onClickConsumed(eventTimeMs)
                            swallowNextKeyUp = true
                            undoFocus = undoFocus.copy(focused = null)
                            if (toast == taskUndoToastId) onUndo() else onUndoPlanAcceptance()
                            return@onKeyEvent true
                        }
                    }
                }
                // A click that an overlay below will use (run a row, close it) is not the first
                // click of a pair on the list behind it.
                if (isClickDown && isModalOverlayOpen) {
                    cancelPendingClickJob()
                    clickDetector.onClickConsumed(eventTimeMs)
                }
                // Day organizer key handling — consume all keys when day planner is active
                if (dayOrganizerState !is DayOrganizerState.Idle) {
                    // The planner sits over the voice overlay here, so a click while the answer
                    // or adjustment is being heard stops listening and does nothing else.
                    if (isClickDown && voiceState is VoiceInputState.Listening) {
                        onStopVoice()
                        return@onKeyEvent true
                    }
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        // One key map for every card (see plannerKeyAction): rotate moves the
                        // focus mark through the rows, click runs the focused row.
                        val plannerKey = when (keyEvent.key) {
                            Key.DirectionDown, Key.DirectionRight -> PlannerKey.NEXT
                            Key.DirectionUp, Key.DirectionLeft -> PlannerKey.PREVIOUS
                            Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> PlannerKey.CLICK
                            Key.Escape, Key.Back -> PlannerKey.BACK
                            else -> null
                        }
                        if (plannerKey != null) {
                            val action = plannerKeyAction(dayOrganizerState, plannerKey)
                            if (runPlannerAction(action, plannerHandlers)) {
                                performAppHaptic(
                                    view, context,
                                    if (action is PlannerAction.MoveFocus) AppHapticPattern.NAVIGATE
                                    else AppHapticPattern.CONFIRM
                                )
                            }
                        }
                    }
                    return@onKeyEvent true
                }
                // Voice overlay key handling — consume all keys during non-Idle voice states
                if (voiceState is VoiceInputState.Preview) {
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        when (keyEvent.key) {
                            Key.DirectionRight, Key.DirectionDown, Key.DirectionLeft, Key.DirectionUp -> {
                                val forward = keyEvent.key == Key.DirectionRight || keyEvent.key == Key.DirectionDown
                                val turn = voicePreviewTurn(
                                    current = voicePreviewFocus,
                                    forward = forward,
                                    hasNewListRow = voiceState.response.visibleNewListOffer() != null,
                                    canScrollDown = voiceDraftScrollState.canScrollForward,
                                    canScrollUp = voiceDraftScrollState.canScrollBackward,
                                    hasPlanRow = showsSaveAndPlanRow(voiceState.response, hasCalendarScope),
                                    hasRetryRow = showsRescheduleRetryRow(voiceState.response),
                                    hasPurchaseRow = voiceState.response.visiblePurchase() != null
                                )
                                when (turn) {
                                    is VoicePreviewTurn.Focus -> if (turn.row != voicePreviewFocus) {
                                        voicePreviewFocus = turn.row
                                        performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                    }
                                    VoicePreviewTurn.ScrollDown -> {
                                        clickScope.launch { voiceDraftScrollState.animateScrollBy(detailScrollStepPx) }
                                        performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                    }
                                    VoicePreviewTurn.ScrollUp -> {
                                        clickScope.launch { voiceDraftScrollState.animateScrollBy(-detailScrollStepPx) }
                                        performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                    }
                                }
                            }
                            Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                                when (voicePreviewFocus) {
                                    VOICE_FOCUS_NEW_LIST -> onToggleVoiceNewList()
                                    VOICE_FOCUS_PURCHASE -> onToggleVoicePurchase()
                                    VOICE_FOCUS_SAVE_AND_PLAN -> onSaveAndPlanVoice()
                                    VOICE_FOCUS_CANCEL -> onCancelVoice()
                                    VOICE_FOCUS_RETRY -> onRetryRescheduleVoice()
                                    else -> onConfirmVoice(null)
                                }
                                performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                            }
                        }
                    }
                    return@onKeyEvent true
                }
                if (voiceState is VoiceInputState.Error) {
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        when (keyEvent.key) {
                            Key.DirectionRight, Key.DirectionDown, Key.DirectionLeft, Key.DirectionUp -> {
                                if (voiceState.canRetry) {
                                    voiceErrorFocus = if (voiceErrorFocus == 0) 1 else 0
                                    performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                }
                            }
                            Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                                if (voiceState.canRetry && voiceErrorFocus == 0) {
                                    onRetryVoice()
                                } else {
                                    onDismissVoiceError()
                                }
                                performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                            }
                        }
                    }
                    return@onKeyEvent true
                }
                if (voiceState is VoiceInputState.Processing) {
                    return@onKeyEvent true
                }
                // During Listening, click stops capture; consume all other keys
                if (voiceState is VoiceInputState.Listening) {
                    if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key in CONFIRM_KEYS) {
                        onStopVoice()
                    }
                    return@onKeyEvent true
                }
                // Encoder navigation when context menu is open
                if (contextMenuTask != null) {
                    when (keyEvent.type) {
                        KeyEventType.KeyDown -> {
                            when (keyEvent.key) {
                                Key.DirectionUp, Key.DirectionLeft -> {
                                    contextMenuSelectedIndex = (contextMenuSelectedIndex - 1).coerceAtLeast(0)
                                    performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                }
                                Key.DirectionDown, Key.DirectionRight -> {
                                    contextMenuSelectedIndex = (contextMenuSelectedIndex + 1)
                                        .coerceAtMost((contextMenuDisplayActions.size - 1).coerceAtLeast(0))
                                    performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                }
                                // Click runs the focused row. The last row is Close (or Back in the
                                // Priority sub-menu), so the encoder can always leave without acting.
                                Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                                    val action = contextMenuDisplayActions.getOrNull(contextMenuSelectedIndex)
                                    val task = contextMenuTask
                                    if (action != null && task != null) {
                                        runContextMenuAction(task, action)
                                        performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                                    }
                                }
                                else -> closeContextMenu()
                            }
                        }
                        else -> Unit
                    }
                    return@onKeyEvent true
                }
                // Reorder mode — CW/CCW moves task, click confirms
                if (reorderModeTaskId != null) {
                    when (keyEvent.type) {
                        KeyEventType.KeyDown -> {
                            when (keyEvent.key) {
                                Key.DirectionDown, Key.DirectionRight -> {
                                    val _ = onMoveReorder(1) // whether the task could move further is not needed here
                                    performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                }
                                Key.DirectionUp, Key.DirectionLeft -> {
                                    val _ = onMoveReorder(-1)
                                    performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                }
                                Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                                    onConfirmReorder()
                                    performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                                }
                                Key.Escape, Key.Back -> {
                                    onCancelReorder()
                                }
                                else -> Unit
                            }
                        }
                        else -> Unit
                    }
                    return@onKeyEvent true
                }
                // Recurrence picker — rotate moves focus (or steps a value in adjust mode),
                // click activates the focused row. Cancel / Back rows close it without
                // changes, so the encoder alone can always get out. Escape kept for keyboards.
                if (showRecurrencePicker) {
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        when (keyEvent.key) {
                            Key.DirectionUp, Key.DirectionLeft -> {
                                recurrencePickerState.rotate(-1)
                                performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                            }
                            Key.DirectionDown, Key.DirectionRight -> {
                                recurrencePickerState.rotate(1)
                                performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                            }
                            Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                                recurrencePickerState.click(
                                    onSelectRule = { rule ->
                                        recurrencePickerTask?.let { task -> onSetRecurrence(task, rule) }
                                        showRecurrencePicker = false
                                        recurrencePickerTask = null
                                    },
                                    onDismiss = {
                                        showRecurrencePicker = false
                                        recurrencePickerTask = null
                                    }
                                )
                                performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                            }
                            Key.Escape, Key.Back -> {
                                showRecurrencePicker = false
                                recurrencePickerTask = null
                            }
                            else -> Unit
                        }
                    }
                    return@onKeyEvent true
                }
                // Task detail — read-only, so the only action is Close, which is always the
                // focused row. Rotation scrolls long notes; click closes. Escape kept for keyboards.
                if (showDetailOverlay) {
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        when (keyEvent.key) {
                            Key.DirectionUp, Key.DirectionLeft -> {
                                if (detailScrollState.value > 0) {
                                    clickScope.launch { detailScrollState.animateScrollBy(-detailScrollStepPx) }
                                    performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                }
                            }
                            Key.DirectionDown, Key.DirectionRight -> {
                                if (detailScrollState.value < detailScrollState.maxValue) {
                                    clickScope.launch { detailScrollState.animateScrollBy(detailScrollStepPx) }
                                    performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                }
                            }
                            Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                                showDetailOverlay = false
                                detailTask = null
                                performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                            }
                            Key.Escape, Key.Back -> {
                                showDetailOverlay = false
                                detailTask = null
                            }
                            else -> Unit
                        }
                    }
                    return@onKeyEvent true
                }
                // Search & filter — typing needs a keyboard, so the encoder drives the rows:
                // Voice Search, each filter, Clear All (when shown) and Done. Rotate moves
                // focus, click runs the focused row. Done closes without changing anything.
                if (showSearchOverlay) {
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        val rows = SearchFilterRows.order(
                            showClearAll = activeFilters.isNotEmpty()
                        )
                        val position = rows.indexOf(searchOverlayIndex)
                        when (keyEvent.key) {
                            Key.DirectionUp, Key.DirectionLeft -> {
                                searchOverlayIndex = rows[(position - 1).coerceAtLeast(0)]
                                performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                            }
                            Key.DirectionDown, Key.DirectionRight -> {
                                // A stale index (row just hidden) lands on Done, never on an action.
                                searchOverlayIndex = if (position < 0) {
                                    SearchFilterRows.DONE
                                } else {
                                    rows[(position + 1).coerceAtMost(rows.lastIndex)]
                                }
                                performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                            }
                            Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                                if (position >= 0) {
                                    when (searchOverlayIndex) {
                                        SearchFilterRows.VOICE -> {
                                            showSearchOverlay = false
                                            startVoiceWithPermission()
                                        }
                                        SearchFilterRows.CLEAR_ALL -> {
                                            onClearSearch()
                                            showSearchOverlay = false
                                        }
                                        SearchFilterRows.DONE -> showSearchOverlay = false
                                        else -> SearchFilterRows.filterAt(searchOverlayIndex)?.let { filter ->
                                            onToggleFilter(filter)
                                        }
                                    }
                                    performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                                }
                            }
                            Key.Escape, Key.Back -> showSearchOverlay = false
                            else -> Unit
                        }
                    }
                    return@onKeyEvent true
                }
                // Settings panel open — only Escape/Back dismisses;
                // Enter/Space are left for SettingsPanel's own handler to cycle values
                if (showSettings) {
                    if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key in listOf(Key.Escape, Key.Back)) {
                        showSettings = false
                        performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                    }
                    return@onKeyEvent true
                }
                when (keyEvent.type) {
                    KeyEventType.KeyDown -> {
                        when (keyEvent.key) {
                            // A turn is a new gesture: a waiting first click is dropped, so it can
                            // never complete whichever task the turn moved focus to.
                            Key.DirectionUp, Key.DirectionLeft -> {
                                cancelPendingClickJob(); clickDetector.cancelArmed(); navigateUp(); true
                            }
                            Key.DirectionDown, Key.DirectionRight -> {
                                cancelPendingClickJob(); clickDetector.cancelArmed(); navigateDown(); true
                            }
                            Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                                val focusedNode = selectedFocusKey?.let(focusIndexByKey::get)?.let(focusOrder::getOrNull)
                                if (focusedNode?.task != null && !isViewSwitcherFocused) {
                                    when (clickDetector.onTaskClick(eventTimeMs)) {
                                        EncoderClickDetector.Decision.DOUBLE -> {
                                            cancelPendingClickJob()
                                            contextMenuTask = focusedNode.task
                                            contextMenuSelectedIndex = 0
                                            performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                                        }
                                        EncoderClickDetector.Decision.ARM -> {
                                            val armedAt = eventTimeMs
                                            val clickedKey = focusedNode.key
                                            cancelPendingClickJob()
                                            pendingClickJob = clickScope.launch {
                                                delay(DOUBLE_CLICK_WINDOW_MS)
                                                // Complete only if this click is still the armed
                                                // one and nothing has taken over the encoder since.
                                                if (clickDetector.onWindowElapsed(armedAt) &&
                                                    ambient.tier == AmbientTier.ACTIVE &&
                                                    !modalOverlayOpenNow
                                                ) {
                                                    val task = taskForDeferredClick(
                                                        clickedKey = clickedKey,
                                                        selectedKey = selectedFocusKey,
                                                        latestOrder = latestFocusOrder
                                                    )
                                                    if (task != null) {
                                                        wakeUp()
                                                        performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                                                        latestOnTaskToggle(task)
                                                    }
                                                }
                                            }
                                        }
                                        EncoderClickDetector.Decision.SWALLOW -> {
                                            cancelPendingClickJob()
                                            swallowNextKeyUp = true
                                        }
                                    }
                                } else {
                                    // Non-task row (view switcher, voice, search, settings, folder
                                    // header) acts at once. Its click is consumed, so a quick second
                                    // click cannot land as a fresh click on whatever it focuses next
                                    // (a folder header click moves focus onto that folder's first task).
                                    cancelPendingClickJob()
                                    val tailOfEarlierClick = clickDetector.onClickConsumed(eventTimeMs)
                                    // The Completed row folds and unfolds, so the second half of a
                                    // double-click must not undo the first.
                                    if (!(tailOfEarlierClick && focusedNode?.type == FocusNodeType.COMPLETED_HEADER)) {
                                        selectCurrent()
                                    }
                                }
                                true
                            }
                            else -> { wakeUp(); false }
                        }
                    }
                    else -> false
                }
            }
            .graphicsLayer { alpha = screenAlpha }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .offset {
                    IntOffset(ambientPromptOffsetXDp.dp.roundToPx(), ambientPromptOffsetYDp.dp.roundToPx())
                }
                .padding(top = dims.topPadding, start = dims.horizontalPadding, end = dims.horizontalPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (dims.contentMaxWidth != Dp.Unspecified)
                            Modifier.widthIn(max = dims.contentMaxWidth)
                        else Modifier
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // One row, left to right in the encoder's order, laid out like the calendar page:
                // view switcher, Voice, the clock (not a stop), Search, Settings. The fixed-size
                // controls are measured first and the clock gets only the width that is left, so
                // at 600 dp nothing can sit on top of anything else.
                ViewSwitcherPill(
                    options = viewSwitcherOptions,
                    selectedKey = selectedViewKey,
                    onSelect = { key ->
                        isViewSwitcherFocused = true
                        if (key == "calendar") onSwitchToCalendar()
                    },
                    isAmbientMode = isAmbientMode,
                    // Same coral glow and 2 dp edge as a focused task card, shared with the calendar page.
                    modifier = Modifier.wallPillFocus(focused = isViewSwitcherFocused && !isAmbientMode && focusedUndoToast == null)
                )
                if (!isAmbientMode && voiceState is VoiceInputState.Idle && dayOrganizerState is DayOrganizerState.Idle) {
                    FocusFlagReader(voiceButtonFocused) { focused ->
                        VoiceShortcutButton(
                            isFocused = focused,
                            onClick = {
                                wakeUp()
                                isViewSwitcherFocused = false
                                selectedFocusKey = VoiceButtonKey
                                startVoiceWithPermission()
                            }
                        )
                    }
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    ClockHeader(
                        isAmbientMode = isAmbientMode,
                        // Portrait (600 dp wide) has no room for the full date and sync text.
                        compact = configuration.screenWidthDp < 720,
                        isOnline = isOnline,
                        lastSyncTime = lastSyncTime,
                        lastSyncSuccess = lastSyncSuccess,
                        staleAfterMinutes = staleAfterMinutes(syncIntervalMinutes),
                        onSyncClick = onRefresh
                    )
                }
                if (isSyncing && !isAmbientMode) SyncIndicator()
                if (error != null && !isAmbientMode) ErrorBadge(error = error, onDismiss = onDismissError)
                if (!isAmbientMode) {
                    FocusFlagReader(searchButtonFocused) { focused ->
                        SearchShortcutButton(
                            isFocused = focused,
                            onClick = {
                                wakeUp()
                                isViewSwitcherFocused = false
                                selectedFocusKey = SearchButtonKey
                                showSearchOverlay = true
                                searchOverlayIndex = 0
                            }
                        )
                    }
                    FocusFlagReader(settingsButtonFocused) { focused ->
                        SettingsShortcutButton(
                            isFocused = focused,
                            onClick = {
                                wakeUp()
                                isViewSwitcherFocused = false
                                selectedFocusKey = SettingsButtonKey
                                showSettings = true
                            }
                        )
                    }
                }
            }

            // Focus breadcrumb, in the gap between the header and the list. The line is always
            // laid out (at least the usual gap tall), so it fades in and out without moving anything.
            // It is a band of its own above the list, not drawn over it: the list starts at the
            // band's bottom edge and clips there (see the LazyColumn below), so a row scrolled up
            // is cut cleanly at that edge and never sits half under the crumb text.
            FocusBreadcrumb(
                crumb = lastBreadcrumb,
                visible = breadcrumbVisible,
                minHeight = dims.headerContentGap,
                color = colors.textSecondary
            )

            // Active search and filters, as a row in the column (not an overlay), so it can never sit
            // on top of the header. It appears only while a search or filter is on.
            if (isSearchActive) {
                val filterLabel = buildString {
                    if (activeFilters.isNotEmpty()) {
                        append(activeFilters.joinToString(" \u00B7 ") { filter ->
                            when (filter) {
                                TaskFilter.OVERDUE -> "Overdue"
                                TaskFilter.DUE_TODAY -> "Due today"
                                TaskFilter.DUE_THIS_WEEK -> "Due this week"
                                TaskFilter.HIGH_PRIORITY -> "High priority"
                                TaskFilter.RECURRING -> "Recurring"
                            }
                        })
                    }
                }
                Row(
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .background(colors.surfaceElevated, MaterialTheme.shapes.medium)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = filterLabel.trim(),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            when {
                isLoading -> LoadingState(onRefresh = onRefresh, onStartVoice = startVoiceWithPermission)
                ambient.tier == AmbientTier.QUIET -> QuietModeContent(
                    tasks = quietTasks,
                    today = today,
                    loadFailureReason = loadFailureReason.takeIf { taskLists.isEmpty() }
                )
                // Nothing loaded yet and the last try failed: say so, never "Nothing pending".
                taskLists.isEmpty() && loadFailureReason != null -> LoadFailedState(
                    reason = loadFailureReason,
                    isAmbientMode = isAmbientMode,
                    onRefresh = onRefresh
                )
                taskLists.isEmpty() -> EmptyState(isAmbientMode = isAmbientMode, onRefresh = onRefresh, onStartVoice = startVoiceWithPermission)
                sectionModels.isEmpty() -> NoMatchState()
                else -> {
                    LazyColumn(
                        state = listState,
                        // A little room at the top so a folder scrolled to the top of the list, and
                        // its focus glow, sit clear of the breadcrumb band's edge.
                        contentPadding = PaddingValues(top = ListTopClearance, bottom = dims.bottomContentPadding),
                        verticalArrangement = Arrangement.spacedBy(dims.folderSpacing),
                        modifier = Modifier
                            .fillMaxSize()
                            // The page dots (drawn by MainActivity) sit 8 dp up from the bottom edge and
                            // are 14 dp tall. Ending the list above them keeps any focused row, and the
                            // Completed label, clear of the dots.
                            .padding(bottom = PageDotsClearance)
                            // The list's top edge is the breadcrumb band's bottom edge. Clip there
                            // so nothing in the list (a row or its glow) ever draws over the band.
                            .clipToBounds()
                            .then(
                                if (dims.contentMaxWidth != Dp.Unspecified)
                                    Modifier.widthIn(max = dims.contentMaxWidth)
                                else Modifier
                            )
                    ) {
                        items(
                            items = sectionModels,
                            key = { model -> model.taskList.id }
                        ) { model ->
                            // No task shows focus while the view switcher holds it. Read lazily by
                            // the rows, so a detent recomposes only the rows whose answer changes.
                            val folderId = model.taskList.id
                            val folderFocusKey = remember(folderId, focusOrder, focusIndexByKey) {
                                derivedStateOf {
                                    if (!isViewSwitcherFocused && currentFocusedUndoToast == null && selectedFolderId == folderId) selectedFocusKey else null
                                }
                            }
                            FolderSection(
                                model = model,
                                isExpanded = model.taskList.id == expandedFolderId,
                                selectedFocusKey = folderFocusKey,
                                isAmbientMode = isAmbientMode,
                                scheduledTaskIds = scheduledTaskIds,
                                scheduledTaskTimes = scheduledTaskTimes,
                                today = today,
                                purchaseCountsByTask = purchaseCountsForTasks,
                                listPurchaseCount = purchaseCountsForLists[model.taskList.id],
                                holdProgressFraction = 0f,
                                onHeaderClick = {
                                    wakeUp()
                                    isViewSwitcherFocused = false
                                    if (expandedFolderId == model.taskList.id) {
                                        expandedFolderId = null
                                    } else {
                                        expandedFolderId = model.taskList.id
                                    }
                                    selectedFocusKey = folderHeaderKey(model.taskList.id)
                                    performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                },
                                completedOpen = model.taskList.id == completedOpenFolderId,
                                onCompletedClick = {
                                    wakeUp()
                                    isViewSwitcherFocused = false
                                    selectedFocusKey = completedHeaderKey(model.taskList.id)
                                    performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                                    completedOpenFolderId =
                                        if (completedOpenFolderId == model.taskList.id) null else model.taskList.id
                                },
                                onParentClick = { parent ->
                                    wakeUp()
                                    isViewSwitcherFocused = false
                                    val parentFocusKey = taskFocusKey(model.taskList.id, parent.id)
                                    selectedFocusKey = parentFocusKey
                                    performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                                    onTaskToggle(parent)
                                },
                                onTaskToggle = { task ->
                                    wakeUp()
                                    isViewSwitcherFocused = false
                                    selectedFocusKey = taskFocusKey(model.taskList.id, task.id)
                                    performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                                    onTaskToggle(task)
                                },
                                onTaskLongClick = { task ->
                                    wakeUp()
                                    isViewSwitcherFocused = false
                                    selectedFocusKey = taskFocusKey(model.taskList.id, task.id)
                                    contextMenuTask = task
                                    contextMenuSelectedIndex = 0
                                },
                                onOpenScheduledTask = onOpenScheduledTask
                            )
                        }
                    }
                }
            }
        }

        // Overlays
        if (showSettings) {
            SettingsPanel(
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
                onDismiss = { showSettings = false },
                onPlanDay = onPlanDay,
                hasCalendarScope = hasCalendarScope,
                energyProfile = energyProfile,
                onEnergyProfileChange = onEnergyProfileChange,
                calendars = calendars,
                selectedCalendarId = selectedCalendarId,
                onSelectCalendar = onSelectCalendar
            )
        }

        // Context menu overlay
        TaskContextMenu(
            visible = contextMenuTask != null,
            title = contextMenuTitle,
            actions = contextMenuDisplayActions,
            selectedActionIndex = contextMenuSelectedIndex,
            onActionSelected = { action ->
                val task = contextMenuTask ?: return@TaskContextMenu
                runContextMenuAction(task, action)
            },
            onDismiss = { closeContextMenu() }
        )

        // Task Detail overlay
        TaskDetailOverlay(
            visible = showDetailOverlay,
            task = detailTask,
            listName = detailListName,
            scrollState = detailScrollState,
            onDismiss = { showDetailOverlay = false; detailTask = null }
        )

        // Search & Filter overlay
        SearchFilterOverlay(
            visible = showSearchOverlay,
            activeFilters = activeFilters,
            selectedIndex = searchOverlayIndex,
            onVoiceSearch = {
                showSearchOverlay = false
                startVoiceWithPermission()
            },
            onToggleFilter = { filter ->
                onToggleFilter(filter)
            },
            onClearAll = {
                onClearSearch()
                showSearchOverlay = false
            },
            onDismiss = { showSearchOverlay = false }
        )

        // Recurrence Picker overlay
        RecurrencePickerOverlay(
            visible = showRecurrencePicker,
            currentRule = recurrencePickerTask?.recurrenceRule,
            taskDueDate = recurrencePickerTask?.dueDate,
            state = recurrencePickerState,
            onSelectRule = { rule ->
                recurrencePickerTask?.let { task -> onSetRecurrence(task, rule) }
                showRecurrencePicker = false
                recurrencePickerTask = null
            },
            onDismiss = {
                showRecurrencePicker = false
                recurrencePickerTask = null
            }
        )

        // Voice overlay — renders when voice state is not Idle
        TaskWallVoiceOverlay(
            voiceState = voiceState,
            voiceAmplitude = voiceAmplitude,
            voicePreviewFocus = voicePreviewFocus,
            voiceErrorFocus = voiceErrorFocus,
            onStopVoice = onStopVoice,
            onConfirmVoice = onConfirmVoice,
            onCancelVoice = onCancelVoice,
            onRetryVoice = onRetryVoice,
            onDismissVoiceError = onDismissVoiceError,
            onToggleNewList = onToggleVoiceNewList,
            onTogglePurchase = onToggleVoicePurchase,
            defaultListName = voiceDefaultListName,
            calendarAvailable = hasCalendarScope,
            onSaveAndPlan = onSaveAndPlanVoice,
            onRetryReschedule = onRetryRescheduleVoice,
            draftScrollState = voiceDraftScrollState
        )

        // Day organizer overlay (when unified voice routes to day planning)
        DayOrganizerOverlay(
            state = dayOrganizerState,
            onAccept = onAcceptDayPlan,
            onAdjust = onAdjustDayPlan,
            onCancel = onCancelDayOrganizer,
            onRetry = onRetryDayOrganizer,
            onPlanAnyway = onPlanAnywayDayOrganizer,
            onRetryFailed = onRetryFailedDayPlanBlocks,
            onSetPendingRemove = onSetPendingRemoveBlock,
            onConfirmRemoveBlock = onConfirmRemoveBlock,
            taskNameById = taskNameById,
            onAnswerQuestion = onAnswerDayPlanQuestion,
            onPlanWithoutAnswer = onPlanDayWithoutAnswer,
            isListening = voiceState is VoiceInputState.Listening,
            notice = plannerNotice
        )

        // Bottom toasts — stacked in one column so they never sit on top of each other.
        // Top to bottom: transient message, plan undo, task undo. A hidden toast takes no
        // height, so whichever ones are showing settle down onto the bottom edge.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Transient message toast. The calendar page draws the same one.
            TransientMessageToast(message = transientMessage, bottomGap = ToastStackGap)

            // Plan undo toast — above the task undo toast
            UndoToast(
                visible = planUndoState != null,
                overrideMessage = planUndoState?.let { it.message ?: planAddedMessage(it.eventCount) },
                actionLabel = if (planUndoState?.isRetry == true) "Try again" else "Undo",
                focused = planUndoState != null && focusedUndoToast == planUndoStopId(planUndoState.serial),
                onUndo = onUndoPlanAcceptance,
                onDismiss = onDismissPlanUndo
            )
            // Gap under the plan undo toast, fading on the same timing as the toast itself
            AnimatedVisibility(
                visible = planUndoState != null && undoVisible,
                enter = fadeIn(tween(WallAnimations.MEDIUM)),
                exit = fadeOut(tween(WallAnimations.MEDIUM))
            ) {
                Spacer(modifier = Modifier.height(ToastStackGap))
            }

            // Undo toast — bottom-most, still beneath the tap-to-wake overlay in z-order
            UndoToast(
                visible = undoVisible,
                taskTitle = undoMessage,
                focused = undoVisible && focusedUndoToast != null && focusedUndoToast == taskUndoToastId,
                onUndo = onUndo,
                onDismiss = onDismissUndo
            )
        }

        // Tap-to-wake overlay for ambient modes
        if (isAmbientMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { wakeUp() }
            )
        }
    }
}

/**
 * List, parent and task joined with a chevron, kept to about [maxChars] so it fits one line. The
 * middle (the parent task) is shortened first with an ellipsis, then the list name, and the
 * focused task's own title last.
 */
private fun breadcrumbText(parts: List<String>, maxChars: Int = 70): String {
    val separator = " \u203A "
    val shown = parts.toMutableList()
    fun total() = shown.sumOf { it.length } + separator.length * (shown.size - 1)
    val order = buildList {
        if (shown.size == 3) add(1)
        add(0)
        add(shown.lastIndex)
    }
    for (i in order) {
        val over = total() - maxChars
        if (over <= 0) break
        val minKeep = if (i == shown.lastIndex) 12 else 6
        val keep = (shown[i].length - over - 1).coerceAtLeast(minKeep)
        if (keep < shown[i].length) shown[i] = shown[i].take(keep).trimEnd() + "\u2026"
    }
    return shown.joinToString(separator)
}

/**
 * The longest form of [parts] whose measured width fits [maxWidthPx]. The full text is used
 * whenever it fits; otherwise the largest character budget for [breadcrumbText] that fits is
 * found by bisection (a handful of measures, only when focus moves). If even the shortest form
 * is too wide, the Text's own ellipsis takes over.
 */
internal fun fitBreadcrumb(parts: List<String>, maxWidthPx: Int, widthOf: (String) -> Int): String {
    val full = breadcrumbText(parts, maxChars = Int.MAX_VALUE)
    if (maxWidthPx <= 0 || widthOf(full) <= maxWidthPx) return full
    var low = 1
    var high = full.length
    var best = breadcrumbText(parts, maxChars = 1)
    while (low <= high) {
        val mid = (low + high) / 2
        val candidate = breadcrumbText(parts, maxChars = mid)
        if (widthOf(candidate) <= maxWidthPx) {
            best = candidate
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return best
}

/** Reads a focus flag in its own scope, so only the button it wraps recomposes when the flag flips. */
@Composable
private fun FocusFlagReader(flag: State<Boolean>, content: @Composable (Boolean) -> Unit) {
    content(flag.value)
}

/**
 * The focus breadcrumb band. Its own composable so a new crumb recomposes only this band. The
 * available width comes from the band's laid-out size, and fitted text is cached per (crumb, width)
 * so a revisited task needs no text measuring.
 */
@Composable
private fun FocusBreadcrumb(
    crumb: State<List<String>?>,
    visible: Animatable<Float, AnimationVector1D>,
    minHeight: Dp,
    color: Color
) {
    val crumbStyle = MaterialTheme.typography.labelSmall
    val textMeasurer = rememberTextMeasurer()
    var availableWidthPx by remember { mutableIntStateOf(0) }
    val fitCache = remember(crumbStyle) { HashMap<Pair<List<String>, Int>, String>() }
    val currentCrumb = crumb.value
    // Uses the whole width, and only shortens names when the full text truly does not
    // fit, measured in the real font. The focused task's own title is cut last.
    val crumbText = remember(currentCrumb, availableWidthPx, crumbStyle) {
        if (currentCrumb == null || availableWidthPx <= 0) {
            ""
        } else {
            val cacheKey = currentCrumb to availableWidthPx
            fitCache[cacheKey] ?: fitBreadcrumb(currentCrumb, availableWidthPx) { candidate ->
                textMeasurer.measure(
                    text = candidate,
                    style = crumbStyle,
                    maxLines = 1,
                    softWrap = false
                ).size.width
            }.also {
                if (fitCache.size >= 24) fitCache.clear()
                fitCache[cacheKey] = it
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .onSizeChanged { availableWidthPx = it.width },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = crumbText,
            style = crumbStyle,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.graphicsLayer { alpha = visible.value }
        )
    }
}

/** Space kept free at the bottom of the task list for the page dots: 8 dp margin, 14 dp dots, 14 dp air. */
private val PageDotsClearance = 36.dp

/** Space above the first folder, so a folder at the top of the list clears the breadcrumb band. */
private val ListTopClearance = 8.dp
