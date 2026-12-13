package com.example.todowallapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.nativePaint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.WeatherCondition
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.WallColors
import com.example.todowallapp.ui.utils.rememberLayoutDimensions
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val EventTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

@Composable
fun CalendarWeekView(
    eventsForRange: Map<LocalDate, List<CalendarEvent>>,
    selectedDate: LocalDate,
    onDaySelected: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    weatherForecast: Map<LocalDate, WeatherCondition> = emptyMap()
) {
    val today = LocalDate.now()
    val dims = rememberLayoutDimensions()
    val colors = LocalWallColors.current

    // Decide from the space actually given, not the device orientation: seven stacked rows need
    // a tall area. In a wide area each row would be about 50 dp, too short for one event chip,
    // so the days become seven side-by-side columns instead.
    BoxWithConstraints(modifier = modifier) {
        val useColumns = maxWidth > maxHeight

        val dayCard: @Composable (offset: Int, cardModifier: Modifier) -> Unit = { offset, cardModifier ->
            val date = today.plusDays(offset.toLong())
            WeekDayCard(
                date = date,
                events = eventsForRange[date].orEmpty(),
                isToday = date == today,
                isTomorrow = date == today.plusDays(1),
                isSelected = date == selectedDate,
                isNearFuture = offset <= 2, // today, tomorrow, day after
                weatherCondition = weatherForecast[date],
                colors = colors,
                onDaySelected = { onDaySelected(date) },
                isColumn = useColumns,
                modifier = cardModifier
            )
        }

        if (useColumns) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(dims.weekRowSpacing)
            ) {
                repeat(7) { offset ->
                    dayCard(offset, Modifier.weight(weekCardWeight(offset)))
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(dims.weekRowSpacing)
            ) {
                repeat(7) { offset ->
                    dayCard(offset, Modifier.weight(weekCardWeight(offset)))
                }
            }
        }
    }
}

/** Today gets more space, near-future slightly more, distant days baseline. */
private fun weekCardWeight(offset: Int): Float = when (offset) {
    0 -> 1.4f
    1 -> 1.2f
    2 -> 1.1f
    else -> 1f
}

@Composable
private fun WeekDayCard(
    date: LocalDate,
    events: List<CalendarEvent>,
    isToday: Boolean,
    isTomorrow: Boolean,
    isSelected: Boolean,
    isNearFuture: Boolean,
    weatherCondition: WeatherCondition?,
    colors: WallColors,
    onDaySelected: () -> Unit,
    modifier: Modifier = Modifier,
    /** True when the day is one of seven side-by-side columns (wide area), false for a stacked row. */
    isColumn: Boolean = false
) {
    val glowColor = colors.accentPrimary
    val weatherTint = weatherCondition?.tintColor(colors.isDark) ?: Color.Transparent
    val cardShape = MaterialTheme.shapes.medium

    // Today is marked by its label and TodayDateBadge, not a different card fill, so a weather
    // tint, today and the encoder glow stay three distinct things.
    val cardBackground = when {
        weatherTint != Color.Transparent -> weatherTint
        isNearFuture -> colors.surfaceCard.copy(alpha = 0.7f)
        else -> colors.surfaceExpanded.copy(alpha = 0.5f)
    }

    Box(
        modifier = modifier
            .then(if (isColumn) Modifier.fillMaxHeight() else Modifier.fillMaxWidth())
            .then(
                if (isSelected) {
                    Modifier.drawBehind {
                        drawIntoCanvas { canvas ->
                            val paint = Paint().nativePaint.apply {
                                isAntiAlias = true
                                color = glowColor.copy(alpha = 0.25f).toArgb()
                                setShadowLayer(
                                    16.dp.toPx(), 0f, 0f,
                                    glowColor.copy(alpha = 0.35f).toArgb()
                                )
                            }
                            canvas.nativeCanvas.drawRoundRect(
                                0f, 0f, size.width, size.height,
                                12.dp.toPx(), 12.dp.toPx(),
                                paint
                            )
                        }
                    }
                } else Modifier
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .clip(cardShape)
                .background(cardBackground, cardShape)
                .border(
                    width = if (isSelected) 1.5.dp else 0.5.dp,
                    color = if (isSelected) glowColor
                    else colors.borderColor.copy(alpha = 0.5f),
                    shape = cardShape
                )
                .clickable(onClick = onDaySelected)
        ) {
            // Left edge: a thin neutral divider. Today is marked by its label and date badge;
            // coral is reserved for the encoder glow.
            Box(
                modifier = Modifier
                    .width(if (isToday) 3.dp else 2.dp)
                    .fillMaxHeight()
                    .background(
                        if (isToday) colors.textPrimary.copy(alpha = 0.35f)
                        else colors.borderColor.copy(alpha = if (isNearFuture) 0.6f else 0.3f)
                    )
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(
                        start = if (isColumn) 8.dp else 14.dp,
                        end = if (isColumn) 8.dp else 14.dp,
                        top = 10.dp,
                        bottom = 8.dp
                    )
            ) {
                if (isColumn) {
                    ColumnDayContent(
                        date = date,
                        events = events,
                        isToday = isToday,
                        isTomorrow = isTomorrow,
                        weatherCondition = weatherCondition,
                        colors = colors
                    )
                } else {
                    RowDayContent(
                        date = date,
                        events = events,
                        isToday = isToday,
                        isTomorrow = isTomorrow,
                        isNearFuture = isNearFuture,
                        weatherCondition = weatherCondition,
                        colors = colors
                    )
                }
            }
        }
    }
}

/** Stacked-row layout (tall area): header across the top, a few event chips beneath. */
@Composable
private fun ColumnScope.RowDayContent(
    date: LocalDate,
    events: List<CalendarEvent>,
    isToday: Boolean,
    isTomorrow: Boolean,
    isNearFuture: Boolean,
    weatherCondition: WeatherCondition?,
    colors: WallColors
) {
    // Day header row — always at top
    DayHeader(
        date = date,
        isToday = isToday,
        isTomorrow = isTomorrow,
        eventCount = events.size,
        weatherCondition = weatherCondition,
        colors = colors
    )

    // Events fill remaining space
    if (events.isNotEmpty()) {
        Spacer(modifier = Modifier.height(6.dp))

        // Show up to 4 events for near-future, 3 for distant
        val maxEvents = if (isNearFuture) 4 else 3
        val displayEvents = events.take(maxEvents)
        val overflow = events.size - displayEvents.size

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            displayEvents.forEach { event ->
                WeekEventChip(
                    event = event,
                    isCompact = !isNearFuture,
                    colors = colors
                )
            }
            if (overflow > 0) {
                Text(
                    text = "+$overflow more",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.calendarTextMuted,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        }
    } else {
        // Empty day — push content up, show subtle hint
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = "No events",
            style = MaterialTheme.typography.labelSmall,
            color = colors.calendarTextMuted
        )
    }
}

/**
 * Side-by-side column layout (wide area): a compact two-line header on top, then as many event
 * chips as fit the column's real height, with a "+N more" line when some are left out.
 */
@Composable
private fun ColumnScope.ColumnDayContent(
    date: LocalDate,
    events: List<CalendarEvent>,
    isToday: Boolean,
    isTomorrow: Boolean,
    weatherCondition: WeatherCondition?,
    colors: WallColors
) {
    ColumnDayHeader(
        date = date,
        isToday = isToday,
        isTomorrow = isTomorrow,
        weatherCondition = weatherCondition,
        colors = colors
    )

    Spacer(modifier = Modifier.height(8.dp))

    if (events.isNotEmpty()) {
        FittedEventColumn(
            itemCount = events.size,
            spacing = 4.dp,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            item = { index -> WeekColumnEventChip(event = events[index], colors = colors) },
            overflow = { hidden ->
                Text(
                    text = "+$hidden more",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.calendarTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        )
    } else {
        Text(
            text = "No events",
            style = MaterialTheme.typography.labelSmall,
            color = colors.calendarTextMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun ColumnDayHeader(
    date: LocalDate,
    isToday: Boolean,
    isTomorrow: Boolean,
    weatherCondition: WeatherCondition?,
    colors: WallColors
) {
    // Line 1: day name, with the weather icon on the right
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = when {
                isToday -> "Today"
                isTomorrow -> "Tomorrow"
                else -> date.dayOfWeek.getDisplayName(
                    TextStyle.SHORT, LocalLocale.current.platformLocale
                )
            },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (isToday || isTomorrow) FontWeight.SemiBold
            else FontWeight.Normal,
            color = if (isToday || isTomorrow) colors.textPrimary else colors.calendarTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (weatherCondition != null &&
            weatherCondition != WeatherCondition.PARTLY_CLOUDY
        ) {
            WeatherIcon(
                condition = weatherCondition,
                tint = colors.calendarTextSecondary
            )
        }
    }

    // Line 2: date number (today in the quiet date badge)
    if (isToday) {
        TodayDateBadge(
            text = date.dayOfMonth.toString(),
            style = MaterialTheme.typography.titleSmall
        )
    } else {
        Text(
            text = date.dayOfMonth.toString(),
            style = MaterialTheme.typography.titleSmall,
            color = colors.calendarTextMuted,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
    }
}

/** Event chip for a narrow day column: time on one line, title on up to two beneath. */
@Composable
private fun WeekColumnEventChip(
    event: CalendarEvent,
    colors: WallColors
) {
    val timeLabel = when {
        event.isAllDay -> "All day"
        event.startDateTime != null ->
            event.startDateTime.format(EventTimeFormatter).lowercase()
        else -> null
    }

    // Coral is kept for encoder focus, so event bars use the structural warm colour.
    val barColor = when {
        event.isPromotedTask -> colors.accentWarm
        event.isAllDay -> colors.accentWarm.copy(alpha = 0.6f)
        else -> colors.calendarTextMuted.copy(alpha = 0.5f)
    }

    val chipBackground = when {
        event.isPromotedTask -> colors.surfaceExpanded
        else -> colors.surfaceBlack.copy(alpha = 0.4f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(MaterialTheme.shapes.small)
            .background(chipBackground, MaterialTheme.shapes.small)
    ) {
        // Left colour bar, as tall as the chip's text
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(barColor)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            if (timeLabel != null) {
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.calendarTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = event.displayTitle(),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (event.isPromotedTask) FontWeight.Medium
                else FontWeight.Normal
            )
        }
    }
}

@Composable
private fun DayHeader(
    date: LocalDate,
    isToday: Boolean,
    isTomorrow: Boolean,
    eventCount: Int,
    weatherCondition: WeatherCondition?,
    colors: WallColors
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Day name — today/tomorrow get full labels, others get full weekday name
            Text(
                text = when {
                    isToday -> "Today"
                    isTomorrow -> "Tomorrow"
                    else -> date.dayOfWeek.getDisplayName(
                        TextStyle.FULL, LocalLocale.current.platformLocale
                    )
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isToday || isTomorrow) FontWeight.SemiBold
                else FontWeight.Normal,
                color = if (isToday || isTomorrow) colors.textPrimary else colors.calendarTextSecondary
            )

            // Date number (today in the quiet date badge)
            if (isToday) {
                TodayDateBadge(
                    text = date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.titleSmall
                )
            } else {
                Text(
                    text = date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.calendarTextMuted
                )
            }

            // Weather icon
            if (weatherCondition != null &&
                weatherCondition != WeatherCondition.PARTLY_CLOUDY
            ) {
                WeatherIcon(
                    condition = weatherCondition,
                    tint = colors.calendarTextSecondary
                )
            }
        }

        // Event count for days that have events
        if (eventCount > 0) {
            Text(
                text = "$eventCount ${if (eventCount == 1) "event" else "events"}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.calendarTextMuted
            )
        }
    }
}

@Composable
private fun WeekEventChip(
    event: CalendarEvent,
    isCompact: Boolean,
    colors: WallColors
) {
    val timeLabel = when {
        event.isAllDay -> "All day"
        event.startDateTime != null ->
            event.startDateTime.format(EventTimeFormatter).lowercase()
        else -> null
    }

    // Coral is kept for encoder focus, so event bars use the structural warm colour.
    val barColor = when {
        event.isPromotedTask -> colors.accentWarm
        event.isAllDay -> colors.accentWarm.copy(alpha = 0.6f)
        else -> colors.calendarTextMuted.copy(alpha = 0.5f)
    }

    val chipBackground = when {
        event.isPromotedTask -> colors.surfaceExpanded
        else -> colors.surfaceBlack.copy(alpha = 0.4f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(chipBackground, MaterialTheme.shapes.small),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left color bar
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(if (isCompact) 28.dp else 36.dp)
                .background(barColor)
        )

        if (isCompact) {
            // Compact: time and title inline
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (timeLabel != null) {
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.calendarTextMuted
                    )
                }
                Text(
                    text = event.displayTitle(),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            // Full: time above title for better readability
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (timeLabel != null) {
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.calendarTextSecondary
                    )
                }
                Text(
                    text = event.displayTitle(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = if (event.isPromotedTask) FontWeight.Medium
                    else FontWeight.Normal
                )
            }
        }
    }
}
