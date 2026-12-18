package com.example.todowallapp.ui.components

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.mutableIntStateOf
import com.example.todowallapp.ui.theme.LocalWallColors

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.todowallapp.ui.theme.LedgerTheme
import com.example.todowallapp.ui.theme.WallAnimations
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

@Composable
fun ClockHeader(
    modifier: Modifier = Modifier,
    isAmbientMode: Boolean = false,
    isOnline: Boolean = true,
    lastSyncTime: LocalDateTime? = null,
    lastSyncSuccess: Boolean? = null,
    onSyncClick: (() -> Unit)? = null,
    // How many minutes old the data may be before the dimmed wall says so (see staleAfterMinutes).
    staleAfterMinutes: Int = STALE_AFTER_MINUTES,
    // Narrow screens (the wall in portrait): short date, and the sync line drops to its dot,
    // so the clock gives way before anything beside it wraps or overlaps.
    compact: Boolean = false
) {
    var currentTime by remember {
        mutableStateOf(LocalDateTime.now().withSecond(0).withNano(0))
    }
    val colors = LocalWallColors.current

    LaunchedEffect(Unit) {
        while (true) {
            // Sleep to the next minute boundary instead of waking every second to find nothing new.
            delay((60_000L - System.currentTimeMillis() % 60_000L).coerceAtLeast(1L))
            val now = LocalDateTime.now()
            val truncated = now.withSecond(0).withNano(0)
            if (truncated != currentTime) {
                currentTime = truncated
            }
        }
    }

    var syncTextTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(lastSyncTime) {
        if (lastSyncTime == null) {
            syncTextTick = 0L
            return@LaunchedEffect
        }
        while (true) {
            delay(30_000)
            syncTextTick++
        }
    }

    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    // The longest date that fits whole, never cut with an ellipsis: "Saturday, December 12",
    // then "Saturday, Dec 12", "Sat, Dec 12" and "Dec 12". Each overflow steps down one format;
    // a new day or a new screen width starts again from the longest.
    val dateFormatters = remember(compact) {
        val patterns = if (compact) {
            listOf("EEE, MMM d", "MMM d")
        } else {
            listOf("EEEE, MMMM d", "EEEE, MMM d", "EEE, MMM d", "MMM d")
        }
        patterns.map { DateTimeFormatter.ofPattern(it, Locale.getDefault()) }
    }
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    var dateFormatIndex by remember(compact, screenWidthDp, currentTime.toLocalDate()) {
        mutableIntStateOf(0)
    }
    val isLastDateFormat = dateFormatIndex >= dateFormatters.lastIndex

    val minutesSinceSync = lastSyncTime?.let {
        // Read so the "Synced Nm ago" text recomposes on each 30 s tick.
        @Suppress("UNUSED_EXPRESSION")
        syncTextTick
        ChronoUnit.MINUTES.between(it, currentTime)
    }

    val syncFailed = lastSyncSuccess == false
    val syncText = syncStatusText(minutesSinceSync, lastSyncSuccess)
    // The dimmed wall's one line about old data. Only when the last sync failed or the data is
    // older than staleAfterMinutes; otherwise the quiet header stays as bare as before.
    val quietLine = if (isAmbientMode) {
        quietStaleLine(lastSyncTime, lastSyncSuccess, currentTime, staleAfterMinutes)
    } else null

    val syncTextColor by animateColorAsState(
        targetValue = when {
            minutesSinceSync == null -> if (syncFailed) colors.urgencyDueToday else colors.textMuted
            syncFailed && minutesSinceSync < 30 -> colors.urgencyDueToday
            minutesSinceSync < 10 -> colors.textMuted
            minutesSinceSync < 30 -> colors.urgencyDueSoon
            minutesSinceSync < 60 -> colors.urgencyDueToday
            else -> colors.urgencyOverdue
        },
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM),
        label = "syncStalenessColor"
    )

    Row(
        modifier = modifier
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Time & Date Tile
        HeaderBentoTile(isAmbientMode = isAmbientMode, compact = compact) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = currentTime.format(timeFormatter),
                    // Tabular figures: every digit the same width, so the pill does not change
                    // width (and shift the header) as the minutes tick over.
                    style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                    color = if (isAmbientMode) colors.ambientText else colors.textPrimary,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(if (compact) 10.dp else 16.dp))
                Column {
                    Text(
                        text = currentTime.format(
                            dateFormatters[dateFormatIndex.coerceAtMost(dateFormatters.lastIndex)]
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isAmbientMode) colors.ambientText.copy(alpha = 0.7f) else colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = if (isLastDateFormat) TextOverflow.Ellipsis else TextOverflow.Clip,
                        onTextLayout = { result ->
                            if (result.didOverflowWidth && !isLastDateFormat) dateFormatIndex++
                        }
                    )
                    if (quietLine != null) {
                        Text(
                            text = quietLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.ambientText.copy(alpha = 0.7f),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!isAmbientMode && syncText != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .semantics { contentDescription = syncText }
                                .then(if (onSyncClick != null) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onSyncClick
                                )
                            } else Modifier)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(
                                        if (isOnline && !syncFailed) colors.connectivityOnline else colors.urgencyOverdue,
                                        CircleShape
                                    )
                            )
                            if (!compact) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = syncText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = syncTextColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!isAmbientMode && !isOnline) {
            HeaderBentoTile(
                isAmbientMode = false,
                containerColor = colors.urgencyOverdue.copy(alpha = 0.1f)
            ) {
                Text(
                    text = "OFFLINE",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.urgencyOverdue,
                    fontWeight = FontWeight.Black
                )
            }
        }
    }
}

@Composable
private fun HeaderBentoTile(
    isAmbientMode: Boolean,
    containerColor: Color? = null,
    compact: Boolean = false,
    content: @Composable () -> Unit
) {
    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.large

    Box(
        modifier = Modifier
            .then(
                if (isAmbientMode) Modifier else Modifier
                    .background(containerColor ?: colors.surfaceCard.copy(alpha = 0.4f), shape)
                    .border(1.dp, colors.rimGloss, shape)
            )
            .padding(horizontal = if (compact) 14.dp else 20.dp, vertical = 12.dp)
    ) {
        content()
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A)
@Composable
private fun ClockHeaderPreview() {
    LedgerTheme {
        Column {
            ClockHeader(
                isAmbientMode = false,
                isOnline = true,
                lastSyncTime = LocalDateTime.now().minusMinutes(3),
                lastSyncSuccess = true
            )
            Spacer(modifier = Modifier.height(32.dp))
            ClockHeader(
                isAmbientMode = true,
                isOnline = false,
                lastSyncTime = LocalDateTime.now().minusHours(2),
                lastSyncSuccess = false
            )
            Spacer(modifier = Modifier.height(32.dp))
            ClockHeader(
                isAmbientMode = false,
                isOnline = true,
                lastSyncTime = null,
                lastSyncSuccess = null
            )
        }
    }
}
