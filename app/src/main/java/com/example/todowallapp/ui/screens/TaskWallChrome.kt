package com.example.todowallapp.ui.screens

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
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.ui.components.NextActionSpotlight
import com.example.todowallapp.ui.components.SpotlightTask
import com.example.todowallapp.ui.theme.WallAnimations
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
internal fun SyncIndicator() {
    val colors = LocalWallColors.current
    val transition = rememberInfiniteTransition(label = "syncPulse")
    val alpha by transition.animateFloat(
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
            .clip(CircleShape)
            .background(colors.accentPrimary.copy(alpha = 0.1f))
            .border(1.dp, colors.accentPrimary.copy(alpha = 0.2f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .alpha(alpha)
                .clip(CircleShape)
                .background(colors.accentPrimary)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Syncing",
            style = MaterialTheme.typography.labelSmall,
            color = colors.accentPrimary,
            fontWeight = FontWeight.Bold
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
        shape = RoundedCornerShape(16.dp),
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
    val colors = LocalWallColors.current
    val shape = RoundedCornerShape(16.dp)
    val interactionSource = remember { MutableInteractionSource() }

    val backgroundColor by animateColorAsState(
        targetValue = if (isFocused) colors.surfaceCard.copy(alpha = 0.6f) else colors.surfaceCard.copy(alpha = 0.2f),
        animationSpec = tween(WallAnimations.SHORT),
        label = "voiceBg"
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

@Composable
internal fun SettingsShortcutButton(isFocused: Boolean, onClick: () -> Unit) {
    val colors = LocalWallColors.current
    val shape = RoundedCornerShape(16.dp)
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

@Composable
internal fun QuietModeContent(spotlight: SpotlightTask?) {
    val colors = LocalWallColors.current

    // Live clock for quiet mode
    var currentTime by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            currentTime = LocalTime.now()
            delay(1000)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 100.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Large faint clock — barely visible ambient utility
        Text(
            text = currentTime.format(DateTimeFormatter.ofPattern("HH:mm")),
            style = MaterialTheme.typography.displaySmall.copy(
                fontWeight = FontWeight.Light,
                letterSpacing = 2.sp,
                fontSize = 32.sp
            ),
            color = colors.textFaint,
            modifier = Modifier.padding(bottom = 20.dp)
        )

        Spacer(modifier = Modifier.height(32.dp))

        if (spotlight != null) {
            NextActionSpotlight(spotlight = spotlight)
        } else {
            Text(
                text = "All clear.",
                style = MaterialTheme.typography.displaySmall,
                color = colors.textMuted,
                fontWeight = FontWeight.Light
            )
        }
    }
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
                .clip(CircleShape)
                .background(colors.surfaceCard.copy(alpha = 0.2f))
                .border(2.dp, colors.borderColor.copy(alpha = 0.1f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = colors.accentPrimary.copy(alpha = 0.3f),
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
                ActionPill(text = "Sync Now", onClick = onRefresh)
                ActionPill(text = "Add Task", onClick = onStartVoice, primary = true)
            }
        }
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
            color = if (primary) colors.surfaceBlack else colors.textPrimary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
        )
    }
}
