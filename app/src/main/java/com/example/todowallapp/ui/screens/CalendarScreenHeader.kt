package com.example.todowallapp.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.todowallapp.data.model.CalendarViewMode
import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.WallAnimations
import com.example.todowallapp.ui.theme.WallShapes
import java.time.LocalDate
import kotlinx.coroutines.delay

@Composable
internal fun DateAndCalendarBar(
    selectedDate: LocalDate,
    calendars: List<GoogleCalendar>,
    selectedCalendarId: String,
    hasCalendarScope: Boolean,
    isFocused: Boolean,
    isEditing: Boolean,
    calendarViewMode: CalendarViewMode = CalendarViewMode.THREE_DAY,
    onSelectDate: (LocalDate) -> Unit,
    onSelectCalendar: (String) -> Unit
) {
    val shape = RoundedCornerShape(WallShapes.MediumCornerRadius.dp)
    // The default id is the "primary" alias, which matches no listed calendar's own id.
    val selectedCalendar = calendars.firstOrNull { it.id == selectedCalendarId }
        ?: calendars.firstOrNull { it.isPrimary && selectedCalendarId == "primary" }

    val borderColor by animateColorAsState(
        targetValue = when {
            isEditing -> LocalWallColors.current.accentPrimary
            isFocused -> LocalWallColors.current.accentPrimary.copy(alpha = 0.6f)
            else -> LocalWallColors.current.borderColor
        },
        animationSpec = tween(WallAnimations.SHORT),
        label = "dateBarBorder"
    )

    val borderWidth = if (isFocused || isEditing) 1.5.dp else 1.dp

    val dateTextColor by animateColorAsState(
        targetValue = if (isEditing) LocalWallColors.current.accentPrimary else LocalWallColors.current.textPrimary,
        animationSpec = tween(WallAnimations.SHORT),
        label = "dateBarTextColor"
    )

    val dateLabel = calendarHeaderTitle(selectedDate, calendarViewMode)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(LocalWallColors.current.surfaceCard, shape)
            .border(borderWidth, borderColor, shape)
    ) {
        // Rim gloss highlight
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, LocalWallColors.current.rimGloss, Color.Transparent)
                    )
                )
        )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Both arrows come first, so they never move when the title changes width and repeated
        // taps keep landing on them. Each steps by what the view draws: a month, a week or a day.
        HeaderIconButton(icon = Icons.Outlined.ChevronLeft, contentDescription = "Previous", onClick = {
            onSelectDate(
                when (calendarViewMode) {
                    CalendarViewMode.MONTH -> selectedDate.minusMonths(1)
                    CalendarViewMode.WEEK -> selectedDate.minusWeeks(1)
                    CalendarViewMode.THREE_DAY -> selectedDate.minusDays(1)
                }
            )
        })
        Spacer(modifier = Modifier.width(6.dp))
        HeaderIconButton(icon = Icons.Outlined.ChevronRight, contentDescription = "Next", onClick = {
            onSelectDate(
                when (calendarViewMode) {
                    CalendarViewMode.MONTH -> selectedDate.plusMonths(1)
                    CalendarViewMode.WEEK -> selectedDate.plusWeeks(1)
                    CalendarViewMode.THREE_DAY -> selectedDate.plusDays(1)
                }
            )
        })
        Text(
            text = dateLabel,
            style = MaterialTheme.typography.titleMedium,
            color = dateTextColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        )

        // Which calendar is shown, as a plain label. It used to look like a button, but a tap
        // only did something with a second writable calendar and the encoder could never reach
        // it. Choosing a calendar on the wall would need its own encoder stop.
        if (hasCalendarScope) {
            Text(
                text = selectedCalendar?.title ?: "Calendar",
                style = MaterialTheme.typography.labelLarge,
                color = LocalWallColors.current.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(0.6f, fill = false)
                    .padding(start = 8.dp)
            )
        }
    }
    }
}

@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    val colors = LocalWallColors.current
    val shape = CircleShape
    Box(
        modifier = Modifier
            .size(36.dp)
            .background(colors.surfaceCard.copy(alpha = 0.5f), shape)
            .border(1.dp, colors.rimGloss, shape)
            .clip(shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = colors.textPrimary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
internal fun AccessRequiredCard(
    onRequestCalendarAccess: () -> Unit
) {
    val shape = RoundedCornerShape(WallShapes.CardCornerRadius.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(LocalWallColors.current.surfaceCard, shape)
            .border(1.dp, LocalWallColors.current.accentPrimary.copy(alpha = 0.55f), shape)
            .clickable(onClick = onRequestCalendarAccess)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Calendar access needed",
            style = MaterialTheme.typography.titleMedium,
            color = LocalWallColors.current.textPrimary
        )
        Text(
            text = "Select or tap to grant Google Calendar permission.",
            style = MaterialTheme.typography.bodyMedium,
            color = LocalWallColors.current.textSecondary
        )
        Text(
            text = "Grant access",
            style = MaterialTheme.typography.labelLarge,
            color = LocalWallColors.current.accentPrimary,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
internal fun CalendarSettingsButton(isFocused: Boolean, onClick: () -> Unit) {
    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.large
    val interactionSource = remember { MutableInteractionSource() }

    val backgroundColor by animateColorAsState(
        targetValue = if (isFocused) colors.surfaceCard.copy(alpha = 0.6f) else colors.surfaceCard.copy(alpha = 0.2f),
        animationSpec = tween(WallAnimations.SHORT),
        label = "settingsBg"
    )

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(shape)
            .background(backgroundColor)
            .border(1.dp, if (isFocused) colors.accentPrimary.copy(alpha = 0.5f) else colors.rimGloss, shape)
            .clickable(onClick = onClick, interactionSource = interactionSource, indication = null),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.Settings,
            contentDescription = "Settings",
            tint = if (isFocused) colors.accentPrimary else colors.textSecondary,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
internal fun VoiceButton(isFocused: Boolean, onClick: () -> Unit) {
    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.large
    val interactionSource = remember { MutableInteractionSource() }

    val backgroundColor by animateColorAsState(
        targetValue = if (isFocused) colors.surfaceCard.copy(alpha = 0.6f) else colors.surfaceCard.copy(alpha = 0.2f),
        animationSpec = tween(WallAnimations.SHORT),
        label = "planDayBg"
    )

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(shape)
            .background(backgroundColor)
            .border(1.dp, if (isFocused) colors.accentPrimary.copy(alpha = 0.5f) else colors.rimGloss, shape)
            .clickable(onClick = onClick, interactionSource = interactionSource, indication = null),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.Mic,
            contentDescription = "Voice input",
            tint = if (isFocused) colors.accentPrimary else colors.textSecondary,
            modifier = Modifier.size(24.dp)
        )
    }
}

/**
 * Returns an action that runs [onGranted] straight away when the microphone permission is already
 * held, and otherwise asks for it and runs [onGranted] only if the user allows it. [beforeCheck]
 * runs first, every time.
 */
@Composable
internal fun rememberMicPermissionAction(
    onGranted: () -> Unit,
    beforeCheck: () -> Unit = {}
): () -> Unit {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onGranted()
        } else {
            Toast.makeText(
                context,
                "Microphone permission required for voice input",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    return remember(onGranted, beforeCheck) {
        {
            beforeCheck()
            when (PackageManager.PERMISSION_GRANTED) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) -> {
                    onGranted()
                }
                else -> {
                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }
}

/**
 * First-use hint under the Voice button. Fades out after 8 s and then reports that it was seen.
 * Place it in the header `Box`, which it aligns itself within.
 */
@Composable
internal fun BoxScope.PlanDayHint(onDismiss: () -> Unit) {
    var hintVisible by remember { mutableStateOf(true) }
    val hintAlpha by animateFloatAsState(
        targetValue = if (hintVisible) 0.5f else 0f,
        animationSpec = tween(600),
        label = "hintAlpha"
    )
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(Unit) {
        delay(8000)
        hintVisible = false
        delay(600) // wait for fade out
        currentOnDismiss()
    }
    if (hintAlpha > 0f) {
        Text(
            text = "Navigate here & click to plan your day",
            style = MaterialTheme.typography.labelSmall,
            color = LocalWallColors.current.textMuted.copy(alpha = hintAlpha),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 8.dp, top = 4.dp)
        )
    }
}
