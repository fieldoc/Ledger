package com.example.todowallapp.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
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
 * Completing a task offers Undo in the snackbar for as long as the ViewModel keeps the undo open (5 s);
 * info messages show there too. Picking a tab, or Back, closes an open list page.
 * [settingsContent] draws the Settings tab and is given the modifier to apply.
 */
@Composable
fun PhoneRoot(
    uiState: PhoneCaptureUiState,
    isOnline: Boolean,
    onTaskToggle: (Task) -> Unit,
    onDeleteTask: (Task) -> Unit,
    onUndoCompletion: () -> Unit,
    onRetryPendingCapture: (String) -> Unit,
    onRemovePendingCapture: (String) -> Unit,
    onCameraClick: () -> Unit,
    onVoiceClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onSaveCaptureForRetry: () -> Unit,
    onDismissMessage: () -> Unit,
    settingsContent: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    var tab by rememberSaveable { mutableStateOf(PhoneTab.TODAY) }
    var openListId by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val currentUndo by rememberUpdatedState(onUndoCompletion)
    val currentDismissMessage by rememberUpdatedState(onDismissMessage)

    // Undo lives exactly as long as uiState.undoTask: when the ViewModel's timer clears it,
    // this effect restarts and cancelling showSnackbar takes the snackbar down.
    val undoTask = uiState.undoTask
    LaunchedEffect(undoTask) {
        if (undoTask != null) {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = "Task completed",
                actionLabel = "Undo",
                duration = SnackbarDuration.Indefinite,
            )
            if (result == SnackbarResult.ActionPerformed) currentUndo()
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

    val scheme = MaterialTheme.colorScheme
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(containerColor = scheme.surfaceContainer, tonalElevation = 0.dp) {
                PhoneTab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = {
                            tab = t
                            openListId = null
                        },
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
        },
    ) { pad ->
        CompositionLocalProvider(LocalSnackbar provides snackbar) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(pad),
            ) {
                val openList = openListId?.let { id -> uiState.taskLists.firstOrNull { it.taskList.id == id } }
                BackHandler(enabled = tab == PhoneTab.LISTS && openList != null) { openListId = null }
                when (tab) {
                    PhoneTab.TODAY -> PhoneTodayScreen(
                        uiState = uiState,
                        isOnline = isOnline,
                        onTaskToggle = onTaskToggle,
                        onDeleteTask = onDeleteTask,
                        onRetryPendingCapture = onRetryPendingCapture,
                        onRemovePendingCapture = onRemovePendingCapture,
                        onCameraClick = onCameraClick,
                        onVoiceClick = onVoiceClick,
                        onRefreshClick = onRefreshClick,
                        onSaveCaptureForRetry = onSaveCaptureForRetry,
                        onDismissMessage = onDismissMessage,
                    )

                    PhoneTab.LISTS -> PhoneListsScreen(
                        taskLists = uiState.taskLists,
                        openList = openList,
                        onOpenList = { id -> openListId = id },
                        onCloseList = { openListId = null },
                        onTaskToggle = onTaskToggle,
                        onDeleteTask = onDeleteTask,
                    )

                    PhoneTab.SETTINGS -> settingsContent(Modifier.fillMaxSize())
                }
            }
        }
    }
}
