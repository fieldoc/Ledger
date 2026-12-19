package com.example.todowallapp.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.capture.dayPlanDraftHeading
import com.example.todowallapp.capture.dayPlanStartLabel
import com.example.todowallapp.capture.dayPlanTargetDate
import com.example.todowallapp.capture.purchaseDraftTitle
import com.example.todowallapp.capture.purchaseQuantityNote
import com.example.todowallapp.capture.visibleNewListOffer
import com.example.todowallapp.capture.visiblePurchase
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.ui.components.DayOrganizerOverlay
import com.example.todowallapp.ui.components.EventActionMenu
import com.example.todowallapp.ui.components.SettingsPanel
import com.example.todowallapp.ui.components.TaskPickerOverlay
import com.example.todowallapp.ui.components.WaveformVisualizer
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.data.model.ThemeMode
import com.example.todowallapp.voice.VoiceInputState
import kotlinx.coroutines.delay

/**
 * Everything [CalendarScreen] draws on top of the calendar, in z-order: task picker, event action
 * menu, settings panel, day organizer and the voice overlay. It is a stateless slice of the screen:
 * the screen owns every value and passes callbacks that change it, so nothing is remembered here
 * apart from the voice hint timer. Call it from inside the screen's root `Box`.
 */
@Composable
internal fun CalendarOverlayLayer(
    // Task picker
    showTaskPicker: Boolean,
    pendingTasksByList: List<Pair<String, List<Task>>>,
    taskPickerFocusIndex: Int,
    taskPickerExpandedList: Int,
    onTaskPickerFocusIndex: (Int) -> Unit,
    onTaskPickerExpandList: (Int) -> Unit,
    onTaskPickerSelect: (Task) -> Unit,
    onTaskPickerDismiss: () -> Unit,
    // Event action menu (shown only while [showEventAction] is true and a target is set)
    showEventAction: Boolean,
    eventActionTarget: CalendarEvent?,
    eventActionFocus: Int,
    onEventActionFocus: (Int) -> Unit,
    onEventActionComplete: () -> Unit,
    onEventActionReschedule: () -> Unit,
    onEventActionRemove: () -> Unit,
    onEventActionDismiss: () -> Unit,
    // Settings panel
    showSettings: Boolean,
    themeMode: ThemeMode,
    lightStartHour: Int,
    lightEndHour: Int,
    sleepStartHour: Int,
    sleepEndHour: Int,
    syncIntervalMinutes: Int,
    onThemeSettingsChange: (ThemeMode, Int, Int) -> Unit,
    onSleepScheduleChange: (Int, Int) -> Unit,
    onSyncIntervalChange: (Int) -> Unit,
    claudeKeyPresent: Boolean,
    isValidatingClaudeKey: Boolean,
    claudeKeyError: String?,
    onSaveClaudeKey: (String) -> Unit,
    onClearClaudeKey: () -> Unit,
    weatherLocation: String,
    weatherApiKeyPresent: Boolean,
    onSaveWeatherLocation: (String) -> Unit,
    onSaveWeatherApiKey: (String) -> Unit,
    onClearWeatherApiKey: () -> Unit,
    onSearchCities: suspend (String) -> List<String>,
    onSwitchMode: () -> Unit,
    onSignOut: () -> Unit,
    onDismissSettings: () -> Unit,
    onPlanDay: () -> Unit,
    hasCalendarScope: Boolean,
    energyProfile: EnergyProfile,
    onEnergyProfileChange: (EnergyProfile) -> Unit,
    // Day organizer
    dayOrganizerState: DayOrganizerState,
    onAcceptDayPlan: () -> Unit,
    onAdjustDayPlan: () -> Unit,
    onAnswerDayPlanQuestion: () -> Unit,
    onPlanDayWithoutAnswer: () -> Unit,
    onCancelDayOrganizer: () -> Unit,
    onRetryDayOrganizer: () -> Unit,
    onPlanAnywayDayOrganizer: () -> Unit,
    onRetryFailedDayPlanBlocks: (List<PlanBlock>) -> Unit,
    onSetPendingRemoveBlock: (Int?) -> Unit,
    onConfirmRemoveBlock: (Int) -> Unit,
    taskNameById: Map<String, String>,
    plannerNotice: String?,
    // Unified voice
    voiceState: VoiceInputState,
    voiceAmplitude: StateFlow<Float>,
    voicePreviewFocus: Int,
    calendars: List<GoogleCalendar> = emptyList(),
    selectedCalendarId: String? = null,
    onSelectCalendar: (String) -> Unit = {},
    voiceErrorFocus: Int,
    onStopVoice: () -> Unit,
    onConfirmVoice: (targetListId: String?) -> Unit,
    onCancelVoice: () -> Unit,
    onRetryVoice: () -> Unit,
    onDismissVoiceError: () -> Unit,
    onToggleVoiceNewList: () -> Unit,
    voiceDraftScrollState: ScrollState,
    onToggleVoicePurchase: () -> Unit = {},
    voiceDefaultListName: String? = null,
    onSaveAndPlanVoice: () -> Unit = {}
) {
    val overlayColors = LocalWallColors.current
    TaskPickerOverlay(
        visible = showTaskPicker,
        tasksByList = pendingTasksByList,
        focusedIndex = taskPickerFocusIndex,
        expandedListIndex = taskPickerExpandedList,
        onFocusIndex = onTaskPickerFocusIndex,
        onExpandList = onTaskPickerExpandList,
        onSelectTask = onTaskPickerSelect,
        onDismiss = onTaskPickerDismiss
    )

    val actionTarget = eventActionTarget
    if (showEventAction && actionTarget != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(overlayColors.scrim)
                .clickable(onClick = onEventActionDismiss),
            contentAlignment = Alignment.Center
        ) {
            EventActionMenu(
                event = actionTarget,
                focusedAction = eventActionFocus,
                onFocusAction = onEventActionFocus,
                onCompleteTask = onEventActionComplete,
                onReschedule = onEventActionReschedule,
                onRemoveEvent = onEventActionRemove,
                onDismiss = onEventActionDismiss,
                modifier = Modifier.clickable(enabled = false, onClick = {})
            )
        }
    }

    // Settings overlay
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
            onDismiss = onDismissSettings,
            onPlanDay = onPlanDay,
            hasCalendarScope = hasCalendarScope,
            energyProfile = energyProfile,
            onEnergyProfileChange = onEnergyProfileChange,
            calendars = calendars,
            selectedCalendarId = selectedCalendarId,
            onSelectCalendar = onSelectCalendar
        )
    }

    // Day Organizer Overlay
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

    CalendarVoiceOverlay(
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
        draftScrollState = voiceDraftScrollState,
        calendarAvailable = hasCalendarScope,
        onSaveAndPlan = onSaveAndPlanVoice
    )
}

/** Dimmed full-screen overlay for the task-voice flow: listening, processing, preview and error. */
@Composable
private fun CalendarVoiceOverlay(
    voiceState: VoiceInputState,
    voiceAmplitude: StateFlow<Float>,
    voicePreviewFocus: Int,
    voiceErrorFocus: Int,
    onStopVoice: () -> Unit,
    onConfirmVoice: (targetListId: String?) -> Unit,
    onCancelVoice: () -> Unit,
    onRetryVoice: () -> Unit,
    onDismissVoiceError: () -> Unit,
    onToggleNewList: () -> Unit,
    onTogglePurchase: () -> Unit,
    defaultListName: String?,
    draftScrollState: ScrollState,
    calendarAvailable: Boolean,
    onSaveAndPlan: () -> Unit
) {
    val colors = LocalWallColors.current
    // Task voice overlay (when unified voice routes to task action)
    AnimatedVisibility(
        visible = voiceState !is VoiceInputState.Idle,
        enter = fadeIn(animationSpec = tween(200)),
        exit = fadeOut(animationSpec = tween(300))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.scrim)
                .then(
                    if (voiceState is VoiceInputState.Listening) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onStopVoice() }
                    } else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            when (val state = voiceState) {
                is VoiceInputState.Listening -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val amplitude = voiceAmplitude.collectAsStateWithLifecycle()
                        WaveformVisualizer(
                            amplitudeLevel = { amplitude.value },
                            isActive = true,
                            modifier = Modifier.size(200.dp),
                            color = colors.onScrim
                        )
                        Spacer(Modifier.height(Spacing.s))
                        // Drawn straight on the scrim, so both lines use the scrim's own text colours.
                        Text(
                            text = "Listening",
                            color = colors.onScrim,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(Spacing.xs))
                        var showHint by remember { mutableStateOf(true) }
                        LaunchedEffect(Unit) {
                            delay(5_000)
                            showHint = false
                        }
                        AnimatedVisibility(
                            visible = showHint,
                            exit = fadeOut(tween(800))
                        ) {
                            Text(
                                text = "Add a task, or say \u201Cplan my day\u201D to schedule",
                                color = colors.onScrimMuted,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                is VoiceInputState.Processing -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = colors.onScrimMuted,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(Spacing.l))
                        Text(
                            "Processing...",
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onScrim
                        )
                    }
                }
                is VoiceInputState.Preview -> {
                    val response = state.response
                    // The day the planner will plan, read from the words the same way it will be.
                    val today = java.time.LocalDate.now()
                    val planDay = dayPlanTargetDate(response.rawTranscript, today)
                    val intentLabel = when (response.intent) {
                        VoiceIntent.ADD -> if (response.tasks.size > 1) "Draft tasks" else "Draft task"
                        VoiceIntent.COMPLETE -> "Complete task"
                        VoiceIntent.DELETE -> "Delete task"
                        VoiceIntent.RESCHEDULE -> "Reschedule task"
                        VoiceIntent.QUERY -> "Tasks found"
                        VoiceIntent.AMEND -> "Amended task"
                        VoiceIntent.DAY_PLAN -> dayPlanDraftHeading(planDay, today)
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(0.7f).padding(Spacing.xxl),
                        colors = CardDefaults.cardColors(containerColor = colors.surfaceElevated),
                        border = BorderStroke(1.dp, colors.borderColor),
                        shape = MaterialTheme.shapes.extraLarge
                    ) {
                        Column(modifier = Modifier.padding(Spacing.xl)) {
                            Text(
                                intentLabel,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(Spacing.m))
                            // The task list scrolls so Confirm and Cancel stay on screen.
                            Column(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .verticalScroll(draftScrollState)
                            ) {
                                response.tasks.forEach { task ->
                                    Text(
                                        task.purchaseDraftTitle(),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.textPrimary
                                    )
                                    task.purchaseQuantityNote()?.let { note ->
                                        Text(
                                            note,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textSecondary
                                        )
                                    }
                                }
                                if (response.clarification != null) {
                                    Spacer(modifier = Modifier.height(Spacing.s))
                                    Text(
                                        response.clarification,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                            response.visibleNewListOffer()?.let { offer ->
                                Spacer(modifier = Modifier.height(Spacing.l))
                                VoiceNewListRow(
                                    offer = offer,
                                    focused = voicePreviewFocus == VOICE_FOCUS_NEW_LIST,
                                    onToggle = onToggleNewList
                                )
                            }
                            response.visiblePurchase()?.let { purchase ->
                                Spacer(modifier = Modifier.height(Spacing.l))
                                VoicePurchaseRow(
                                    purchase = purchase,
                                    defaultListName = defaultListName,
                                    focused = voicePreviewFocus == VOICE_FOCUS_PURCHASE,
                                    onToggle = onTogglePurchase
                                )
                            }
                            if (showsSaveAndPlanRow(response, calendarAvailable)) {
                                Spacer(modifier = Modifier.height(Spacing.l))
                                VoiceSaveAndPlanRow(
                                    focused = voicePreviewFocus == VOICE_FOCUS_SAVE_AND_PLAN,
                                    onClick = onSaveAndPlan
                                )
                            }
                            Spacer(modifier = Modifier.height(Spacing.xl))
                            VoicePreviewActions(
                                confirmLabel = if (response.intent == VoiceIntent.DAY_PLAN) dayPlanStartLabel(planDay, today) else "Confirm",
                                focus = voicePreviewFocus,
                                onConfirm = { onConfirmVoice(null) },
                                onCancel = onCancelVoice
                            )
                        }
                    }
                }
                is VoiceInputState.Error -> {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth(0.7f)
                            .padding(Spacing.xxl),
                        colors = CardDefaults.cardColors(containerColor = colors.surfaceElevated),
                        border = BorderStroke(1.dp, colors.borderColor),
                        shape = MaterialTheme.shapes.extraLarge
                    ) {
                        Column(modifier = Modifier.padding(Spacing.xl)) {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary
                            )
                            if (state.canRetry) {
                                Spacer(modifier = Modifier.height(Spacing.l))
                                // Retry row
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { onRetryVoice() },
                                    color = if (voiceErrorFocus == 0) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent,
                                    border = BorderStroke(1.dp, if (voiceErrorFocus == 0) colors.accentPrimary else Color.Transparent),
                                    shape = MaterialTheme.shapes.medium
                                ) {
                                    Text(
                                        text = "Retry",
                                        modifier = Modifier
                                            .heightIn(min = 24.dp)
                                            .padding(Spacing.m),
                                        color = colors.textPrimary,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.height(Spacing.xs))
                                // Dismiss row
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { onDismissVoiceError() },
                                    color = if (voiceErrorFocus == 1) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent,
                                    border = BorderStroke(1.dp, if (voiceErrorFocus == 1) colors.accentPrimary else Color.Transparent),
                                    shape = MaterialTheme.shapes.medium
                                ) {
                                    Text(
                                        text = "Dismiss",
                                        modifier = Modifier
                                            .heightIn(min = 24.dp)
                                            .padding(Spacing.m),
                                        color = if (voiceErrorFocus == 1) colors.textPrimary else colors.textSecondary,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.height(Spacing.l))
                                Button(
                                    onClick = onDismissVoiceError,
                                    shape = MaterialTheme.shapes.medium
                                ) { Text("Dismiss") }
                            }
                        }
                    }
                }
                is VoiceInputState.Idle -> {} // Not shown (AnimatedVisibility handles this)
            }
        }
    }
}
