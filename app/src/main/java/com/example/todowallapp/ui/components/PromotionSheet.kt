package com.example.todowallapp.ui.components

import com.example.todowallapp.ui.theme.LocalWallColors

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.ui.theme.WallAnimations
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val TimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

data class PromotionSheetState(
    val taskTitle: String,
    val durationMinutes: Int,
    val startTime: LocalDateTime,
    val endTime: LocalDateTime,
    val calendarTitle: String,
    val focusedRow: Int,
    val isAdjusting: Boolean = false
)

@Composable
fun PromotionSheet(
    visible: Boolean,
    state: PromotionSheetState,
    onFocusRow: (Int) -> Unit,
    onAdjustDuration: () -> Unit,
    onAdjustStartTime: () -> Unit,
    onAdjustCalendar: () -> Unit,
    onToggleAdjusting: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!visible) return

    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.extraLarge
    val focusRequester = remember { FocusRequester() }

    // Takes focus when the sheet opens so the encoder keys reach onKeyEvent below.
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.scrim)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth(0.92f)
                .heightIn(min = 280.dp)
                .padding(bottom = Spacing.xxl)
                .background(colors.surfaceElevated, shape)
                .border(1.dp, colors.borderColor, shape)
                .clickable(enabled = false, onClick = {})
                .focusRequester(focusRequester)
                .focusable()
                .onKeyEvent { keyEvent ->
                    if (keyEvent.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (keyEvent.key) {
                        Key.DirectionDown, Key.DirectionRight -> {
                            if (state.isAdjusting) {
                                when (state.focusedRow) {
                                    0 -> onAdjustDuration()
                                    1 -> onAdjustStartTime()
                                    2 -> onAdjustCalendar()
                                }
                            } else {
                                onFocusRow((state.focusedRow + 1).coerceAtMost(3))
                            }
                            true
                        }
                        Key.DirectionUp, Key.DirectionLeft -> {
                            if (state.isAdjusting) {
                                // Reverse adjust: handled by same callbacks (they cycle)
                                when (state.focusedRow) {
                                    0 -> onAdjustDuration()
                                    1 -> onAdjustStartTime()
                                    2 -> onAdjustCalendar()
                                }
                            } else {
                                onFocusRow((state.focusedRow - 1).coerceAtLeast(0))
                            }
                            true
                        }
                        Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                            if (state.focusedRow == 3) {
                                onConfirm()
                            } else {
                                onToggleAdjusting()
                            }
                            true
                        }
                        else -> false
                    }
                }
                .padding(Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.m)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.taskTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = Spacing.m)
                )
                Text(
                    text = "Close",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClick = onDismiss)
                )
            }

            PromotionFieldRow(
                label = "Duration",
                value = "${state.durationMinutes} min",
                isFocused = state.focusedRow == 0,
                isAdjusting = state.focusedRow == 0 && state.isAdjusting,
                onClick = {
                    onFocusRow(0)
                    if (state.isAdjusting) return@PromotionFieldRow
                    onAdjustDuration()
                }
            )
            PromotionFieldRow(
                label = "Start time",
                value = "${state.startTime.format(TimeFormatter)}  ends ${state.endTime.format(TimeFormatter)}",
                isFocused = state.focusedRow == 1,
                isAdjusting = state.focusedRow == 1 && state.isAdjusting,
                onClick = {
                    onFocusRow(1)
                    if (state.isAdjusting) return@PromotionFieldRow
                    onAdjustStartTime()
                }
            )
            PromotionFieldRow(
                label = "Calendar",
                value = state.calendarTitle,
                isFocused = state.focusedRow == 2,
                isAdjusting = state.focusedRow == 2 && state.isAdjusting,
                onClick = {
                    onFocusRow(2)
                    if (state.isAdjusting) return@PromotionFieldRow
                    onAdjustCalendar()
                }
            )

            // The one filled button. Focus shows as a ring so it stays visible on the coral fill.
            val confirmFocused = state.focusedRow == 3
            val confirmRing by animateColorAsState(
                targetValue = if (confirmFocused) colors.textPrimary else Color.Transparent,
                animationSpec = tween(WallAnimations.SHORT),
                label = "promotionConfirmRing"
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(colors.accentPrimary)
                    .border(2.dp, confirmRing, MaterialTheme.shapes.medium)
                    .clickable {
                        onFocusRow(3)
                        onConfirm()
                    }
                    .padding(vertical = Spacing.m),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Confirm",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onAccent,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = if (state.isAdjusting) "Twist to change value \u2022 Click to confirm"
                       else "Twist to move \u2022 Click to adjust",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PromotionFieldRow(
    label: String,
    value: String,
    isFocused: Boolean,
    isAdjusting: Boolean = false,
    onClick: () -> Unit
) {
    val colors = LocalWallColors.current
    val rowShape = MaterialTheme.shapes.medium
    val bg by animateColorAsState(
        targetValue = when {
            isAdjusting -> colors.accentPrimary.copy(alpha = 0.26f)
            isFocused -> colors.accentPrimary.copy(alpha = 0.14f)
            else -> Color.Transparent
        },
        animationSpec = tween(WallAnimations.SHORT),
        label = "promotionFieldBg"
    )

    val borderPulseAlpha = if (isAdjusting) {
        val infiniteTransition = rememberInfiniteTransition(label = "adjustPulse")
        val alpha by infiniteTransition.animateFloat(
            initialValue = 0.6f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(1200),
                repeatMode = RepeatMode.Reverse
            ),
            label = "adjustBorderAlpha"
        )
        alpha
    } else {
        1f
    }

    val borderColor = when {
        isAdjusting -> colors.accentPrimary.copy(alpha = borderPulseAlpha)
        isFocused -> colors.accentPrimary
        else -> Color.Transparent
    }
    val borderWidth = if (isAdjusting) 1.5.dp else 1.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(bg)
            .border(borderWidth, borderColor, rowShape)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.m, vertical = Spacing.m),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
