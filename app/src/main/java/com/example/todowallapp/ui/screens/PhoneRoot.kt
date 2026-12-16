package com.example.todowallapp.ui.screens

import com.example.todowallapp.ui.components.PhoneTaskEdits

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.ui.components.LocalSnackbar
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.viewmodel.PhoneCaptureUiState
import kotlinx.coroutines.launch

private enum class PhoneTab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.Filled.Today),
    LISTS("Lists", Icons.Filled.Checklist),
    SETTINGS("Settings", Icons.Filled.Settings),
}

/** The widest a tab's content gets, so rows stay readable in landscape and on tablets. */
private val PhoneContentMaxWidth = 640.dp

/** Space under the last row of a tab, so it clears the snackbar. */
internal val PhoneBottomClearance = Spacing.xxl * 2 + Spacing.l

/** The screen's side margin, for anything that is not a grouped row (those carry their own). */
@Composable
internal fun PhoneGutter(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter)) { content() }
}

/** "1 task", "3 tasks". */
internal fun countLabel(count: Int, one: String, many: String): String =
    if (count == 1) "1 $one" else "$count $many"

/**
 * Phone mode's frame: three tabs (Today, Lists, Settings) under one snackbar host.
 *
 * Completing a task offers Undo in the snackbar for as long as the ViewModel keeps the undo open (5 s),
 * and so does accepting a day plan (8 s);
 * info messages show there too, and an error shows there on the Lists and Settings tabs (on Today it is a card).
 *
 * Each tab keeps its state while the app is open: an opened list stays open and every tab keeps its
 * scroll position when the user moves to another tab and back. Tapping the Lists tab while it is
 * already showing returns to the lists overview. Back closes an open list first, then goes from Lists
 * or Settings to Today, and from Today leaves the app as usual.
 *
 * In landscape the tabs sit in a rail at the side instead of the bottom bar, and on any screen the
 * content is capped at [PhoneContentMaxWidth] and centred.
 * [settingsContent] draws the Settings tab and is given the modifier to apply.
 */
@Composable
fun PhoneRoot(
    uiState: PhoneCaptureUiState,
    isOnline: Boolean,
    onTaskToggle: (Task) -> Unit,
    onDeleteTask: (Task) -> Unit,
    taskEdits: PhoneTaskEdits = PhoneTaskEdits.None,
    onUndoCompletion: () -> Unit,
    onUndoDayPlan: () -> Unit,
    onRetryPendingCapture: (String) -> Unit,
    onRemovePendingCapture: (String) -> Unit,
    onCameraClick: () -> Unit,
    onVoiceClick: () -> Unit,
    onPlanDayClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onSaveCaptureForRetry: () -> Unit,
    onDismissMessage: () -> Unit,
    settingsContent: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    onSetPurchaseOrdered: (Task, Boolean) -> Unit = { _, _ -> },
    onUpdatePurchaseDetails: (Task, PurchaseInfo) -> Unit = { _, _ -> },
    onSetPurchasesBought: (List<Task>, Boolean) -> Unit = { _, _ -> },
) {
    var tab by rememberSaveable { mutableStateOf(PhoneTab.TODAY) }
    var openListId by rememberSaveable { mutableStateOf<String?>(null) }
    // The store trip lives inside the Purchases page: no tab of its own, and leaving it forgets what was ticked.
    var trip by rememberSaveable(stateSaver = TripSession.Saver) { mutableStateOf(TripSession()) }
    val tabStates = rememberSaveableStateHolder()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val selectTab: (PhoneTab) -> Unit = { t ->
        // Tapping Lists again goes back to the overview; switching tabs keeps the open list.
        if (t == tab && t == PhoneTab.LISTS) {
            openListId = null
            trip = TripSession()
        }
        tab = t
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val currentUndo by rememberUpdatedState(onUndoCompletion)
    val currentDismissMessage by rememberUpdatedState(onDismissMessage)

    // How many day-plan snackbars (Undo, Try again) are showing or about to. The plan's Undo is the
    // only way to take back what it wrote to the calendar, so nothing else may dismiss it: a
    // completed task's Undo waits its turn behind it instead (a ticked task can be unticked).
    val planSnackbars = remember { intArrayOf(0) }

    // Undo lives exactly as long as uiState.undoTask: when the ViewModel's timer clears it,
    // this effect restarts and cancelling showSnackbar takes the snackbar down.
    val undoTask = uiState.undoTask
    LaunchedEffect(undoTask) {
        if (undoTask != null) {
            if (planSnackbars[0] == 0) snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                // A completion, a delete or a spoken move; the ViewModel names which.
                message = uiState.undoLabel ?: "Task completed",
                actionLabel = "Undo",
                duration = SnackbarDuration.Indefinite,
            )
            if (result == SnackbarResult.ActionPerformed) currentUndo()
        }
    }

    // An accepted day plan offers Undo for as long as the ViewModel keeps it open (8 s).
    // Undo deletes the events the plan wrote.
    val currentUndoPlan by rememberUpdatedState(onUndoDayPlan)
    val planUndoCount = uiState.planUndoCount
    LaunchedEffect(planUndoCount) {
        if (planUndoCount != null) {
            snackbar.currentSnackbarData?.dismiss()
            planSnackbars[0]++
            try {
                val result = snackbar.showSnackbar(
                    message = "Added ${countLabel(planUndoCount, "block", "blocks")} to your calendar",
                    actionLabel = "Undo",
                    duration = SnackbarDuration.Indefinite,
                )
                if (result == SnackbarResult.ActionPerformed) currentUndoPlan()
            } finally {
                planSnackbars[0]--
            }
        }
    }

    // An undo that left some events on the calendar says so, with one Try again for those.
    val planUndoRetryMessage = uiState.planUndoRetryMessage
    LaunchedEffect(planUndoRetryMessage) {
        if (planUndoRetryMessage != null) {
            snackbar.currentSnackbarData?.dismiss()
            planSnackbars[0]++
            try {
                val result = snackbar.showSnackbar(
                    message = planUndoRetryMessage,
                    actionLabel = "Try again",
                    duration = SnackbarDuration.Indefinite,
                )
                if (result == SnackbarResult.ActionPerformed) currentUndoPlan()
            } finally {
                planSnackbars[0]--
            }
        }
    }

    // Info messages ("Claude key saved", "Added 3 tasks…") show once, then clear from the state.
    // The snackbar runs in the screen's scope so clearing the message does not cancel it.
    val infoMessage = uiState.infoMessage
    LaunchedEffect(infoMessage) {
        if (infoMessage != null) {
            scope.launch { snackbar.showSnackbar(infoMessage) }
            currentDismissMessage()
        }
    }

    // An error (a failed delete, a scan that would not read) is a card on Today. On the other tabs
    // there is no card, so it shows as a snackbar there, where he is looking when it happens.
    val error = uiState.error
    val currentTab by rememberUpdatedState(tab)
    LaunchedEffect(error) {
        if (error != null && currentTab != PhoneTab.TODAY) {
            scope.launch { snackbar.showSnackbar(error) }
        }
    }

    val scheme = MaterialTheme.colorScheme
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!landscape) {
                Column {
                    // A hairline so the bar separates from the white cards in light theme.
                    HorizontalDivider(color = scheme.outlineVariant)
                    NavigationBar(containerColor = scheme.surfaceContainer, tonalElevation = 0.dp) {
                        PhoneTab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t,
                                onClick = { selectTab(t) },
                                icon = { Icon(t.icon, contentDescription = null) },
                                label = { Text(t.label, style = MaterialTheme.typography.labelMedium) },
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = scheme.secondaryContainer,
                                    selectedIconColor = scheme.onSecondaryContainer,
                                    selectedTextColor = scheme.onSurface,
                                    unselectedIconColor = scheme.onSurfaceVariant,
                                    unselectedTextColor = scheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { pad ->
        CompositionLocalProvider(LocalSnackbar provides snackbar) {
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(pad),
            ) {
                if (landscape) {
                    // The Scaffold's padding already clears the system bars, so the rail adds no insets of its own.
                    NavigationRail(containerColor = scheme.surfaceContainer, windowInsets = WindowInsets(0)) {
                        PhoneTab.entries.forEach { t ->
                            NavigationRailItem(
                                selected = tab == t,
                                onClick = { selectTab(t) },
                                icon = { Icon(t.icon, contentDescription = null) },
                                label = { Text(t.label, style = MaterialTheme.typography.labelMedium) },
                                colors = NavigationRailItemDefaults.colors(
                                    indicatorColor = scheme.secondaryContainer,
                                    selectedIconColor = scheme.onSecondaryContainer,
                                    selectedTextColor = scheme.onSurface,
                                    unselectedIconColor = scheme.onSurfaceVariant,
                                    unselectedTextColor = scheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                    VerticalDivider(color = scheme.outlineVariant)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(
                        Modifier
                            .widthIn(max = PhoneContentMaxWidth)
                            .fillMaxSize(),
                    ) {
                        val openList = openListId?.let { id -> uiState.taskLists.firstOrNull { it.taskList.id == id } }
                        BackHandler(enabled = tab == PhoneTab.LISTS && openList != null) { openListId = null }
                        BackHandler(enabled = tab != PhoneTab.TODAY && !(tab == PhoneTab.LISTS && openList != null)) {
                            tab = PhoneTab.TODAY
                        }
                        // Declared last, so it goes first: Back from a trip returns to the Purchases page.
                        BackHandler(enabled = tab == PhoneTab.LISTS && trip.open) { trip = TripSession() }
                        // One saved-state slot per tab, so scroll positions and open sections survive a tab switch.
                        tabStates.SaveableStateProvider(tab.name) {
                            when (tab) {
                                PhoneTab.TODAY -> PhoneTodayScreen(
                                    uiState = uiState,
                                    isOnline = isOnline,
                                    onTaskToggle = onTaskToggle,
                                    onDeleteTask = onDeleteTask,
                                    taskEdits = taskEdits,
                                    onRetryPendingCapture = onRetryPendingCapture,
                                    onRemovePendingCapture = onRemovePendingCapture,
                                    onCameraClick = onCameraClick,
                                    onVoiceClick = onVoiceClick,
                                    onPlanDayClick = onPlanDayClick,
                                    onRefreshClick = onRefreshClick,
                                    onSaveCaptureForRetry = onSaveCaptureForRetry,
                                    onDismissMessage = onDismissMessage,
                                )

                                PhoneTab.LISTS -> PhoneListsScreen(
                                    taskLists = uiState.taskLists,
                                    openList = openList,
                                    onOpenList = { id ->
                                        openListId = id
                                        trip = TripSession()
                                    },
                                    onCloseList = {
                                        openListId = null
                                        trip = TripSession()
                                    },
                                    onTaskToggle = onTaskToggle,
                                    onDeleteTask = onDeleteTask,
                                    taskEdits = taskEdits,
                                    onSetPurchaseOrdered = onSetPurchaseOrdered,
                                    onUpdatePurchaseDetails = onUpdatePurchaseDetails,
                                    trip = trip,
                                    onTripChange = { trip = it },
                                    queuedTickCount = uiState.queuedTickCount,
                                    purchasesCachedAtMillis = uiState.purchasesCachedAtMillis,
                                    isOnline = isOnline,
                                    onSetPurchasesBought = onSetPurchasesBought,
                                )

                                PhoneTab.SETTINGS -> settingsContent(Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
    }
}
