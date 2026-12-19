package com.example.todowallapp.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.capture.PLAN_ADJUST_EXAMPLES
import com.example.todowallapp.capture.PLAN_ADJUST_HINT
import com.example.todowallapp.capture.PlanTimelineRow
import com.example.todowallapp.capture.PlannerRetry
import com.example.todowallapp.capture.dayPlanTitle
import com.example.todowallapp.capture.planTimelineRows
import com.example.todowallapp.data.model.Flexibility
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.voice.VoiceInputState
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** The phone's clock format: 24-hour or "2:30 PM", as the phone itself is set. */
@Composable
internal fun rememberPhoneTimeFormat(): DateTimeFormatter {
    val context = LocalContext.current
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    return remember(is24) { DateTimeFormatter.ofPattern(if (is24) "H:mm" else "h:mm a") }
}

/**
 * The phone's day planner, one sheet through every step: listening, thinking, Claude's one
 * question (mic to answer, Just plan it, Cancel) and the plan as a timeline (existing events
 * greyed, planned blocks highlighted, tap a block twice to remove it, mic to change something,
 * Accept, Cancel). Without calendar access it asks for that first.
 *
 * Listening takes precedence over the planner's own state, because answering the question and
 * changing the plan both listen while the planner waits.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun PhoneDayPlanSheet(
    visible: Boolean,
    organizerState: DayOrganizerState,
    voiceState: VoiceInputState,
    needsCalendarAccess: Boolean,
    notice: String?,
    onRequestCalendarAccess: () -> Unit,
    onListenAgain: () -> Unit,
    onStopListening: () -> Unit,
    onAnswer: () -> Unit,
    onJustPlan: () -> Unit,
    onAdjust: () -> Unit,
    onTapBlock: (Int) -> Unit,
    onAccept: () -> Unit,
    onRetryFailed: () -> Unit,
    onStartOver: () -> Unit,
    onTryCalendarAgain: () -> Unit,
    onPlanAnyway: () -> Unit,
    onCancel: () -> Unit,
    onCancelListening: () -> Unit,
    amplitudeLevel: () -> Float = { 0f },
    /** Try again on an error that keeps the plan (a failed write or request). */
    onRetry: () -> Unit = onStartOver,
    /** Task titles by id, to name the task a planned block came from. */
    taskNames: Map<String, String> = emptyMap()
) {
    if (!visible) return
    val cs = MaterialTheme.colorScheme
    // While events are being written the sheet cannot be swiped away.
    val writing by rememberUpdatedState(organizerState is DayOrganizerState.Confirming)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { value -> value != SheetValue.Hidden || !writing }
    )
    val timeFormat = rememberPhoneTimeFormat()
    // With a plan or a question on the sheet, Cancel on the listening screens goes back to it
    // instead of dropping it.
    val somethingWaiting = organizerState is DayOrganizerState.PlanReady ||
        organizerState is DayOrganizerState.AwaitingAnswer
    val cancelListening = if (somethingWaiting) onCancelListening else onCancel

    ModalBottomSheet(
        onDismissRequest = { if (!writing) onCancel() },
        sheetState = sheetState,
        containerColor = cs.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = Spacing.xl)
                .padding(bottom = Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when {
                needsCalendarAccess -> {
                    SheetTitle("Plan my day")
                    SheetBody("Day planning puts time blocks on your calendar, so it needs calendar access first.")
                    MainButton("Allow calendar access", onRequestCalendarAccess)
                    TextButton(onClick = onCancel) { Text("Cancel") }
                }

                voiceState is VoiceInputState.Listening -> {
                    SheetTitle(
                        when (organizerState) {
                            is DayOrganizerState.AwaitingAnswer -> "Listening for your answer"
                            is DayOrganizerState.PlanReady -> "What should change?"
                            else -> "What's on the day?"
                        },
                        highlight = true
                    )
                    if (organizerState is DayOrganizerState.PlanReady) {
                        SheetBody(PLAN_ADJUST_HINT)
                        SheetBody(PLAN_ADJUST_EXAMPLES.joinToString("\n"))
                    }
                    WaveformVisualizer(
                        amplitudeLevel = amplitudeLevel,
                        isActive = true,
                        modifier = Modifier.size(Spacing.xxl * 3)
                    )
                    MainButton("Stop", onStopListening)
                    TextButton(onClick = cancelListening) { Text("Cancel") }
                }

                voiceState is VoiceInputState.Processing -> Waiting("Thinking", cancelListening)

                voiceState is VoiceInputState.Error -> {
                    SheetTitle("Something went wrong")
                    SheetBody(voiceState.message, error = true)
                    MainButton("Try again", onListenAgain)
                    TextButton(onClick = onCancel) { Text("Cancel") }
                }

                else -> when (organizerState) {
                    DayOrganizerState.Idle -> {
                        SheetTitle("Plan my day")
                        SheetBody("Say what you want to fit in, and the day if it isn't today, and Claude arranges it around your calendar.")
                        MainButton("Speak", onListenAgain, mic = true)
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }

                    is DayOrganizerState.Processing -> Waiting(
                        if (organizerState.isAdjustment) "Changing the plan" else "Planning your day",
                        onCancel
                    )

                    is DayOrganizerState.AwaitingAnswer -> {
                        SheetTitle("One question first")
                        Surface(
                            color = cs.tertiaryContainer,
                            contentColor = cs.onTertiaryContainer,
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = organizerState.question,
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(Spacing.l)
                            )
                        }
                        Notice(notice)
                        MainButton("Answer", onAnswer, mic = true)
                        TextButton(onClick = onJustPlan) { Text("Just plan it") }
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }

                    is DayOrganizerState.PlanReady -> {
                        val rows = remember(organizerState.plan) { planTimelineRows(organizerState.plan) }
                        SheetTitle(
                            if (organizerState.plan.targetDate == LocalDate.now()) "Your day"
                            else dayPlanTitle(organizerState.plan.targetDate, LocalDate.now())
                        )
                        if (organizerState.plan.summary.isNotBlank()) SheetBody(organizerState.plan.summary)
                        organizerState.plan.warning?.let { SheetBody(it) }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(Spacing.s)
                        ) {
                            rows.forEach { row ->
                                val block = organizerState.plan.blocks.getOrNull(row.blockIndex)
                                TimelineRow(
                                    row = row,
                                    details = block?.let { planBlockDetails(it, taskNames) },
                                    pendingRemove = organizerState.pendingRemoveIndex == row.blockIndex,
                                    timeFormat = timeFormat,
                                    onTap = { onTapBlock(row.blockIndex) }
                                )
                            }
                        }
                        val plannedCount = rows.count { !it.isExisting }
                        SheetBody(
                            if (plannedCount == 0) "Nothing left to add. Change something, or cancel."
                            else "Tap a highlighted block twice to remove it."
                        )
                        Notice(notice)
                        Button(
                            onClick = onAccept,
                            enabled = plannedCount > 0,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Accept") }
                        FilledTonalButton(onClick = onAdjust, modifier = Modifier.fillMaxWidth()) {
                            ButtonIcon(Icons.Outlined.Mic)
                            Text("Change something")
                        }
                        SheetBody(PLAN_ADJUST_HINT)
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }

                    is DayOrganizerState.Confirming -> Waiting(
                        if (organizerState.total > 0) {
                            "Adding to your calendar, ${organizerState.current} of ${organizerState.total}"
                        } else {
                            "Adding to your calendar"
                        },
                        onCancel = null
                    )

                    is DayOrganizerState.PartialSuccess -> {
                        SheetTitle("Partly added")
                        SheetBody(
                            "Added ${organizerState.createdCount}. " +
                                "${organizerState.failedBlocks.size} couldn't be added to your calendar."
                        )
                        MainButton("Try those again", onRetryFailed)
                        TextButton(onClick = onCancel) { Text("Close") }
                    }

                    is DayOrganizerState.Error -> {
                        if (organizerState.retry == PlannerRetry.CALENDAR_READ) {
                            SheetTitle(organizerState.message)
                            SheetBody("You can plan without it, but Claude will not know what is already on that day.")
                            MainButton("Try again", onTryCalendarAgain)
                            TextButton(onClick = onPlanAnyway) { Text("Plan anyway") }
                            TextButton(onClick = onCancel) { Text("Close") }
                        } else if (organizerState.canRetry && organizerState.retry != PlannerRetry.LISTEN_AGAIN) {
                            // Try again repeats only the failed step, so the plan is kept.
                            SheetTitle("Something went wrong")
                            SheetBody(organizerState.message, error = true)
                            MainButton("Try again", onRetry)
                            TextButton(onClick = onStartOver) { Text("Start over") }
                            TextButton(onClick = onCancel) { Text("Close") }
                        } else {
                            SheetTitle("Something went wrong")
                            SheetBody(organizerState.message, error = true)
                            MainButton("Start over", onStartOver)
                            TextButton(onClick = onCancel) { Text("Close") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetTitle(text: String, highlight: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun SheetBody(text: String, error: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

/** A short message from the planner, such as an answer it could not hear. */
@Composable
private fun Notice(text: String?) {
    if (text != null) SheetBody(text, error = true)
}

@Composable
private fun Waiting(label: String, onCancel: (() -> Unit)?) {
    SheetTitle(label)
    Box(Modifier.padding(vertical = Spacing.l), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
    }
    if (onCancel != null) TextButton(onClick = onCancel) { Text("Cancel") }
}

/** The one filled button of a sheet state. */
@Composable
private fun MainButton(label: String, onClick: () -> Unit, mic: Boolean = false) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        if (mic) ButtonIcon(Icons.Outlined.Mic)
        Text(label)
    }
}

private fun timeRange(start: LocalTime, end: LocalTime, format: DateTimeFormatter): String =
    "${start.format(format)} – ${end.format(format)}"

/**
 * One block of the plan: its start time at the left, then the block. Existing events are greyed
 * and cannot be tapped; planned blocks are highlighted, and the first tap marks one for removal.
 */
/**
 * The quiet line under a planned block, with what the wall shows when a block is opened: that
 * it is fixed, the task it came from, Claude's note and a low-confidence warning. Null when there
 * is nothing to add, and always for an event already on the calendar.
 */
internal fun planBlockDetails(block: PlanBlock, taskNames: Map<String, String>): String? {
    if (block.isExistingEvent) return null
    val parts = buildList {
        if (block.flexibility == Flexibility.RIGID) add("Fixed time")
        block.sourceTaskId?.let { taskNames[it] }?.takeIf { it != block.title }?.let { add("From: $it") }
        block.notes?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        if (block.confidence < LOW_CONFIDENCE) add("Claude isn't sure of this one")
    }
    return parts.joinToString(" · ").ifEmpty { null }
}

/** Below this, the wall marks a block as low confidence. */
private const val LOW_CONFIDENCE = 0.6f

@Composable
private fun TimelineRow(
    row: PlanTimelineRow,
    details: String?,
    pendingRemove: Boolean,
    timeFormat: DateTimeFormatter,
    onTap: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    // Sage, as on the wall, so Accept is the only coral on the sheet. The Material scheme has no
    // sage role, so it is read from WallColors (the third allowed exception on the phone).
    val wall = LocalWallColors.current
    val planBlockColor = wall.planAccent.copy(alpha = if (wall.isDark) 0.28f else 0.20f)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Text(
            text = row.start.format(timeFormat),
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
            modifier = Modifier
                .width(Spacing.xxl * 2)
                .padding(top = Spacing.m)
        )
        val body: @Composable () -> Unit = {
            Column(Modifier.padding(horizontal = Spacing.m, vertical = Spacing.s)) {
                Text(row.title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = when {
                        pendingRemove -> "Tap again to remove"
                        row.isExisting -> "Already on your calendar · ${timeRange(row.start, row.end, timeFormat)}"
                        else -> timeRange(row.start, row.end, timeFormat)
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                if (details != null && !pendingRemove) {
                    Text(
                        text = details,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
        }
        if (row.isExisting) {
            Surface(
                color = cs.surfaceContainerHighest,
                contentColor = cs.onSurfaceVariant,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.weight(1f),
                content = body
            )
        } else {
            Surface(
                onClick = onTap,
                color = if (pendingRemove) cs.errorContainer else planBlockColor,
                contentColor = if (pendingRemove) cs.onErrorContainer else cs.onSurface,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.weight(1f),
                content = body
            )
        }
    }
}
