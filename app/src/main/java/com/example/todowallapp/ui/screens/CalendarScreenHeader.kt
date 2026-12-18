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
import com.example.todowallapp.ui.components.calendarTextSecondary
import com.example.todowallapp.ui.components.wallFocusGlow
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
    calendarViewMode: CalendarViewMode = CalendarViewMode.THREE_DAY,
    isPreviousFocused: Boolean = false,
    isNextFocused: Boolean = false,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    val shape = RoundedCornerShape(WallShapes.MediumCornerRadius.dp)
    // The default id is the "primary" alias, which matches no listed calendar's own id.
    val selectedCalendar = calendars.firstOrNull { it.id == selectedCalendarId }
        ?: calendars.firstOrNull { it.isPrimary && selectedCalendarId == "primary" }

    val dateLabel = calendarHeaderTitle(selectedDate, calendarViewMode)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(LocalWallColors.current.surfaceCard, shape)
            .border(1.dp, LocalWallColors.current.borderColor, shape)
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
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Title on the left, then which calendar is shown, then both arrows together at the
        // right edge. The arrows sit at fixed positions, so they never move when the title
        // changes width, and they come in the encoder's order: previous, then next.
        Text(
            text = dateLabel,
            style = MaterialTheme.typography.titleMedium,
            color = LocalWallColors.current.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        // Which calendar is shown, as a plain label. Choosing a calendar on the wall would need
        // its own encoder stop.
        if (hasCalendarScope) {
            Text(
                text = selectedCalendar?.title ?: "Calendar",
                style = MaterialTheme.typography.labelLarge,
                color = LocalWallColors.current.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(0.6f, fill = false)
                    .padding(start = 8.dp, end = 12.dp)
            )
        }

        // Each arrow steps by what the view draws: a month, a week or a day.
        CalendarArrowButton(
            icon = Icons.Outlined.ChevronLeft,
            contentDescription = "Previous",
            isFocused = isPreviousFocused,
            onClick = onPrevious
        )
        Spacer(modifier = Modifier.width(8.dp))
        CalendarArrowButton(
            icon = Icons.Outlined.ChevronRight,
            contentDescription = "Next",
            isFocused = isNextFocused,
            onClick = onNext
        )
    }
    }
}

@Composable
private fun CalendarArrowButton(
    icon: ImageVector,
    contentDescription: String,
    isFocused: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalWallColors.current
    val shape = CircleShape
    // Encoder focus: a coral ring and coral icon, the same as the Voice and Settings buttons.
    // A border is drawn inside the button, so the thicker focused ring moves nothing.
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) colors.accentPrimary else colors.rimGloss,
        animationSpec = tween(WallAnimations.SHORT),
        label = "calendarArrowBorder"
    )
    Box(
        modifier = Modifier
            .wallFocusGlow(focused = isFocused, cornerRadius = 20.dp)
            .size(40.dp)
            .background(
                if (isFocused) colors.surfaceCard else colors.surfaceCard.copy(alpha = 0.5f),
                shape
            )
            .border(if (isFocused) 2.dp else 1.dp, borderColor, shape)
            .clip(shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (isFocused) colors.accentPrimary else colors.textPrimary,
            modifier = Modifier.size(22.dp)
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

/** Same button, glow and 2 dp coral edge as the tasks page header, so focus looks identical. */
@Composable
internal fun CalendarSettingsButton(isFocused: Boolean, onClick: () -> Unit) {
    SettingsShortcutButton(isFocused = isFocused, onClick = onClick)
}

/** Same button, glow and 2 dp coral edge as the tasks page header, so focus looks identical. */
@Composable
internal fun VoiceButton(isFocused: Boolean, onClick: () -> Unit) {
    VoiceShortcutButton(isFocused = isFocused, onClick = onClick)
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
        // Full strength so it can be read (at least 4.5:1); the fade is for the exit only.
        targetValue = if (hintVisible) 1f else 0f,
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
            color = LocalWallColors.current.calendarTextSecondary.copy(alpha = hintAlpha),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 8.dp, top = 4.dp)
        )
    }
}
