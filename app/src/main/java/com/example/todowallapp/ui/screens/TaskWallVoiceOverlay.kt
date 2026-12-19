package com.example.todowallapp.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.capture.repository.NewListOffer
import com.example.todowallapp.capture.subtaskFlags
import com.example.todowallapp.capture.PurchaseCapture
import com.example.todowallapp.capture.purchaseDraftTitle
import com.example.todowallapp.capture.purchaseQuantityNote
import com.example.todowallapp.capture.visibleNewListOffer
import com.example.todowallapp.capture.visiblePurchase
import com.example.todowallapp.data.model.PURCHASES_LIST_TITLE
import com.example.todowallapp.capture.offersSaveAndPlan
import com.example.todowallapp.capture.dayPlanDraftHeading
import com.example.todowallapp.capture.dayPlanStartLabel
import com.example.todowallapp.capture.dayPlanTargetDate
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.ui.components.WaveformVisualizer
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.ui.theme.WallAnimations
import com.example.todowallapp.voice.VoiceInputState
import java.time.LocalDate

/**
 * The full-screen voice layer on the wall: dim plus waveform while listening, a spinner while
 * Claude parses, the draft card that waits for a click, and the error card (design spec #5, #6).
 * Encoder keys are handled by the screen's key handler; the two focus values only draw which
 * button is highlighted.
 *
 * @param voicePreviewFocus which draft-card row is highlighted: [VOICE_FOCUS_CONFIRM],
 *   [VOICE_FOCUS_CANCEL], [VOICE_FOCUS_NEW_LIST], [VOICE_FOCUS_PURCHASE],
 *   [VOICE_FOCUS_SAVE_AND_PLAN] or [VOICE_FOCUS_RETRY].
 * @param voiceErrorFocus 0 highlights Retry, 1 highlights Dismiss on the error card.
 */
/** Stands in for the microphone level where there is no microphone (previews, tests). */
internal val SilentVoiceAmplitude: StateFlow<Float> = MutableStateFlow(0f)

@Composable
internal fun TaskWallVoiceOverlay(
    voiceState: VoiceInputState,
    // Collected only while listening, so the level never reaches the screen that holds this overlay.
    voiceAmplitude: StateFlow<Float> = SilentVoiceAmplitude,
    voicePreviewFocus: Int,
    voiceErrorFocus: Int,
    onStopVoice: () -> Unit,
    onConfirmVoice: (targetListId: String?) -> Unit,
    onCancelVoice: () -> Unit,
    onRetryVoice: () -> Unit,
    onDismissVoiceError: () -> Unit,
    onToggleNewList: () -> Unit = {},
    // The purchase row: a click switches a spoken purchase between the Purchases list and an
    // ordinary task. [defaultListName] is the list the ordinary task would go to.
    onTogglePurchase: () -> Unit = {},
    defaultListName: String? = null,
    // False when the account has not granted calendar access: a timed item is then saved as a
    // task with the time in its title, and the card must say so. The "Save and plan my day" row
    // also needs it, because the wall's planner reads the calendar.
    calendarAvailable: Boolean = true,
    onSaveAndPlan: () -> Unit = {},
    // "Try again" on an unsure reschedule: listens once more, keeping the task it heard.
    onRetryReschedule: () -> Unit = {},
    // Held by the screen so the encoder can scroll a long draft (see voicePreviewTurn).
    draftScrollState: ScrollState = rememberScrollState()
) {
    val colors = LocalWallColors.current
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
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn(tween(WallAnimations.SHORT)),
                        exit = fadeOut(tween(WallAnimations.SHORT))
                    ) {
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
                            Text(
                                text = "Speak naturally \u2014 click to finish",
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
                            strokeWidth = 2.dp,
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
                    val planDay = dayPlanTargetDate(response.rawTranscript, LocalDate.now())
                    val intentLabel = when (response.intent) {
                        VoiceIntent.ADD -> if (response.tasks.size > 1) "Draft tasks" else "Draft task"
                        VoiceIntent.COMPLETE -> "Complete task"
                        VoiceIntent.DELETE -> "Delete task"
                        VoiceIntent.RESCHEDULE -> "Reschedule task"
                        VoiceIntent.QUERY -> "Tasks found"
                        VoiceIntent.AMEND -> "Amended task"
                        VoiceIntent.DAY_PLAN -> dayPlanDraftHeading(planDay, LocalDate.now())
                    }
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
                                intentLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(Spacing.m))
                            Column(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .verticalScroll(draftScrollState)
                            ) {
                                val subtaskFlags = response.subtaskFlags()
                                response.tasks.forEachIndexed { index, task ->
                                    val isSubtask = subtaskFlags.getOrElse(index) { false }
                                    if (index > 0) {
                                        Spacer(modifier = Modifier.height(Spacing.m))
                                        // A subtask hangs under its parent with no divider between.
                                        if (!isSubtask) {
                                            HorizontalDivider(color = colors.dividerColor)
                                            Spacer(modifier = Modifier.height(Spacing.m))
                                        }
                                    }
                                    Column(
                                        modifier = Modifier.padding(start = if (isSubtask) Spacing.xl else 0.dp)
                                    ) {
                                        Text(
                                            task.purchaseDraftTitle().ifBlank { response.rawTranscript },
                                            style = if (isSubtask) {
                                                MaterialTheme.typography.bodyLarge
                                            } else {
                                                MaterialTheme.typography.titleMedium
                                            },
                                            color = colors.textPrimary
                                        )
                                        task.purchaseQuantityNote()?.let { note ->
                                            Spacer(modifier = Modifier.height(Spacing.xs))
                                            Text(
                                                note,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.textSecondary
                                            )
                                        }
                                        if (task.dueDate != null || task.preferredTime != null || task.startTime != null) {
                                            Spacer(modifier = Modifier.height(Spacing.xs))
                                            val dueParts = buildList {
                                                task.timeLabel()?.let {
                                                    add(draftTimeNote(it, calendarAvailable && response.intent == VoiceIntent.ADD))
                                                }
                                                task.dueDate?.let { add(if (task.startTime != null) "$it" else "Due: $it") }
                                                if (task.startTime == null) task.preferredTime?.let { add(it.name.lowercase()) }
                                            }
                                            Text(
                                                dueParts.joinToString(" \u00B7 "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.textSecondary
                                            )
                                        }
                                        if (task.duplicateOf != null) {
                                            Spacer(modifier = Modifier.height(Spacing.xs))
                                            Text(
                                                "Similar task already exists",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.textSecondary
                                            )
                                        }
                                        // Priority pip for HIGH priority draft tasks
                                        if (response.intent == VoiceIntent.ADD &&
                                            task.priority == TaskPriority.HIGH) {
                                            Spacer(modifier = Modifier.height(Spacing.xs))
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(Spacing.s)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(6.dp)
                                                        .background(
                                                            color = colors.urgencyOverdue,
                                                            shape = CircleShape
                                                        )
                                                )
                                                Text(
                                                    "High priority",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        // Recurrence badge for recurring draft tasks
                                        if (response.intent == VoiceIntent.ADD &&
                                            task.recurrenceRule != null) {
                                            Spacer(modifier = Modifier.height(Spacing.xs))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Repeat,
                                                    contentDescription = null,
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(modifier = Modifier.width(Spacing.xs))
                                                Text(
                                                    task.recurrenceRule.toHumanReadable(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                                val clarificationText = state.clarification
                                if (clarificationText != null) {
                                    Spacer(modifier = Modifier.height(Spacing.s))
                                    Text(
                                        clarificationText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                            if (showsRescheduleRetryRow(response)) {
                                Spacer(modifier = Modifier.height(Spacing.l))
                                VoiceSaveAndPlanRow(
                                    focused = voicePreviewFocus == VOICE_FOCUS_RETRY,
                                    onClick = onRetryReschedule,
                                    label = "Try again"
                                )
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
                            val confirmLabel = when (response.intent) {
                                VoiceIntent.ADD -> if (response.tasks.size > 1) "Add all" else "Confirm"
                                VoiceIntent.COMPLETE -> "Complete"
                                VoiceIntent.DELETE -> "Delete"
                                VoiceIntent.RESCHEDULE -> "Reschedule"
                                VoiceIntent.QUERY -> "Dismiss"
                                VoiceIntent.AMEND -> "Confirm"
                                VoiceIntent.DAY_PLAN -> dayPlanStartLabel(planDay, LocalDate.now())
                            }
                            VoicePreviewActions(
                                confirmLabel = confirmLabel,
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
                                "Voice error",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.danger,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(Spacing.m))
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
                                Text(
                                    "Click to dismiss",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { onDismissVoiceError() }
                                        .padding(vertical = Spacing.s),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
                else -> {} // Idle handled by AnimatedVisibility
            }
        }
    }
}

/**
 * The two draft-card actions, drawn the same way on the wall and the calendar. Confirm is the one
 * filled button (coral); focus 0 shows as a ring around it so it stays visible on the fill.
 * Cancel is outlined and, when focus is 1, takes the tinted coral row style.
 */
@Composable
internal fun VoicePreviewActions(
    confirmLabel: String,
    focus: Int,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.medium
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l)) {
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(shape)
                .background(colors.accentPrimary)
                .border(2.dp, if (focus == 0) colors.textPrimary else Color.Transparent, shape)
                .clickable { onConfirm() }
                .padding(vertical = Spacing.m),
            contentAlignment = Alignment.Center
        ) {
            Text(
                confirmLabel,
                color = colors.onAccent,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(shape)
                .background(if (focus == 1) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent)
                .border(1.dp, if (focus == 1) colors.accentPrimary else colors.borderColor, shape)
                .clickable { onCancel() }
                .padding(vertical = Spacing.m),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "Cancel",
                color = if (focus == 1) colors.textPrimary else colors.textSecondary,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Draft-card focus values, shared by the tasks page and the calendar page. */
internal const val VOICE_FOCUS_CONFIRM = 0
internal const val VOICE_FOCUS_CANCEL = 1
internal const val VOICE_FOCUS_NEW_LIST = 2
internal const val VOICE_FOCUS_SAVE_AND_PLAN = 3
internal const val VOICE_FOCUS_RETRY = 4
internal const val VOICE_FOCUS_PURCHASE = 5

/**
 * Whether the wall's draft card offers "Try again": only for a reschedule Claude was unsure of
 * (a sure one runs at once, with no card) and that names the task, so a second try can keep it.
 */
internal fun showsRescheduleRetryRow(response: ParsedVoiceResponse): Boolean =
    response.intent == VoiceIntent.RESCHEDULE && response.tasks.firstOrNull()?.parentTaskId != null

/**
 * Whether the wall's draft card shows "Save and plan my day": the shared rule
 * ([offersSaveAndPlan]) and calendar access, which the wall's planner needs.
 */
internal fun showsSaveAndPlanRow(
    response: ParsedVoiceResponse,
    calendarAvailable: Boolean,
    today: LocalDate = LocalDate.now()
): Boolean = calendarAvailable && offersSaveAndPlan(response, today)

/**
 * Where one encoder detent moves the draft-card focus. The order follows the card from top to
 * bottom: the "Try again" row when there is one, the "New list" row when there is one, the
 * purchase row when there is one, the "Save and plan my day" row when there is one, then
 * Confirm, then Cancel. Focus stops at either end rather than wrapping. A focus that is no
 * longer on the card goes to Confirm.
 */
internal fun nextVoicePreviewFocus(
    current: Int,
    forward: Boolean,
    hasNewListRow: Boolean,
    hasPlanRow: Boolean = false,
    hasRetryRow: Boolean = false,
    hasPurchaseRow: Boolean = false
): Int {
    val order = buildList {
        if (hasRetryRow) add(VOICE_FOCUS_RETRY)
        if (hasNewListRow) add(VOICE_FOCUS_NEW_LIST)
        if (hasPurchaseRow) add(VOICE_FOCUS_PURCHASE)
        if (hasPlanRow) add(VOICE_FOCUS_SAVE_AND_PLAN)
        add(VOICE_FOCUS_CONFIRM)
        add(VOICE_FOCUS_CANCEL)
    }
    val index = order.indexOf(current)
    if (index < 0) return VOICE_FOCUS_CONFIRM
    return order[(index + if (forward) 1 else -1).coerceIn(0, order.lastIndex)]
}

/** What one detent does on the draft card. */
internal sealed interface VoicePreviewTurn {
    data class Focus(val row: Int) : VoicePreviewTurn
    data object ScrollDown : VoicePreviewTurn
    data object ScrollUp : VoicePreviewTurn
}

/**
 * One detent on the draft card. A draft longer than the card scrolls with the turn, so every task
 * can be read before "Add all": clockwise scrolls the list down while there is more below, and
 * only then moves focus on; counter-clockwise on the first row scrolls it back up. Otherwise
 * focus moves as [nextVoicePreviewFocus] says.
 */
internal fun voicePreviewTurn(
    current: Int,
    forward: Boolean,
    hasNewListRow: Boolean,
    canScrollDown: Boolean,
    canScrollUp: Boolean,
    hasPlanRow: Boolean = false,
    hasRetryRow: Boolean = false,
    hasPurchaseRow: Boolean = false
): VoicePreviewTurn {
    if (forward && canScrollDown) return VoicePreviewTurn.ScrollDown
    val firstRow = when {
        hasRetryRow -> VOICE_FOCUS_RETRY
        hasNewListRow -> VOICE_FOCUS_NEW_LIST
        hasPurchaseRow -> VOICE_FOCUS_PURCHASE
        hasPlanRow -> VOICE_FOCUS_SAVE_AND_PLAN
        else -> VOICE_FOCUS_CONFIRM
    }
    if (!forward && canScrollUp && current == firstRow) return VoicePreviewTurn.ScrollUp
    return VoicePreviewTurn.Focus(
        nextVoicePreviewFocus(current, forward, hasNewListRow, hasPlanRow, hasRetryRow, hasPurchaseRow)
    )
}

/**
 * "Save and plan my day": saves the draft as the plain save does, then opens the day planner
 * for it. A secondary action, so it is outlined like the "New list" row and never coral-filled;
 * focus uses the same tinted coral row.
 */
@Composable
internal fun VoiceSaveAndPlanRow(
    focused: Boolean,
    onClick: () -> Unit,
    label: String = "Save and plan my day"
) {
    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.medium
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (focused) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent)
            .border(1.dp, if (focused) colors.accentPrimary else colors.borderColor, shape)
            .clickable { onClick() }
            .padding(horizontal = Spacing.l, vertical = Spacing.m),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (focused) colors.textPrimary else colors.textSecondary,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Where a spoken purchase goes, as one row: "Goes to Purchases" while it is on, "Goes to Home as
 * a task" (the default list's name) once switched off. A click (or tap) switches it. Focus uses
 * the same tinted coral row as the "New list" row; when off, the text dims so the card reads as
 * an ordinary task.
 */
@Composable
internal fun VoicePurchaseRow(
    purchase: PurchaseCapture,
    defaultListName: String?,
    focused: Boolean,
    onToggle: () -> Unit
) {
    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.medium
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (focused) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent)
            .border(1.dp, if (focused) colors.accentPrimary else colors.borderColor, shape)
            .clickable { onToggle() }
            .padding(horizontal = Spacing.l, vertical = Spacing.m),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            purchaseRowLabel(purchase, defaultListName),
            color = if (purchase.enabled) colors.textPrimary else colors.textSecondary,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** The purchase row's words: "Goes to Purchases", or "Goes to <list> as a task" when off. */
internal fun purchaseRowLabel(purchase: PurchaseCapture, defaultListName: String?): String =
    if (purchase.enabled) {
        "Goes to $PURCHASES_LIST_TITLE"
    } else {
        defaultListName?.takeIf { it.isNotBlank() }?.let { "Goes to $it as a task" } ?: "Saved as a task"
    }

/**
 * "New list: Camping trip" with its On or Off state. A click (or tap) switches it. Focus uses
 * the same tinted coral row as Cancel; when off, the name dims so the card reads as it would
 * with no offer.
 */
@Composable
internal fun VoiceNewListRow(
    offer: NewListOffer,
    focused: Boolean,
    onToggle: () -> Unit
) {
    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (focused) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent)
            .border(1.dp, if (focused) colors.accentPrimary else colors.borderColor, shape)
            .clickable { onToggle() }
            .padding(horizontal = Spacing.l, vertical = Spacing.m),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "New list: ${offer.name}",
            modifier = Modifier.weight(1f),
            color = if (offer.enabled) colors.textPrimary else colors.textSecondary,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.width(Spacing.m))
        Text(
            if (offer.enabled) "On" else "Off",
            color = if (offer.enabled) colors.textPrimary else colors.textSecondary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (offer.enabled) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

/**
 * The first part of a draft line for an item with a clock time. A timed item becomes a calendar
 * event only when calendar access is on; otherwise it is saved as a task with the time on the end
 * of its title, and the card says that instead of "calendar".
 */
internal fun draftTimeNote(timeLabel: String, goesToCalendar: Boolean): String =
    if (goesToCalendar) "$timeLabel \u00B7 calendar" else "$timeLabel \u00B7 saved as a task with the time in the title"
