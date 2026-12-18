package com.example.todowallapp.ui.screens

import androidx.compose.ui.graphics.CompositingStrategy
import com.example.todowallapp.ui.theme.LocalWallColors
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.todowallapp.ui.components.FocusGlowEasing
import com.example.todowallapp.ui.components.MonthDayFormatter
import com.example.todowallapp.ui.components.wallFocusGlow
import com.example.todowallapp.ui.components.SpotlightTask
import com.example.todowallapp.ui.theme.WallAnimations
import com.example.todowallapp.ui.theme.WallShapes
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
internal fun SyncIndicator() {
    val colors = LocalWallColors.current
    val transition = rememberInfiniteTransition(label = "syncPulse")
    val alpha = transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "syncAlpha"
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(colors.textPrimary.copy(alpha = 0.06f), CircleShape)
            .border(1.dp, colors.borderColor, CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .graphicsLayer {
                    this.alpha = alpha.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .background(colors.textSecondary, CircleShape)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Syncing",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
internal fun ErrorBadge(error: String, onDismiss: () -> Unit) {
    // Auto-dismiss after 10 seconds — kiosk can't rely on user tapping the badge
    LaunchedEffect(error) {
        delay(10_000)
        onDismiss()
    }
    val colors = LocalWallColors.current
    Surface(
        modifier = Modifier.clickable(onClick = onDismiss),
        shape = MaterialTheme.shapes.large,
        color = colors.urgencyOverdueSubtle.copy(alpha = 0.2f),
        border = BorderStroke(1.dp, colors.urgencyOverdue.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = error,
                style = MaterialTheme.typography.labelSmall,
                color = colors.urgencyOverdue,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
internal fun VoiceShortcutButton(isFocused: Boolean, onClick: () -> Unit) {
    HeaderIconButton(
        icon = Icons.Outlined.Mic,
        contentDescription = "Voice input",
        isFocused = isFocused,
        onClick = onClick
    )
}

@Composable
internal fun SearchShortcutButton(isFocused: Boolean, onClick: () -> Unit) {
    HeaderIconButton(
        icon = Icons.Outlined.Search,
        contentDescription = "Search and filter",
        isFocused = isFocused,
        onClick = onClick
    )
}

@Composable
internal fun SettingsShortcutButton(isFocused: Boolean, onClick: () -> Unit) {
    HeaderIconButton(
        icon = Icons.Outlined.Settings,
        contentDescription = "Settings",
        isFocused = isFocused,
        onClick = onClick
    )
}

/**
 * A square header button the encoder can land on. Focus uses the same coral glow as a task
 * card, plus a subtle coral fill and a coral icon, so every encoder stop shows a clear target.
 */
@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    isFocused: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalWallColors.current
    val shape = RoundedCornerShape(WallShapes.LargeCornerRadius.dp)
    val interactionSource = remember { MutableInteractionSource() }

    val backgroundColor by animateColorAsState(
        targetValue = if (isFocused) {
            lerp(colors.surfaceCard, colors.accentPrimary, 0.10f)
        } else {
            colors.surfaceCard.copy(alpha = 0.2f)
        },
        animationSpec = tween(WallAnimations.MEDIUM, easing = FocusGlowEasing),
        label = "headerButtonBg"
    )
    val iconTint by animateColorAsState(
        targetValue = if (isFocused) colors.accentPrimary else colors.textSecondary,
        animationSpec = tween(WallAnimations.MEDIUM, easing = FocusGlowEasing),
        label = "headerButtonTint"
    )

    Box(
        modifier = Modifier
            .wallFocusGlow(focused = isFocused, cornerRadius = WallShapes.LargeCornerRadius.dp)
            .size(48.dp)
            .background(backgroundColor, shape)
            // Focused: the same 2 dp coral edge a focused task card gets, so the button reads as
            // the target from across the room in both themes.
            .border(
                if (isFocused) 2.dp else 1.dp,
                if (isFocused) colors.accentPrimary else colors.rimGloss,
                shape
            )
            .clickable(onClick = onClick, interactionSource = interactionSource, indication = null),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
internal fun LoadingState(onRefresh: () -> Unit, onStartVoice: () -> Unit) {
    val colors = LocalWallColors.current
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(48.dp),
            color = colors.accentPrimary,
            strokeWidth = 4.dp
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "Preparing your wall...",
            style = MaterialTheme.typography.headlineSmall,
            color = colors.textSecondary,
            fontWeight = FontWeight.Medium
        )
    }
}

/**
 * Quiet tier (design decision 9): the next two or three upcoming or urgent tasks as faint text,
 * and nothing else but the header's one "Last updated" line when the data is old. The header clock
 * stays, so the time is not repeated here. [today] comes from the screen, which moves it on at
 * midnight. [loadFailureReason] is set when no task has ever loaded, so the quiet wall does not
 * claim "All clear."
 */
@Composable
internal fun QuietModeContent(
    tasks: List<SpotlightTask>,
    today: LocalDate,
    loadFailureReason: String? = null
) {
    val colors = LocalWallColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 100.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (tasks.isEmpty() && loadFailureReason != null) {
            Text(
                text = "Couldn't load tasks.",
                style = MaterialTheme.typography.headlineSmall,
                color = if (colors.isDark) colors.textMuted else colors.textSecondary,
                fontWeight = FontWeight.Light
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = loadFailureReason,
                style = MaterialTheme.typography.labelMedium,
                color = if (colors.isDark) colors.textMuted else colors.textSecondary,
                textAlign = TextAlign.Center
            )
        } else if (tasks.isEmpty()) {
            Text(
                text = "All clear.",
                style = MaterialTheme.typography.headlineSmall,
                color = if (colors.isDark) colors.textMuted else colors.textSecondary,
                fontWeight = FontWeight.Light
            )
        } else {
            tasks.forEachIndexed { index, item ->
                if (index > 0) Spacer(modifier = Modifier.height(28.dp))
                Text(
                    text = item.task.title,
                    style = MaterialTheme.typography.headlineSmall,
                    // Light theme: the whole screen fades to 0.8 in quiet mode (see screenAlpha in
                    // TaskWallScreen), so the text starts one step darker to stay at 3:1 or better.
                    color = if (colors.isDark) colors.textSecondary else colors.textPrimary,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = quietContextLine(item, today),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (colors.isDark) colors.textMuted else colors.textSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun quietContextLine(item: SpotlightTask, today: LocalDate): String {
    val due = item.task.dueDate ?: return item.listName
    val days = ChronoUnit.DAYS.between(today, due)
    val dueText = when {
        days < 0 -> "${-days}d overdue"
        days == 0L -> "due today"
        days == 1L -> "due tomorrow"
        days <= 7 -> "due in ${days}d"
        else -> "due ${due.format(MonthDayFormatter)}"
    }
    return "${item.listName}  \u00B7  $dueText"
}

@Composable
internal fun EmptyState(isAmbientMode: Boolean, onRefresh: () -> Unit, onStartVoice: () -> Unit) {
    val colors = LocalWallColors.current
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .background(colors.surfaceCard.copy(alpha = 0.2f), CircleShape)
                .border(2.dp, colors.borderColor.copy(alpha = 0.1f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = colors.textMuted.copy(alpha = 0.5f),
                modifier = Modifier.size(64.dp)
            )
        }
        Spacer(modifier = Modifier.height(32.dp))
        Text(
            text = "Nothing pending.",
            style = MaterialTheme.typography.headlineMedium,
            color = colors.textPrimary,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Enjoy the calm or capture something new.",
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textSecondary
        )
        if (!isAmbientMode) {
            Spacer(modifier = Modifier.height(48.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ActionPill(text = "Sync now", onClick = onRefresh)
                ActionPill(text = "Add task", onClick = onStartVoice, primary = true)
            }
        }
    }
}

/**
 * Shown when no tasks have loaded and the last try failed. Calm, in plain words, and it never
 * says "Nothing pending", because the wall does not know that. The wall tries again by itself.
 */
@Composable
internal fun LoadFailedState(reason: String, isAmbientMode: Boolean, onRefresh: () -> Unit) {
    val colors = LocalWallColors.current
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Couldn't load tasks.",
            style = MaterialTheme.typography.headlineMedium,
            color = colors.textPrimary,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "$reason It will try again soon.",
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textSecondary,
            textAlign = TextAlign.Center
        )
        if (!isAmbientMode) {
            Spacer(modifier = Modifier.height(48.dp))
            ActionPill(text = "Try now", onClick = onRefresh)
        }
    }
}

/** Shown when a search or filter chip is on and no task matches it. */
@Composable
internal fun NoMatchState() {
    val colors = LocalWallColors.current
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "No matching tasks.",
            style = MaterialTheme.typography.headlineMedium,
            color = colors.textPrimary,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Clear the search to see everything.",
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textSecondary
        )
    }
}

@Composable
internal fun ActionPill(text: String, onClick: () -> Unit, primary: Boolean = false) {
    val colors = LocalWallColors.current
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = CircleShape,
        color = if (primary) colors.accentPrimary else colors.surfaceCard.copy(alpha = 0.4f),
        border = if (primary) null else BorderStroke(1.dp, colors.rimGloss)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (primary) colors.onAccent else colors.textPrimary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
        )
    }
}
