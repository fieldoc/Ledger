package com.example.todowallapp.ui.screens

import com.example.todowallapp.ui.theme.LocalWallColors

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.ui.components.ClockHeader
import com.example.todowallapp.ui.components.FocusGlowEasing
import com.example.todowallapp.ui.components.wallFocusGlow
import com.example.todowallapp.ui.components.computeNextActions
import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.data.model.TaskFilter
import com.example.todowallapp.ui.components.RecurrencePickerOverlay
import com.example.todowallapp.ui.components.RecurrencePickerState
import com.example.todowallapp.ui.components.SearchFilterOverlay
import com.example.todowallapp.ui.components.SearchFilterRows
import com.example.todowallapp.ui.components.TaskContextMenu
import com.example.todowallapp.ui.components.TaskContextMenuAction
import com.example.todowallapp.ui.components.TaskDetailOverlay
import com.example.todowallapp.ui.components.ViewSwitcherOption
import com.example.todowallapp.ui.components.ViewSwitcherPill
import com.example.todowallapp.ui.components.SettingsPanel
import com.example.todowallapp.ui.components.UndoToast
import com.example.todowallapp.ui.theme.WallAnimations
import com.example.todowallapp.ui.utils.AppHapticPattern
import com.example.todowallapp.ui.utils.performAppHaptic
import com.example.todowallapp.ui.utils.rememberLayoutDimensions
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.viewmodel.TaskWallViewModel
import com.example.todowallapp.data.model.ThemeMode
import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.ui.components.DayOrganizerOverlay
import com.example.todowallapp.voice.VoiceInputState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.random.Random

/** Vertical gap between toasts stacked at the bottom of the wall. */
private val ToastStackGap = 12.dp

/** Corner radius for the view switcher's focus glow; large enough to follow the pill's round ends. */
private val ViewSwitcherGlowRadius = 24.dp

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun TaskWallScreen(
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
    onStartUnifiedVoice: () -> Unit = {},
    onStopVoice: () -> Unit = {},
    onRetryVoice: () -> Unit = {},
    onCancelVoice: () -> Unit = {},
    onConfirmVoice: (targetListId: String?) -> Unit = {},
    onDismissVoiceError: () -> Unit = {},
    // Day organizer (routed from unified voice)
    dayOrganizerState: DayOrganizerState = DayOrganizerState.Idle,
    onAcceptDayPlan: () -> Unit = {},
    onAdjustDayPlan: () -> Unit = {},
    onCancelDayOrganizer: () -> Unit = {},
    onRetryDayOrganizer: () -> Unit = {},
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
    isOnline: Boolean = true,
    lastSyncTime: LocalDateTime? = null,
    lastSyncSuccess: Boolean? = null,
    undoVisible: Boolean = false,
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
    groundingEnabled: Boolean = false,
    onGroundingToggle: (Boolean) -> Unit = {},
    energyProfile: EnergyProfile = EnergyProfile.BALANCED,
    onEnergyProfileChange: (EnergyProfile) -> Unit = {},
    ambientLightMonitoringEnabled: Boolean = true,
    onSetBrightness: (Float) -> Unit = {},
    transientMessage: String? = null,
    // Search, filter, reorder, priority, recurrence
    isSearchActive: Boolean = false,
    searchQuery: String? = null,
    activeFilters: Set<TaskFilter> = emptySet(),
    filteredTasks: List<Pair<Task, String>> = emptyList(),
    reorderModeTaskId: String? = null,
    onToggleFilter: (TaskFilter) -> Unit = {},
    onSetSearchQuery: (String) -> Unit = {},
    onClearSearch: () -> Unit = {},
    onSetPriority: (Task, TaskPriority) -> Unit = { _, _ -> },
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
    // Reports the ambient tier so things drawn over the pager (the page dots) can dim with it.
    onAmbientChange: (dimmed: Boolean, asleep: Boolean) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val view = LocalView.current
    val colors = LocalWallColors.current
    val dims = rememberLayoutDimensions()
    var today by remember { mutableStateOf(LocalDate.now()) }
    // Refresh `today` at midnight so urgency badges stay correct on always-on kiosk
    LaunchedEffect(Unit) {
        while (true) {
            val now = LocalDateTime.now()
            val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay()
            val msUntilMidnight = java.time.Duration.between(now, nextMidnight).toMillis()
            delay(msUntilMidnight + 500) // small buffer past midnight
            today = LocalDate.now()
        }
    }
    var selectedFocusKey by remember { mutableStateOf<String?>(null) }
    val ambient = rememberAmbientTierState()
    val isAmbientMode = ambient.tier != AmbientTier.ACTIVE
    var showSettings by remember { mutableStateOf(false) }
    val isAnyOverlayOpen = showSettings ||
        voiceState !is VoiceInputState.Idle ||
        dayOrganizerState !is DayOrganizerState.Idle
    var ambientPromptOffsetXDp by remember { mutableIntStateOf(0) }
    var ambientPromptOffsetYDp by remember { mutableIntStateOf(0) }
    val clickScope = rememberCoroutineScope()
    var isViewSwitcherFocused by remember { mutableStateOf(false) }
    var contextMenuTask by remember { mutableStateOf<Task?>(null) }
    var contextMenuSelectedIndex by remember { mutableIntStateOf(0) }
    // Priority sub-menu opened by the encoder. Keyed on the task so every opening starts
    // at the top level. (Touch still uses the menu's own internal sub-menu.)
    var contextMenuSubMenuOpen by remember(contextMenuTask) { mutableStateOf(false) }
    var voicePreviewFocus by remember { mutableIntStateOf(0) } // 0=Confirm, 1=Cancel
    var voiceErrorFocus by remember { mutableIntStateOf(0) } // 0=Retry, 1=Dismiss
    var lastEncoderClickTimeMs by remember { mutableLongStateOf(0L) }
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
    var showRecurrencePicker by remember { mutableStateOf(false) }
    var recurrencePickerTask by remember { mutableStateOf<Task?>(null) }
    // Screen, focused row, adjust mode and Custom field values; driven by both the
    // encoder (key handler below) and touch (the overlay's callbacks).
    val recurrencePickerState = remember { RecurrencePickerState() }
    var isSearchFocused by remember { mutableStateOf(false) }
    val viewSwitcherOptions = remember {
        listOf(
            ViewSwitcherOption(key = "tasks", label = "Tasks"),
            ViewSwitcherOption(key = "calendar", label = "Calendar")
        )
    }
    val contextMenuActions = remember(contextMenuTask) {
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
    val breadcrumbScope = rememberCoroutineScope()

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
    val sectionModels = remember(taskLists) { buildFolderSectionModels(taskLists) }
    var expandedFolderId by remember { mutableStateOf<String?>(null) }
    val ambientPromptAlpha by if (isAmbientMode) {
        val ambientPromptTransition = rememberInfiniteTransition(label = "ambientPromptTransition")
        ambientPromptTransition.animateFloat(
            initialValue = if (ambient.tier == AmbientTier.SLEEP) 0.62f else 0.68f,
            targetValue = if (ambient.tier == AmbientTier.SLEEP) 0.88f else 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4000),
                repeatMode = RepeatMode.Reverse
            ),
            label = "ambientPromptAlpha"
        )
    } else {
        rememberUpdatedState(1f)
    }

    // The "Completed" divider is a plain label, so it is not an encoder stop: a detent there
    // showed nothing on screen. Every remaining stop has a visible focused look.
    val focusOrder = remember(sectionModels, expandedFolderId) {
        buildFocusOrder(sectionModels, expandedFolderId)
            .filterNot { node -> node.type == FocusNodeType.COMPLETED_HEADER }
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
    val quietTasks = remember(sectionModels) {
        val allTasksWithListName = sectionModels.flatMap { model ->
            model.pendingGroups.flatMap { group ->
                listOf(model.taskList.title to group.parent) +
                    group.children.map { model.taskList.title to it }
            }
        }
        val subtaskCounts = sectionModels.flatMap { model ->
            model.subtaskProgressMap.entries.map { (id, progress) ->
                id to (progress.total to progress.completed)
            }
        }.toMap()
        computeNextActions(allTasksWithListName, subtaskCounts, limit = 3)
    }

    // Breadcrumb: derive current folder name and task title from focus state
    val breadcrumbInfo by remember(focusOrder, focusIndexByKey, sectionModels) {
        derivedStateOf {
            val node = selectedFocusKey
                ?.let { key -> focusIndexByKey[key] }
                ?.let(focusOrder::getOrNull)
            if (node == null || node.type == FocusNodeType.SETTINGS_BUTTON || node.type == FocusNodeType.VOICE_BUTTON || node.type == FocusNodeType.SEARCH_BUTTON) {
                null
            } else {
                val folderName = sectionModels.firstOrNull { it.taskList.id == node.folderId }?.taskList?.title ?: ""
                val taskTitle = node.task?.title ?: ""
                folderName to taskTitle
            }
        }
    }

    // Breadcrumb auto-hide: fade in on focus change, fade out after 3 s. Its line is always laid
    // out, so showing or hiding it never moves the rest of the screen. The last text is kept so
    // it can fade out instead of vanishing.
    var lastBreadcrumb by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(selectedFocusKey) {
        val info = breadcrumbInfo
        if (info != null && info.second.isNotEmpty()) {
            lastBreadcrumb = info
            breadcrumbVisible.animateTo(1f, tween(WallAnimations.LONG, easing = FocusGlowEasing))
            delay(3000)
        }
        breadcrumbVisible.animateTo(0f, tween(WallAnimations.LONG, easing = FocusGlowEasing))
    }

    LaunchedEffect(sectionModels) {
        if (sectionModels.none { it.taskList.id == expandedFolderId }) {
            expandedFolderId = sectionModels.firstOrNull()?.taskList?.id
        }
    }

    LaunchedEffect(expandedFolderId) {
        expandedFolderId?.let(onSelectTaskList)
    }


    LaunchedEffect(focusOrder, focusIndexByKey) {
        if (focusOrder.isEmpty()) {
            selectedFocusKey = null
            if (!isLoading) {
                isViewSwitcherFocused = true
            }
            return@LaunchedEffect
        }

        if (selectedFocusKey == null) {
            selectedFocusKey = focusOrder.firstOrNull { node ->
                node.type == FocusNodeType.PENDING_PARENT ||
                    node.type == FocusNodeType.PENDING_CHILD ||
                    node.type == FocusNodeType.COMPLETED_TASK
            }?.key ?: focusOrder.first().key
            return@LaunchedEffect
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

    LaunchedEffect(selectedFocusKey, focusOrder, focusIndexByKey, expandedFolderId) {
        val selectedNode = selectedFocusKey
            ?.let { key -> focusIndexByKey[key] }
            ?.let(focusOrder::getOrNull)
            ?: return@LaunchedEffect
        if (selectedNode.type != FocusNodeType.SETTINGS_BUTTON && selectedNode.type != FocusNodeType.VOICE_BUTTON && selectedNode.type != FocusNodeType.SEARCH_BUTTON && selectedNode.folderId != expandedFolderId) {
            expandedFolderId = selectedNode.folderId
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

    AmbientTierEffects(
        state = ambient,
        isAnyOverlayOpen = isAnyOverlayOpen,
        sleepStartHour = sleepStartHour,
        sleepEndHour = sleepEndHour,
        lightMonitoringEnabled = ambientLightMonitoringEnabled
    )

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

    fun wakeUp() {
        ambient.wakeUp(System.currentTimeMillis())
        onSetBrightness(-1f)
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
        runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(ambient.tier) {
        onAmbientChange(ambient.tier != AmbientTier.ACTIVE, ambient.tier == AmbientTier.SLEEP)
    }

    // The click (or turn) that wakes the wall from either ambient tier must only wake it. The
    // key-up that follows a waking key-down is swallowed too, so it cannot trigger undo.
    var swallowWakeKeyUp by remember { mutableStateOf(false) }

    val screenAlpha by animateFloatAsState(
        targetValue = when (ambient.tier) {
            AmbientTier.ACTIVE -> 1f
            AmbientTier.QUIET -> 0.42f
            AmbientTier.SLEEP -> 0f
        },
        animationSpec = tween(durationMillis = 1000),
        label = "screenAlpha"
    )

    // LCD brightness control for ambient tiers
    LaunchedEffect(ambient.tier) {
        when (ambient.tier) {
            AmbientTier.SLEEP -> onSetBrightness(0.01f)
            AmbientTier.QUIET -> onSetBrightness(0.15f)
            AmbientTier.ACTIVE -> onSetBrightness(-1f)
        }
    }

    // Reset voice preview focus when entering Preview state
    LaunchedEffect(voiceState) {
        if (voiceState is VoiceInputState.Preview) {
            voicePreviewFocus = 0
        }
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
            .background(if (ambient.tier == AmbientTier.SLEEP) Color.Black else colors.surfaceBackground)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { keyEvent ->
                // Ambient wake: the first input of any kind only wakes the screen. A click must
                // not act on the hidden focused task and a turn must not move focus. Reads the
                // tier at event time rather than from composition.
                if (ambient.tier != AmbientTier.ACTIVE) {
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        pendingClickJob?.cancel()
                        pendingClickJob = null
                        lastEncoderClickTimeMs = 0L
                        swallowWakeKeyUp = true
                        wakeUp()
                    }
                    return@onKeyEvent true
                }
                if (swallowWakeKeyUp && keyEvent.type == KeyEventType.KeyUp) {
                    swallowWakeKeyUp = false
                    return@onKeyEvent true
                }
                if (keyEvent.type == KeyEventType.KeyDown) swallowWakeKeyUp = false
                // Undo toast intercept: Enter while undo is visible triggers undo
                if (undoVisible && !isModalOverlayOpen && keyEvent.type == KeyEventType.KeyUp && keyEvent.key in CONFIRM_KEYS) {
                    onUndo()
                    return@onKeyEvent true
                }
                // Day organizer key handling — consume all keys when day planner is active
                if (dayOrganizerState !is DayOrganizerState.Idle) {
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        when (dayOrganizerState) {
                            is DayOrganizerState.Processing -> {
                                // Processing: spinner only, no key actions
                            }
                            is DayOrganizerState.PlanReady -> {
                                // Same model as CalendarScreen: rows are the plan blocks, then
                                // Accept, Adjust, Cancel. Rotate moves focus, click acts.
                                val blockCount = dayOrganizerState.plan.blocks.size
                                val fi = dayOrganizerState.focusedIndex
                                when (keyEvent.key) {
                                    Key.DirectionDown, Key.DirectionRight -> {
                                        onSetPendingRemoveBlock(null)
                                        onDayOrganizerFocusChange((fi + 1).coerceAtMost(blockCount + 2))
                                        performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                    }
                                    Key.DirectionUp, Key.DirectionLeft -> {
                                        onSetPendingRemoveBlock(null)
                                        onDayOrganizerFocusChange((fi - 1).coerceAtLeast(0))
                                        performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                    }
                                    Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                                        when {
                                            fi < blockCount -> {
                                                // First click marks the block, second click removes it.
                                                if (dayOrganizerState.pendingRemoveIndex == fi) {
                                                    onConfirmRemoveBlock(fi)
                                                } else {
                                                    onSetPendingRemoveBlock(fi)
                                                }
                                            }
                                            fi == blockCount -> onAcceptDayPlan()
                                            fi == blockCount + 1 -> onAdjustDayPlan()
                                            fi == blockCount + 2 -> onCancelDayOrganizer()
                                        }
                                        performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                                    }
                                    Key.Escape, Key.Back -> onCancelDayOrganizer()
                                    else -> Unit
                                }
                            }
                            is DayOrganizerState.PartialSuccess -> {
                                // As in CalendarScreen: click retries the failed blocks, rotating dismisses.
                                when (keyEvent.key) {
                                    Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter ->
                                        onRetryFailedDayPlanBlocks(dayOrganizerState.failedBlocks)
                                    Key.DirectionDown, Key.DirectionRight, Key.DirectionUp, Key.DirectionLeft,
                                    Key.Escape, Key.Back -> onCancelDayOrganizer()
                                    else -> Unit
                                }
                            }
                            is DayOrganizerState.Error -> {
                                if (keyEvent.key in CONFIRM_KEYS) {
                                    if (dayOrganizerState.canRetry) onRetryDayOrganizer() else onCancelDayOrganizer()
                                } else if (keyEvent.key == Key.Escape || keyEvent.key == Key.Back) {
                                    onCancelDayOrganizer()
                                }
                            }
                            else -> {}
                        }
                    }
                    return@onKeyEvent true
                }
                // Voice overlay key handling — consume all keys during non-Idle voice states
                if (voiceState is VoiceInputState.Preview) {
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        when (keyEvent.key) {
                            Key.DirectionRight, Key.DirectionDown, Key.DirectionLeft, Key.DirectionUp -> {
                                voicePreviewFocus = if (voicePreviewFocus == 0) 1 else 0
                                performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                            }
                            Key.Enter, Key.NumPadEnter -> {
                                if (voicePreviewFocus == 0) {
                                    onConfirmVoice(voiceState.targetListId)
                                } else {
                                    onCancelVoice()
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
                            Key.Enter, Key.NumPadEnter -> {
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
                                Key.DirectionUp, Key.DirectionRight -> {
                                    contextMenuSelectedIndex = (contextMenuSelectedIndex - 1).coerceAtLeast(0)
                                    performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                }
                                Key.DirectionDown, Key.DirectionLeft -> {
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
                                Key.DirectionDown, Key.DirectionLeft -> {
                                    val _ = onMoveReorder(1) // whether the task could move further is not needed here
                                    performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                }
                                Key.DirectionUp, Key.DirectionRight -> {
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
                            Key.DirectionUp, Key.DirectionRight -> {
                                recurrencePickerState.rotate(-1)
                                performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                            }
                            Key.DirectionDown, Key.DirectionLeft -> {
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
                            Key.DirectionUp, Key.DirectionRight -> {
                                if (detailScrollState.value > 0) {
                                    clickScope.launch { detailScrollState.animateScrollBy(-detailScrollStepPx) }
                                    performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                                }
                            }
                            Key.DirectionDown, Key.DirectionLeft -> {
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
                            showClearAll = activeFilters.isNotEmpty() || searchQuery != null
                        )
                        val position = rows.indexOf(searchOverlayIndex)
                        when (keyEvent.key) {
                            Key.DirectionUp, Key.DirectionRight -> {
                                searchOverlayIndex = rows[(position - 1).coerceAtLeast(0)]
                                performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                            }
                            Key.DirectionDown, Key.DirectionLeft -> {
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
                            Key.DirectionUp, Key.DirectionRight -> { navigateUp(); true }
                            Key.DirectionDown, Key.DirectionLeft -> { navigateDown(); true }
                            Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                                val focusedNode = selectedFocusKey?.let(focusIndexByKey::get)?.let(focusOrder::getOrNull)
                                if (focusedNode?.task != null) {
                                    // Task focused — use double-click detection
                                    val now = System.currentTimeMillis()
                                    if (now - lastEncoderClickTimeMs < DOUBLE_CLICK_WINDOW_MS) {
                                        // Double-click: open context menu
                                        pendingClickJob?.cancel()
                                        pendingClickJob = null
                                        lastEncoderClickTimeMs = 0L
                                        contextMenuTask = focusedNode.task
                                        contextMenuSelectedIndex = 0
                                        performAppHaptic(view, context, AppHapticPattern.CONFIRM)
                                    } else {
                                        // First click: delay to allow double-click window
                                        lastEncoderClickTimeMs = now
                                        pendingClickJob?.cancel()
                                        pendingClickJob = clickScope.launch {
                                            delay(DOUBLE_CLICK_WINDOW_MS)
                                            selectCurrent()
                                            lastEncoderClickTimeMs = 0L
                                        }
                                    }
                                } else {
                                    // Non-task node (voice, search, settings, folder header) — instant click
                                    selectCurrent()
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
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // The left group is weighted so it is measured last: the right group (buttons and
                // view switcher) always gets the width it needs, and the clock gives way first.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    if (!isAmbientMode && voiceState is VoiceInputState.Idle && dayOrganizerState is DayOrganizerState.Idle) {
                        VoiceShortcutButton(
                            isFocused = !isViewSwitcherFocused && selectedFocusKey == VoiceButtonKey,
                            onClick = {
                                wakeUp()
                                isViewSwitcherFocused = false
                                selectedFocusKey = VoiceButtonKey
                                startVoiceWithPermission()
                            }
                        )
                    }
                    ClockHeader(
                        isAmbientMode = isAmbientMode,
                        // Portrait (600 dp wide) has no room for the full date and sync text.
                        compact = configuration.screenWidthDp < 720,
                        isOnline = isOnline,
                        lastSyncTime = lastSyncTime,
                        lastSyncSuccess = lastSyncSuccess,
                        onSyncClick = onRefresh
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (isSyncing && !isAmbientMode) SyncIndicator()
                    if (error != null && !isAmbientMode) ErrorBadge(error = error, onDismiss = onDismissError)
                    if (!isAmbientMode) {
                        // Search sits between the voice and settings stops, matching the
                        // encoder order: voice, search, settings, then the first folder.
                        SearchShortcutButton(
                            isFocused = !isViewSwitcherFocused && selectedFocusKey == SearchButtonKey,
                            onClick = {
                                wakeUp()
                                isViewSwitcherFocused = false
                                selectedFocusKey = SearchButtonKey
                                showSearchOverlay = true
                                searchOverlayIndex = 0
                            }
                        )
                        SettingsShortcutButton(
                            isFocused = !isViewSwitcherFocused && selectedFocusKey == SettingsButtonKey,
                            onClick = {
                                wakeUp()
                                isViewSwitcherFocused = false
                                selectedFocusKey = SettingsButtonKey
                                showSettings = true
                            }
                        )
                    }
                    ViewSwitcherPill(
                        options = viewSwitcherOptions,
                        selectedKey = selectedViewKey,
                        onSelect = { key ->
                            isViewSwitcherFocused = true
                            if (key == "calendar") onSwitchToCalendar()
                        },
                        isAmbientMode = isAmbientMode,
                        modifier = Modifier.wallFocusGlow(
                            focused = isViewSwitcherFocused && !isAmbientMode,
                            cornerRadius = ViewSwitcherGlowRadius
                        )
                    )
                }
            }

            // Focus breadcrumb, in the gap between the header and the list. The line is always
            // laid out (at least the usual gap tall), so it fades in and out without moving anything.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = dims.headerContentGap),
                contentAlignment = Alignment.Center
            ) {
                val crumb = lastBreadcrumb
                Text(
                    text = if (crumb == null) AnnotatedString("") else buildAnnotatedString {
                        withStyle(SpanStyle(color = colors.accentPrimary)) {
                            append(crumb.first)
                        }
                        append(" \u203A ")
                        append(crumb.second)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer { alpha = breadcrumbVisible.value }
                )
            }

            when {
                isLoading -> LoadingState(onRefresh = onRefresh, onStartVoice = startVoiceWithPermission)
                ambient.tier == AmbientTier.QUIET -> QuietModeContent(tasks = quietTasks)
                taskLists.isEmpty() -> EmptyState(isAmbientMode = isAmbientMode, onRefresh = onRefresh, onStartVoice = startVoiceWithPermission)
                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(bottom = dims.bottomContentPadding),
                        verticalArrangement = Arrangement.spacedBy(dims.folderSpacing),
                        modifier = Modifier
                            .fillMaxSize()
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
                            FolderSection(
                                model = model,
                                isExpanded = model.taskList.id == expandedFolderId,
                                selectedFocusKey = if (selectedFolderId == model.taskList.id) selectedFocusKey else null,
                                isAmbientMode = isAmbientMode,
                                scheduledTaskIds = scheduledTaskIds,
                                scheduledTaskTimes = scheduledTaskTimes,
                                today = today,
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
                groundingEnabled = groundingEnabled,
                onGroundingToggle = onGroundingToggle,
                energyProfile = energyProfile,
                onEnergyProfileChange = onEnergyProfileChange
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
            hasActiveSearch = searchQuery != null,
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

        // Active filter indicator
        if (isSearchActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
            ) {
                val filterLabel = buildString {
                    append("\uD83D\uDD0D ")
                    if (searchQuery != null) append("\"$searchQuery\" ")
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
                Text(
                    text = filterLabel.trim(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                    modifier = Modifier
                        .background(
                            colors.surfaceElevated.copy(alpha = 0.9f),
                            MaterialTheme.shapes.medium
                        )
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }

        // Voice overlay — renders when voice state is not Idle
        TaskWallVoiceOverlay(
            voiceState = voiceState,
            voicePreviewFocus = voicePreviewFocus,
            voiceErrorFocus = voiceErrorFocus,
            onStopVoice = onStopVoice,
            onConfirmVoice = onConfirmVoice,
            onCancelVoice = onCancelVoice,
            onRetryVoice = onRetryVoice,
            onDismissVoiceError = onDismissVoiceError
        )

        // Day organizer overlay (when unified voice routes to day planning)
        DayOrganizerOverlay(
            state = dayOrganizerState,
            onAccept = onAcceptDayPlan,
            onAdjust = onAdjustDayPlan,
            onCancel = onCancelDayOrganizer,
            onRetry = onRetryDayOrganizer,
            onRetryFailed = onRetryFailedDayPlanBlocks,
            onSetPendingRemove = onSetPendingRemoveBlock,
            onConfirmRemoveBlock = onConfirmRemoveBlock,
            taskNameById = taskNameById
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
            // Transient message toast
            AnimatedVisibility(
                visible = transientMessage != null,
                enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 2 },
                exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { it / 2 }
            ) {
                transientMessage?.let { message ->
                    // The gap lives inside the animated content so it leaves with the toast.
                    Box(modifier = Modifier.padding(bottom = ToastStackGap)) {
                        Box(
                            modifier = Modifier
                                .background(
                                    colors.surfaceCard.copy(alpha = 0.95f),
                                    MaterialTheme.shapes.medium
                                )
                                .padding(horizontal = 20.dp, vertical = 12.dp)
                        ) {
                            Text(
                                message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Plan undo toast — above the task undo toast
            UndoToast(
                visible = planUndoState != null,
                overrideMessage = planUndoState?.let { "Added ${it.eventCount} events to calendar" },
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
