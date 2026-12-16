package com.example.todowallapp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.FilterDrama
import androidx.compose.material.icons.outlined.Thunderstorm
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.WeatherCondition
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.WallAnimations
import com.example.todowallapp.ui.theme.WallColors
import com.example.todowallapp.ui.utils.rememberLayoutDimensions
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters

/** Most event lines a month cell shows, even when a tall cell has room for more. */
private const val MONTH_MAX_EVENT_LINES = 3

// ---- Calendar text tokens, shared by the month, week and 3-day views ----
// The calendar page sits on surfaceBackground, the same as the tasks page (#F4EEEB light,
// #15110F dark). In light theme the theme's textMuted (#8F837E) is under 3:1 there and
// textSecondary (#6E625D) only 4.5:1 on the storm tint, so the calendar uses two darker warm
// greys. Dark theme keeps the theme tokens: textSecondary 9.4:1 and textMuted 5.8:1 on the page,
// at least 5.1:1 on every weather tint and 4.8:1 on surfaceCard.
private val CalendarLightTextSecondary = Color(0xFF574C47) // 7.2:1 on #F4EEEB, 6.3:1 on the storm tint
private val CalendarLightTextMuted = Color(0xFF645853)     // 6.0:1 on #F4EEEB, 5.2:1 on the storm tint

/** Secondary calendar text: at least 4.5:1 on the page and on every weather tint. */
internal val WallColors.calendarTextSecondary: Color
    get() = if (isDark) textSecondary else CalendarLightTextSecondary

/** Muted calendar text ("No events", "+N", other-month days): at least 4.5:1 everywhere. */
internal val WallColors.calendarTextMuted: Color
    get() = if (isDark) textMuted else CalendarLightTextMuted

/** An event with a blank title still needs something to read. */
internal fun CalendarEvent.displayTitle(): String = title.ifBlank { "(No title)" }

/** One monochrome icon style for every weather condition; tint it with a text colour. */
internal fun WeatherCondition.iconVector(): ImageVector = when (this) {
    WeatherCondition.CLEAR -> Icons.Outlined.WbSunny
    WeatherCondition.PARTLY_CLOUDY -> Icons.Outlined.FilterDrama
    WeatherCondition.CLOUDY -> Icons.Outlined.Cloud
    WeatherCondition.RAIN -> Icons.Outlined.WaterDrop
    WeatherCondition.SNOW -> Icons.Outlined.AcUnit
    WeatherCondition.STORM -> Icons.Outlined.Thunderstorm
}

@Composable
internal fun WeatherIcon(
    condition: WeatherCondition,
    tint: Color,
    modifier: Modifier = Modifier,
    // 20 dp: the old 16 dp icons were unreadable from across the room.
    size: Dp = 20.dp
) {
    Icon(
        imageVector = condition.iconVector(),
        contentDescription = condition.name.lowercase().replace('_', ' '),
        tint = tint,
        modifier = modifier.size(size)
    )
}

/**
 * The quiet "today" marker: the date number, bold, in a small blush pill (accentSubtle). Encoder
 * focus keeps the full coral border and glow, so today and focus can never be confused.
 * textPrimary on accentSubtle is 11.6:1 dark and 14.5:1 light.
 */
@Composable
internal fun TodayDateBadge(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier
) {
    val colors = LocalWallColors.current
    Box(
        modifier = modifier
            .background(colors.accentSubtle, CircleShape)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = style,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            maxLines = 1
        )
    }
}

@Composable
fun CalendarMonthView(
    displayMonth: LocalDate,
    selectedDate: LocalDate,
    /** False while encoder focus is in the header: the selected day gets a neutral outline, not coral. */
    showFocus: Boolean = true,
    eventsForRange: Map<LocalDate, List<CalendarEvent>>,
    onDaySelected: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    weatherForecast: Map<LocalDate, WeatherCondition> = emptyMap()
) {
    val colors = LocalWallColors.current
    val today = LocalDate.now()
    val firstDayOfMonth = remember(displayMonth) { displayMonth.withDayOfMonth(1) }
    val lastDayOfMonth = remember(firstDayOfMonth) { firstDayOfMonth.withDayOfMonth(firstDayOfMonth.lengthOfMonth()) }
    val gridStart = remember(firstDayOfMonth) {
        firstDayOfMonth.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
    }
    val gridEnd = remember(lastDayOfMonth) {
        lastDayOfMonth.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
    }
    val gridDays = remember(gridStart, gridEnd) {
        buildList {
            var date = gridStart
            while (!date.isAfter(gridEnd)) {
                add(date)
                date = date.plusDays(1)
            }
        }
    }

    // One stable callback for every cell, so a new lambda from the caller on each detent does not
    // recompose all 35 cells.
    val latestOnDaySelected = rememberUpdatedState(onDaySelected)
    val stableOnDaySelected = remember { { date: LocalDate -> latestOnDaySelected.value(date) } }
    val dims = rememberLayoutDimensions()
    val weekdayLabels = listOf("S", "M", "T", "W", "T", "F", "S")
    val month = firstDayOfMonth.month
    val year = firstDayOfMonth.year
    val weeks = remember(gridDays) { gridDays.chunked(7) }

    Column(modifier = modifier) {
        // Weekday labels — fixed height
        Row(modifier = Modifier.fillMaxWidth()) {
            weekdayLabels.forEach { label ->
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.calendarTextSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.size(dims.monthLabelGridGap))

        // Grid — fills all remaining vertical space
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(dims.monthWeekRowSpacing)
        ) {
            weeks.forEach { week ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    week.forEach { date ->
                        CalendarDayCell(
                            date = date,
                            isCurrentMonth = date.month == month && date.year == year,
                            isSelected = date == selectedDate,
                            showFocus = showFocus,
                            isToday = date == today,
                            events = eventsForRange[date].orEmpty(),
                            weatherTint = weatherForecast[date]?.tintColor(colors.isDark) ?: Color.Transparent,
                            onDaySelected = stableOnDaySelected,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDayCell(
    date: LocalDate,
    isCurrentMonth: Boolean,
    isSelected: Boolean,
    isToday: Boolean,
    events: List<CalendarEvent>,
    onDaySelected: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    weatherTint: Color = Color.Transparent,
    showFocus: Boolean = true
) {
    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.small

    // Today no longer fills or outlines the cell; it is marked by TodayDateBadge on the number.
    // The coral border is for the encoder-selected day only, and only while the encoder is in
    // the grid. With focus in the header the selected day keeps a quiet neutral outline.
    val backgroundColor = animateColorAsState(
        targetValue = if (weatherTint != Color.Transparent) weatherTint else colors.surfaceCard.copy(alpha = 0f),
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM),
        label = "calendarDayBackground"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isSelected && showFocus -> colors.accentPrimary
            isSelected -> colors.borderColor
            else -> colors.surfaceCard.copy(alpha = 0f)
        },
        animationSpec = tween(durationMillis = WallAnimations.SHORT),
        label = "calendarDayBorder"
    )
    val glowProgress = animateFloatAsState(
        targetValue = if (isSelected && showFocus) 1f else 0f,
        animationSpec = tween(durationMillis = WallAnimations.MEDIUM, easing = FocusGlowEasing),
        label = "focusGlow"
    )
    val dayNumberColor by animateColorAsState(
        targetValue = if (isCurrentMonth) colors.textPrimary else colors.calendarTextMuted,
        animationSpec = tween(durationMillis = WallAnimations.SHORT),
        label = "calendarDayNumberColor"
    )

    Box(
        modifier = modifier
            .padding(2.dp)
            // The same coral glow and 2 dp coral edge as a focused task card or header button.
            .monthCellFocusGlow(progress = glowProgress, color = colors.accentPrimary, isDark = colors.isDark)
            // The fill colour is read when drawn, so a weather tint fading in does not recompose
            // the cell on every frame.
            .drawWithCache {
                val outlinePath = Path().apply {
                    when (val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)) {
                        is Outline.Rectangle -> addRect(outline.rect)
                        is Outline.Rounded -> addRoundRect(outline.roundRect)
                        is Outline.Generic -> addPath(outline.path)
                    }
                }
                onDrawBehind {
                    val fill = backgroundColor.value
                    if (fill.alpha > 0f) drawPath(outlinePath, fill)
                }
            }
            .border(if (isSelected && showFocus) 2.dp else 1.dp, borderColor, shape)
            .clickable { onDaySelected(date) }
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.Start
        ) {
            // Day number, always top-left whether or not the day has events
            if (isToday) {
                TodayDateBadge(
                    text = date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.labelMedium
                )
            } else {
                Text(
                    text = date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = dayNumberColor,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }

            if (events.isNotEmpty()) {
                Spacer(modifier = Modifier.height(3.dp))

                // Show event titles as small lines — much more useful than dots. How many fit
                // is measured from the real cell height (six-week months in landscape leave far
                // less room than portrait), capped at three so portrait looks as before.
                FittedEventColumn(
                    itemCount = events.size,
                    maxItems = MONTH_MAX_EVENT_LINES,
                    spacing = 1.dp,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    item = { index -> MonthEventLine(event = events[index], colors = colors) },
                    overflow = { hidden ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 1.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = "+$hidden",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.calendarTextMuted,
                                maxLines = 1
                            )
                        }
                    },
                    nothingFits = { total -> MonthEventCount(count = total, colors = colors) }
                )
            }
        }
    }
}

/** Rings in the focus glow. Keep the same as the glow in SharedTaskPrimitives.kt. */
private const val MONTH_GLOW_RINGS = 8

/**
 * The same coral glow as wallFocusGlow (8 dp reach, 8 dp corners), without `composed`, with its
 * fade read when drawn. The cell owns the animation, so there is no per-modifier composition scope.
 */
private fun Modifier.monthCellFocusGlow(
    progress: State<Float>,
    color: Color,
    isDark: Boolean
): Modifier = drawBehind {
    val value = progress.value
    if (value <= 0f) return@drawBehind
    val peakAlpha = if (isDark) 0.26f else 0.45f
    val spreadPx = 8.dp.toPx()
    val ringWidth = spreadPx / MONTH_GLOW_RINGS
    val baseRadius = 8.dp.toPx()
    val ringStroke = Stroke(width = ringWidth)
    for (ring in 0 until MONTH_GLOW_RINGS) {
        val outset = ringWidth * (ring + 0.5f)
        val falloff = 1f - ring.toFloat() / MONTH_GLOW_RINGS
        val radius = baseRadius + outset
        drawRoundRect(
            color = color.copy(alpha = peakAlpha * value * falloff * falloff),
            topLeft = Offset(-outset, -outset),
            size = Size(size.width + outset * 2f, size.height + outset * 2f),
            cornerRadius = CornerRadius(radius, radius),
            style = ringStroke
        )
    }
}

@Composable
private fun MonthEventLine(
    event: CalendarEvent,
    colors: WallColors
) {
    val barColor = eventDotColor(event = event, colors = colors)
    val lineShape = MaterialTheme.shapes.extraSmall

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(lineShape)
            .background(colors.surfaceBlack.copy(alpha = 0.35f), lineShape),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Thin color indicator bar
        Box(
            modifier = Modifier
                .width(2.dp)
                .height(14.dp)
                .background(barColor)
        )
        Text(
            text = event.displayTitle(),
            style = MaterialTheme.typography.labelSmall,
            color = colors.calendarTextSecondary,
            // A scheduled task reads by weight; coral and its light form are kept for focus.
            fontWeight = if (event.isPromotedTask) FontWeight.Medium else null,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
        )
    }
}

/** Shown in place of event lines when a cell is too short for even one line plus "+N". */
@Composable
private fun MonthEventCount(
    count: Int,
    colors: WallColors
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(4.dp)
                .background(colors.calendarTextMuted, CircleShape)
        )
        Spacer(modifier = Modifier.width(3.dp))
        Text(
            text = "$count",
            style = MaterialTheme.typography.labelSmall,
            color = colors.calendarTextMuted,
            maxLines = 1
        )
    }
}

private enum class FittedSlot { OverflowProbe, Overflow, NothingFits }

/**
 * Stacks rows top to bottom and shows only the rows that fit whole in the height it is given,
 * so a row is never drawn half cut off. When rows are left out, room is kept at the bottom for
 * [overflow], which is told how many were hidden. If not even one row fits alongside the
 * overflow line, [nothingFits] (or [overflow] when that is null) is shown alone, and only if it
 * fits too.
 *
 * Row heights are measured, not assumed, so this stays right with any font size or cell size.
 *
 * @param maxItems an upper limit on rows shown even when more would fit.
 */
@Composable
internal fun FittedEventColumn(
    itemCount: Int,
    spacing: Dp,
    modifier: Modifier = Modifier,
    maxItems: Int = Int.MAX_VALUE,
    item: @Composable (index: Int) -> Unit,
    overflow: @Composable (hiddenCount: Int) -> Unit,
    nothingFits: (@Composable (totalCount: Int) -> Unit)? = null
) {
    SubcomposeLayout(modifier) { constraints ->
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val spacingPx = spacing.roundToPx()
        val maxHeight = constraints.maxHeight
        val candidateCount = minOf(itemCount, maxItems).coerceAtLeast(0)

        val rows: List<List<Placeable>> = (0 until candidateCount).map { index ->
            subcompose(index) { item(index) }.map { it.measure(childConstraints) }
        }
        val rowHeights = rows.map { placeables -> placeables.sumOf { it.height } }

        fun stackHeight(count: Int): Int =
            if (count <= 0) 0 else rowHeights.take(count).sum() + spacingPx * (count - 1)

        var shown = candidateCount
        var trailing: List<Placeable> = emptyList()
        val allFit = candidateCount == itemCount && stackHeight(candidateCount) <= maxHeight
        if (!allFit) {
            // "+N" is about the same height whatever N is; measure it once to plan the space.
            val overflowHeight = subcompose(FittedSlot.OverflowProbe) { overflow(itemCount) }
                .sumOf { it.measure(childConstraints).height }
            while (shown > 0 && stackHeight(shown) + spacingPx + overflowHeight > maxHeight) {
                shown--
            }
            if (shown > 0) {
                val hidden = itemCount - shown
                trailing = subcompose(FittedSlot.Overflow) { overflow(hidden) }
                    .map { it.measure(childConstraints) }
            } else {
                val fallback = nothingFits
                val alone = if (fallback != null) {
                    subcompose(FittedSlot.NothingFits) { fallback(itemCount) }
                } else {
                    subcompose(FittedSlot.Overflow) { overflow(itemCount) }
                }.map { it.measure(childConstraints) }
                if (alone.sumOf { it.height } <= maxHeight) trailing = alone
            }
        }

        val trailingHeight = trailing.sumOf { it.height }
        val contentHeight = stackHeight(shown) +
            if (trailing.isEmpty()) 0 else (if (shown > 0) spacingPx else 0) + trailingHeight
        val width = if (constraints.maxWidth != Constraints.Infinity) {
            constraints.maxWidth
        } else {
            (rows.take(shown).flatten() + trailing).maxOfOrNull { it.width } ?: constraints.minWidth
        }

        layout(width, contentHeight.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            var y = 0
            rows.take(shown).forEachIndexed { index, placeables ->
                if (index > 0) y += spacingPx
                placeables.forEach { placeable ->
                    placeable.placeRelative(0, y)
                    y += placeable.height
                }
            }
            if (trailing.isNotEmpty()) {
                if (shown > 0) y += spacingPx
                trailing.forEach { placeable ->
                    placeable.placeRelative(0, y)
                    y += placeable.height
                }
            }
        }
    }
}

private fun eventDotColor(event: CalendarEvent, colors: WallColors): Color {
    val now = LocalDateTime.now()
    val isOverdue = event.isPromotedTask && (
        event.startDateTime?.isBefore(now) == true ||
        event.allDayStartDate?.isBefore(LocalDate.now()) == true
    )
    return when {
        // Amber marks an overdue promoted task. Coral, and the light coral accentWarm, is kept
        // for encoder focus, so every other bar is a neutral at secondary-text strength.
        isOverdue -> colors.urgencyOverdue
        else -> colors.calendarTextSecondary
    }
}
