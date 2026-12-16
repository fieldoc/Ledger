package com.example.todowallapp.ui.components

import androidx.compose.runtime.remember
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
import androidx.compose.ui.draw.drawWithCache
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
import com.example.todowallapp.ui.screens.weekDates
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
    weatherForecast: Map<LocalDate, WeatherCondition> = emptyMap(),
    /** False while encoder focus is in the header: the selected day gets a neutral outline, not the coral glow. */
    showFocus: Boolean = true
) {
    val today = LocalDate.now()
    // The Sunday-to-Saturday week that holds the selected date, so the dial always lands on a
    // drawn day and the view follows it across week boundaries.
    val days = remember(selectedDate) { weekDates(selectedDate) }
    val dims = rememberLayoutDimensions()
    val colors = LocalWallColors.current

    // Decide from the space actually given, not the device orientation: seven stacked rows need
    // a tall area. In a wide area each row would be about 50 dp, too short for one event chip,
    // so the days become seven side-by-side columns instead.
    BoxWithConstraints(modifier = modifier) {
        val useColumns = maxWidth > maxHeight

        val dayCard: @Composable (date: LocalDate, cardModifier: Modifier) -> Unit = { date, cardModifier ->
            val daysFromToday = date.toEpochDay() - today.toEpochDay()
            WeekDayCard(
                date = date,
                events = eventsForRange[date].orEmpty(),
                isToday = date == today,
                isTomorrow = date == today.plusDays(1),
                isSelected = date == selectedDate,
                showFocus = showFocus,
                isNearFuture = daysFromToday in 0L..2L, // today, tomorrow, day after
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
                days.forEach { date ->
                    dayCard(date, Modifier.weight(weekCardWeight(date.toEpochDay() - today.toEpochDay())))
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(dims.weekRowSpacing)
            ) {
                days.forEach { date ->
                    dayCard(date, Modifier.weight(weekCardWeight(date.toEpochDay() - today.toEpochDay())))
                }
            }
        }
    }
}

/**
 * Today gets more space, the next two days slightly more, every other day the baseline. Keyed on
 * the day, never on the selection, so turning the dial does not shift the layout.
 */
private fun weekCardWeight(daysFromToday: Long): Float = when (daysFromToday) {
    0L -> 1.4f
    1L -> 1.2f
    2L -> 1.1f
    else -> 1f
}

@Composable
private fun WeekDayCard(
    date: LocalDate,
    events: List<CalendarEvent>,
    isToday: Boolean,
    isTomorrow: Boolean,
    isSelected: Boolean,
    showFocus: Boolean,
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
                if (isSelected && showFocus) {
                    // The paint is built once per size, not on every draw.
                    Modifier.drawWithCache {
                        val paint = Paint().nativePaint.apply {
                            isAntiAlias = true
                            color = glowColor.copy(alpha = 0.25f).toArgb()
                            setShadowLayer(
                                16.dp.toPx(), 0f, 0f,
                                glowColor.copy(alpha = 0.35f).toArgb()
                            )
                        }
                        val cornerPx = 12.dp.toPx()
                        onDrawBehind {
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.drawRoundRect(
                                    0f, 0f, size.width, size.height,
                                    cornerPx, cornerPx,
                                    paint
                                )
                            }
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
                    width = when {
                        isSelected && showFocus -> 1.5.dp
                        isSelected -> 1.dp
                        else -> 0.5.dp
                    },
                    color = when {
                        isSelected && showFocus -> glowColor
                        // Quiet neutral selection while encoder focus is in the header.
                        isSelected -> colors.borderColor
                        else -> colors.borderColor.copy(alpha = 0.5f)
                    },
                    shape = cardShape
                )
                .clickable(onClick = onDaySelected)
        ) {
            // No left-edge bar: it was a leftover accent stripe that read as a dark band down
            // every card. Today is marked by its label and date badge.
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
        // Flush with the day name above it.
        Text(
            text = date.dayOfMonth.toString(),
            style = MaterialTheme.typography.titleSmall,
            color = colors.calendarTextMuted,
            maxLines = 1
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

    // Coral, and the light coral accentWarm, is kept for encoder focus, so every event bar is a
    // neutral at secondary-text strength. A promoted task still reads by its fill and weight.
    val barColor = colors.calendarTextSecondary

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

    // Coral, and the light coral accentWarm, is kept for encoder focus, so every event bar is a
    // neutral at secondary-text strength. A promoted task still reads by its fill and weight.
    val barColor = colors.calendarTextSecondary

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
