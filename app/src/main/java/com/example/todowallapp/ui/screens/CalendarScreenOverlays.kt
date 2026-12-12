package com.example.todowallapp.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.capture.repository.VoiceIntent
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
    geminiKeyPresent: Boolean,
    isValidatingGeminiKey: Boolean,
    geminiKeyError: String?,
    onSaveGeminiKey: (String) -> Unit,
    onClearGeminiKey: () -> Unit,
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
    onCancelDayOrganizer: () -> Unit,
    onRetryDayOrganizer: () -> Unit,
    onRetryFailedDayPlanBlocks: (List<PlanBlock>) -> Unit,
    onSetPendingRemoveBlock: (Int?) -> Unit,
    onConfirmRemoveBlock: (Int) -> Unit,
    taskNameById: Map<String, String>,
    // Unified voice
    voiceState: VoiceInputState,
    voiceErrorFocus: Int,
    onStopVoice: () -> Unit,
    onConfirmVoice: (targetListId: String?) -> Unit,
    onCancelVoice: () -> Unit,
    onRetryVoice: () -> Unit,
    onDismissVoiceError: () -> Unit
) {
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
                .background(Color.Black.copy(alpha = 0.24f))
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
            geminiKeyPresent = geminiKeyPresent,
            isValidatingGeminiKey = isValidatingGeminiKey,
            geminiKeyError = geminiKeyError,
            onSaveGeminiKey = onSaveGeminiKey,
            onClearGeminiKey = onClearGeminiKey,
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
            onEnergyProfileChange = onEnergyProfileChange
        )
    }

    // Day Organizer Overlay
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

    CalendarVoiceOverlay(
        voiceState = voiceState,
        voiceErrorFocus = voiceErrorFocus,
        onStopVoice = onStopVoice,
        onConfirmVoice = onConfirmVoice,
        onCancelVoice = onCancelVoice,
        onRetryVoice = onRetryVoice,
        onDismissVoiceError = onDismissVoiceError
    )
}

/** Dimmed full-screen overlay for the task-voice flow: listening, processing, preview and error. */
@Composable
private fun CalendarVoiceOverlay(
    voiceState: VoiceInputState,
    voiceErrorFocus: Int,
    onStopVoice: () -> Unit,
    onConfirmVoice: (targetListId: String?) -> Unit,
    onCancelVoice: () -> Unit,
    onRetryVoice: () -> Unit,
    onDismissVoiceError: () -> Unit
) {
    // Task voice overlay (when unified voice routes to task action)
    AnimatedVisibility(
        visible = voiceState !is VoiceInputState.Idle,
        enter = fadeIn(animationSpec = tween(200)),
        exit = fadeOut(animationSpec = tween(300))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.75f))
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
                        WaveformVisualizer(
                            amplitudeLevel = state.amplitudeLevel,
                            isActive = true,
                            modifier = Modifier.size(200.dp)
                        )
                        Spacer(Modifier.height(16.dp))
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
                                text = "add a task, or say \u201Cplan my day\u201D to schedule",
                                color = LocalWallColors.current.textMuted.copy(alpha = 0.45f),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                is VoiceInputState.Processing -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = LocalWallColors.current.accentPrimary,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text("Processing...", color = LocalWallColors.current.textSecondary)
                    }
                }
                is VoiceInputState.Preview -> {
                    val response = state.response
                    val intentLabel = when (response.intent) {
                        VoiceIntent.ADD -> if (response.tasks.size > 1) "Draft Tasks" else "Draft Task"
                        VoiceIntent.COMPLETE -> "Complete Task"
                        VoiceIntent.DELETE -> "Delete Task"
                        VoiceIntent.RESCHEDULE -> "Reschedule Task"
                        VoiceIntent.QUERY -> "Tasks Found"
                        VoiceIntent.AMEND -> "Amended Task"
                        VoiceIntent.DAY_PLAN -> "Plan Day"
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(0.7f).padding(32.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = LocalWallColors.current.surfaceCard
                        ),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(modifier = Modifier.padding(24.dp)) {
                            Text(
                                intentLabel,
                                style = MaterialTheme.typography.titleMedium,
                                color = LocalWallColors.current.textPrimary
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            response.tasks.forEach { task ->
                                Text(
                                    task.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = LocalWallColors.current.textPrimary
                                )
                            }
                            if (response.clarification != null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    response.clarification,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LocalWallColors.current.textMuted
                                )
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(
                                    onClick = { onConfirmVoice(state.targetListId) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = LocalWallColors.current.accentPrimary
                                    )
                                ) { Text("Confirm") }
                                OutlinedButton(onClick = onCancelVoice) { Text("Cancel") }
                            }
                        }
                    }
                }
                is VoiceInputState.Error -> {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth(0.7f)
                            .padding(32.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = LocalWallColors.current.surfaceCard
                        ),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(modifier = Modifier.padding(24.dp)) {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.titleMedium,
                                color = LocalWallColors.current.textPrimary
                            )
                            if (state.canRetry) {
                                Spacer(modifier = Modifier.height(20.dp))
                                // Retry row
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { onRetryVoice() },
                                    color = if (voiceErrorFocus == 0) LocalWallColors.current.accentPrimary.copy(alpha = 0.18f) else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "Retry",
                                        modifier = Modifier.padding(12.dp),
                                        color = if (voiceErrorFocus == 0) LocalWallColors.current.accentPrimary else LocalWallColors.current.textPrimary,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                // Dismiss row
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { onDismissVoiceError() },
                                    color = if (voiceErrorFocus == 1) LocalWallColors.current.accentPrimary.copy(alpha = 0.18f) else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "Dismiss",
                                        modifier = Modifier.padding(12.dp),
                                        color = if (voiceErrorFocus == 1) LocalWallColors.current.accentPrimary else LocalWallColors.current.textSecondary,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(onClick = onDismissVoiceError) { Text("Dismiss") }
                            }
                        }
                    }
                }
                is VoiceInputState.Idle -> {} // Not shown (AnimatedVisibility handles this)
            }
        }
    }
}
