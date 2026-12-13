package com.example.todowallapp.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.ui.components.WaveformVisualizer
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.WallAnimations
import com.example.todowallapp.voice.VoiceInputState

/**
 * The full-screen voice layer on the wall: dim plus waveform while listening, a spinner while
 * Claude parses, the draft card that waits for a click, and the error card (design spec #5, #6).
 * Encoder keys are handled by the screen's key handler; the two focus values only draw which
 * button is highlighted.
 *
 * @param voicePreviewFocus 0 highlights Confirm, 1 highlights Cancel on the draft card.
 * @param voiceErrorFocus 0 highlights Retry, 1 highlights Dismiss on the error card.
 */
@Composable
internal fun TaskWallVoiceOverlay(
    voiceState: VoiceInputState,
    voicePreviewFocus: Int,
    voiceErrorFocus: Int,
    onStopVoice: () -> Unit,
    onConfirmVoice: (targetListId: String?) -> Unit,
    onCancelVoice: () -> Unit,
    onRetryVoice: () -> Unit,
    onDismissVoiceError: () -> Unit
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
                            WaveformVisualizer(
                                amplitudeLevel = state.amplitudeLevel,
                                isActive = true,
                                modifier = Modifier.size(200.dp)
                            )
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = "Speak naturally \u2014 click to finish",
                                color = colors.onScrimMuted,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                is VoiceInputState.Processing -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = colors.accentPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            "Processing...",
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onScrim
                        )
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
                        VoiceIntent.DAY_PLAN -> "Plan Your Day"
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth(0.7f)
                            .padding(32.dp),
                        colors = CardDefaults.cardColors(containerColor = colors.surfaceCard),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(modifier = Modifier.padding(24.dp)) {
                            Text(
                                intentLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Column(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                response.tasks.forEachIndexed { index, task ->
                                    if (index > 0) {
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(0.5.dp)
                                                .background(colors.textSecondary.copy(alpha = 0.2f))
                                        )
                                        Spacer(modifier = Modifier.height(12.dp))
                                    }
                                    Text(
                                        task.title.ifBlank { response.rawTranscript },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.textPrimary
                                    )
                                    if (task.dueDate != null || task.preferredTime != null) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        val dueParts = buildList {
                                            task.dueDate?.let { add("Due: $it") }
                                            task.preferredTime?.let { add(it.name.lowercase()) }
                                        }
                                        Text(
                                            dueParts.joinToString(" \u00B7 "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.accentWarm
                                        )
                                    }
                                    if (task.duplicateOf != null) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            "Similar task already exists",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textSecondary.copy(alpha = 0.7f)
                                        )
                                    }
                                    // Priority pip for HIGH priority draft tasks
                                    if (response.intent == VoiceIntent.ADD &&
                                        task.priority == TaskPriority.HIGH) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(5.dp)
                                                    .background(
                                                        color = colors.accentPrimary.copy(alpha = 0.7f),
                                                        shape = CircleShape
                                                    )
                                            )
                                            Text(
                                                "High priority",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.accentPrimary.copy(alpha = 0.7f)
                                            )
                                        }
                                    }
                                    // Recurrence badge for recurring draft tasks
                                    if (response.intent == VoiceIntent.ADD &&
                                        task.recurrenceRule != null) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Outlined.Repeat,
                                                contentDescription = null,
                                                tint = colors.textSecondary.copy(alpha = 0.6f),
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                task.recurrenceRule.toHumanReadable(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.textSecondary.copy(alpha = 0.6f)
                                            )
                                        }
                                    }
                                }
                                val clarificationText = state.clarification
                                if (clarificationText != null) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        clarificationText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(24.dp))
                            val confirmLabel = when (response.intent) {
                                VoiceIntent.ADD -> if (response.tasks.size > 1) "Add All" else "Confirm"
                                VoiceIntent.COMPLETE -> "Complete"
                                VoiceIntent.DELETE -> "Delete"
                                VoiceIntent.RESCHEDULE -> "Reschedule"
                                VoiceIntent.QUERY -> "Dismiss"
                                VoiceIntent.AMEND -> "Confirm"
                                VoiceIntent.DAY_PLAN -> "Start Planning"
                            }
                            VoicePreviewActions(
                                confirmLabel = confirmLabel,
                                focus = voicePreviewFocus,
                                onConfirm = { onConfirmVoice(state.targetListId) },
                                onCancel = onCancelVoice
                            )
                        }
                    }
                }
                is VoiceInputState.Error -> {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth(0.7f)
                            .padding(32.dp),
                        colors = CardDefaults.cardColors(containerColor = colors.surfaceCard),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(modifier = Modifier.padding(24.dp)) {
                            Text(
                                "Voice Error",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.urgencyOverdue
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary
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
                                    color = if (voiceErrorFocus == 0) colors.accentPrimary.copy(alpha = 0.18f) else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "Retry",
                                        modifier = Modifier.padding(12.dp),
                                        color = if (voiceErrorFocus == 0) colors.accentPrimary else colors.textPrimary,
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
                                    color = if (voiceErrorFocus == 1) colors.accentPrimary.copy(alpha = 0.18f) else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "Dismiss",
                                        modifier = Modifier.padding(12.dp),
                                        color = if (voiceErrorFocus == 1) colors.accentPrimary else colors.textSecondary,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    "Click to dismiss",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { onDismissVoiceError() }
                                        .padding(vertical = 8.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary.copy(alpha = 0.5f),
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
 * The two draft-card actions, drawn the same way on the wall and the calendar. Focus 0 is the
 * confirm box (coral fill when focused), focus 1 is Cancel (amber tint when focused). The
 * unfocused box keeps a visible outline so it never disappears into the card.
 */
@Composable
internal fun VoicePreviewActions(
    confirmLabel: String,
    focus: Int,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val colors = LocalWallColors.current
    val shape = RoundedCornerShape(8.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(shape)
                .background(
                    if (focus == 0) colors.accentPrimary
                    else colors.surfaceExpanded
                )
                .border(1.dp, if (focus == 0) Color.Transparent else colors.borderColor, shape)
                .clickable { onConfirm() }
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                confirmLabel,
                color = if (focus == 0) colors.onAccent else colors.textSecondary
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(shape)
                .background(
                    if (focus == 1) colors.urgencyOverdue.copy(alpha = 0.3f)
                    else colors.surfaceExpanded
                )
                .border(1.dp, if (focus == 1) Color.Transparent else colors.borderColor, shape)
                .clickable { onCancel() }
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "Cancel",
                color = if (focus == 1) colors.urgencyOverdue else colors.textSecondary
            )
        }
    }
}
