package com.example.todowallapp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.RecurrenceFrequency
import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.ui.theme.WallAnimations
import java.time.DayOfWeek
import java.time.LocalDate

/** Quick-pick recurrence patterns shown in the first screen. */
private data class QuickPattern(
    val label: String,
    val rule: RecurrenceRule
)

private fun buildQuickPatterns(taskDueDate: LocalDate?): List<QuickPattern> {
    val dayOfWeek = (taskDueDate ?: LocalDate.now()).dayOfWeek.name
    val dayOfMonth = (taskDueDate ?: LocalDate.now()).dayOfMonth.toString()
    return listOf(
        QuickPattern("Every day", RecurrenceRule(RecurrenceFrequency.DAILY, 1, null)),
        QuickPattern("Every week", RecurrenceRule(RecurrenceFrequency.WEEKLY, 1, dayOfWeek)),
        QuickPattern("Every 2 weeks", RecurrenceRule(RecurrenceFrequency.WEEKLY, 2, dayOfWeek)),
        QuickPattern("Every month", RecurrenceRule(RecurrenceFrequency.MONTHLY, 1, dayOfMonth))
    )
}

enum class RecurrencePickerScreen { QUICK, CUSTOM }

/** Rows of the Custom screen, top to bottom. ANCHOR is absent for daily rules. */
enum class RecurrenceCustomRow { FREQUENCY, INTERVAL, ANCHOR, SAVE, BACK }

/**
 * Picker state hoisted out of the overlay so the wall's key handler can drive it
 * with the encoder's three inputs (rotate one way, rotate the other, click),
 * while touch callbacks in the overlay mutate the same object.
 *
 * Quick screen rows: the quick patterns, then Custom, then Cancel.
 * Custom screen rows: Repeat, Every, On (weekly and monthly only), Save, Back.
 * Clicking a field row toggles "adjust" mode, where rotating changes its value.
 */
class RecurrencePickerState {
    var screen by mutableStateOf(RecurrencePickerScreen.QUICK)
        private set
    var quickIndex by mutableIntStateOf(0)
        private set
    var customIndex by mutableIntStateOf(0)
        private set
    var adjusting by mutableStateOf(false)
        private set

    var frequency by mutableStateOf(RecurrenceFrequency.WEEKLY)
        private set
    var interval by mutableIntStateOf(1)
        private set
    var anchorDay by mutableStateOf(LocalDate.now().dayOfWeek)
        private set
    var anchorDayOfMonth by mutableIntStateOf(LocalDate.now().dayOfMonth)
        private set

    private var quickRules: List<RecurrenceRule> = buildQuickPatterns(null).map { it.rule }

    /** Number of quick rows: patterns + Custom + Cancel. */
    private val quickRowCount: Int get() = quickRules.size + 2

    val customRows: List<RecurrenceCustomRow>
        get() = if (frequency == RecurrenceFrequency.DAILY) {
            listOf(
                RecurrenceCustomRow.FREQUENCY,
                RecurrenceCustomRow.INTERVAL,
                RecurrenceCustomRow.SAVE,
                RecurrenceCustomRow.BACK
            )
        } else {
            RecurrenceCustomRow.entries.toList()
        }

    val focusedCustomRow: RecurrenceCustomRow
        get() = customRows.getOrElse(customIndex) { RecurrenceCustomRow.BACK }

    /** Call every time the picker opens, so it starts fresh for the chosen task. */
    fun reset(currentRule: RecurrenceRule?, taskDueDate: LocalDate?) {
        quickRules = buildQuickPatterns(taskDueDate).map { it.rule }
        screen = RecurrencePickerScreen.QUICK
        quickIndex = 0
        customIndex = 0
        adjusting = false
        frequency = currentRule?.frequency ?: RecurrenceFrequency.WEEKLY
        interval = currentRule?.interval ?: 1
        anchorDay = currentRule?.anchor?.let { runCatching { DayOfWeek.valueOf(it) }.getOrNull() }
            ?: LocalDate.now().dayOfWeek
        anchorDayOfMonth = currentRule?.anchor?.toIntOrNull() ?: LocalDate.now().dayOfMonth
    }

    fun openCustom() {
        screen = RecurrencePickerScreen.CUSTOM
        customIndex = 0
        adjusting = false
    }

    fun backToQuick() {
        screen = RecurrencePickerScreen.QUICK
        quickIndex = quickRules.size // land back on the Custom row
        adjusting = false
    }

    /** Touch path: a tap on a field's arrows focuses that row and steps its value. */
    fun stepField(row: RecurrenceCustomRow, delta: Int) {
        val index = customRows.indexOf(row)
        if (index >= 0) customIndex = index
        adjusting = false
        applyStep(row, delta)
    }

    fun buildCustomRule(): RecurrenceRule {
        val anchor = when (frequency) {
            RecurrenceFrequency.WEEKLY -> anchorDay.name
            RecurrenceFrequency.MONTHLY -> anchorDayOfMonth.toString()
            RecurrenceFrequency.DAILY -> null
        }
        return RecurrenceRule(frequency, interval, anchor)
    }

    /**
     * Encoder rotation. [delta] is +1 for "next" (down the list) and -1 for "previous".
     * In adjust mode it steps the focused field's value instead of moving focus.
     */
    fun rotate(delta: Int) {
        when (screen) {
            RecurrencePickerScreen.QUICK -> {
                quickIndex = (quickIndex + delta).coerceIn(0, quickRowCount - 1)
            }
            RecurrencePickerScreen.CUSTOM -> {
                if (adjusting) {
                    applyStep(focusedCustomRow, delta)
                } else {
                    customIndex = (customIndex + delta).coerceIn(0, customRows.size - 1)
                }
            }
        }
    }

    /** Encoder click: activates the focused row exactly as a tap would. */
    fun click(onSelectRule: (RecurrenceRule) -> Unit, onDismiss: () -> Unit) {
        when (screen) {
            RecurrencePickerScreen.QUICK -> {
                val rule = quickRules.getOrNull(quickIndex)
                when {
                    rule != null -> onSelectRule(rule)
                    quickIndex == quickRules.size -> openCustom()
                    else -> onDismiss() // Cancel
                }
            }
            RecurrencePickerScreen.CUSTOM -> {
                when (focusedCustomRow) {
                    RecurrenceCustomRow.FREQUENCY,
                    RecurrenceCustomRow.INTERVAL,
                    RecurrenceCustomRow.ANCHOR -> adjusting = !adjusting
                    RecurrenceCustomRow.SAVE -> onSelectRule(buildCustomRule())
                    RecurrenceCustomRow.BACK -> backToQuick()
                }
            }
        }
    }

    private fun applyStep(row: RecurrenceCustomRow, delta: Int) {
        val up = delta > 0
        when (row) {
            RecurrenceCustomRow.FREQUENCY -> {
                frequency = if (up) {
                    when (frequency) {
                        RecurrenceFrequency.DAILY -> RecurrenceFrequency.WEEKLY
                        RecurrenceFrequency.WEEKLY -> RecurrenceFrequency.MONTHLY
                        RecurrenceFrequency.MONTHLY -> RecurrenceFrequency.DAILY
                    }
                } else {
                    when (frequency) {
                        RecurrenceFrequency.DAILY -> RecurrenceFrequency.MONTHLY
                        RecurrenceFrequency.WEEKLY -> RecurrenceFrequency.DAILY
                        RecurrenceFrequency.MONTHLY -> RecurrenceFrequency.WEEKLY
                    }
                }
            }
            RecurrenceCustomRow.INTERVAL -> {
                interval = if (up) (interval + 1).coerceAtMost(12) else (interval - 1).coerceAtLeast(1)
            }
            RecurrenceCustomRow.ANCHOR -> when (frequency) {
                RecurrenceFrequency.WEEKLY -> {
                    anchorDay = DayOfWeek.entries[(anchorDay.ordinal + if (up) 1 else 6) % 7]
                }
                RecurrenceFrequency.MONTHLY -> {
                    anchorDayOfMonth = if (up) {
                        (anchorDayOfMonth % 31) + 1
                    } else {
                        if (anchorDayOfMonth == 1) 31 else anchorDayOfMonth - 1
                    }
                }
                RecurrenceFrequency.DAILY -> Unit
            }
            RecurrenceCustomRow.SAVE, RecurrenceCustomRow.BACK -> Unit
        }
        // A frequency change can drop the ANCHOR row; keep focus in range.
        customIndex = customIndex.coerceIn(0, customRows.size - 1)
    }
}

@Composable
fun RecurrencePickerOverlay(
    visible: Boolean,
    currentRule: RecurrenceRule?,
    taskDueDate: LocalDate?,
    state: RecurrencePickerState,
    onSelectRule: (RecurrenceRule) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!visible) return

    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.large

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.scrim)
            .clickable(onClick = onDismiss)
    ) {
        Column(
            modifier = modifier
                .align(Alignment.Center)
                .widthIn(min = 280.dp, max = 420.dp)
                .background(colors.surfaceElevated, shape)
                .border(1.dp, colors.borderColor, shape)
                .semantics { dialog() }
                .padding(Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            when (state.screen) {
                RecurrencePickerScreen.QUICK -> QuickPickerContent(
                    taskDueDate = taskDueDate,
                    currentRule = currentRule,
                    selectedIndex = state.quickIndex,
                    onSelectRule = onSelectRule,
                    onCustom = { state.openCustom() },
                    onDismiss = onDismiss
                )
                RecurrencePickerScreen.CUSTOM -> CustomPickerContent(
                    state = state,
                    onSelectRule = onSelectRule
                )
            }
        }
    }
}

@Composable
private fun QuickPickerContent(
    taskDueDate: LocalDate?,
    currentRule: RecurrenceRule?,
    selectedIndex: Int,
    onSelectRule: (RecurrenceRule) -> Unit,
    onCustom: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalWallColors.current
    val patterns = remember(taskDueDate) { buildQuickPatterns(taskDueDate) }

    Text(
        text = if (currentRule != null) "Edit recurrence" else "Set recurrence",
        style = MaterialTheme.typography.titleMedium,
        color = colors.textPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.s)
    )
    HorizontalDivider(color = colors.dividerColor)

    patterns.forEachIndexed { index, pattern ->
        val isSelected = selectedIndex == index
        val isCurrent = currentRule == pattern.rule
        PickerItem(
            label = pattern.label,
            isSelected = isSelected,
            isCurrent = isCurrent,
            onClick = { onSelectRule(pattern.rule) }
        )
    }

    HorizontalDivider(
        color = colors.dividerColor,
        modifier = Modifier.padding(vertical = Spacing.xs)
    )

    PickerItem(
        label = "Custom…",
        isSelected = selectedIndex == patterns.size,
        isCurrent = false,
        onClick = onCustom
    )

    HorizontalDivider(
        color = colors.dividerColor,
        modifier = Modifier.padding(vertical = Spacing.xs)
    )

    PickerItem(
        label = "Cancel",
        isSelected = selectedIndex == patterns.size + 1,
        isCurrent = false,
        onClick = onDismiss
    )
}

@Composable
private fun CustomPickerContent(
    state: RecurrencePickerState,
    onSelectRule: (RecurrenceRule) -> Unit
) {
    val colors = LocalWallColors.current
    val focused = state.focusedCustomRow
    val frequency = state.frequency

    Text(
        text = "Custom recurrence",
        style = MaterialTheme.typography.titleMedium,
        color = colors.textPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.s)
    )
    HorizontalDivider(color = colors.dividerColor)

    Spacer(modifier = Modifier.height(Spacing.xs))

    // Frequency selector
    CustomField(
        label = "Repeat",
        value = frequency.name.lowercase().replaceFirstChar { it.uppercase() },
        isSelected = focused == RecurrenceCustomRow.FREQUENCY,
        isAdjusting = focused == RecurrenceCustomRow.FREQUENCY && state.adjusting,
        onCycleUp = { state.stepField(RecurrenceCustomRow.FREQUENCY, 1) },
        onCycleDown = { state.stepField(RecurrenceCustomRow.FREQUENCY, -1) }
    )

    // Interval selector
    CustomField(
        label = "Every",
        value = "${state.interval} ${frequencyUnit(frequency, state.interval)}",
        isSelected = focused == RecurrenceCustomRow.INTERVAL,
        isAdjusting = focused == RecurrenceCustomRow.INTERVAL && state.adjusting,
        onCycleUp = { state.stepField(RecurrenceCustomRow.INTERVAL, 1) },
        onCycleDown = { state.stepField(RecurrenceCustomRow.INTERVAL, -1) }
    )

    // Anchor selector (context-dependent)
    val anchorLabel = when (frequency) {
        RecurrenceFrequency.WEEKLY -> "On"
        RecurrenceFrequency.MONTHLY -> "On day"
        RecurrenceFrequency.DAILY -> null // no anchor needed
    }
    if (anchorLabel != null) {
        val anchorValue = if (frequency == RecurrenceFrequency.WEEKLY) {
            state.anchorDay.name.lowercase().replaceFirstChar { it.uppercase() }
        } else {
            "${state.anchorDayOfMonth}"
        }
        CustomField(
            label = anchorLabel,
            value = anchorValue,
            isSelected = focused == RecurrenceCustomRow.ANCHOR,
            isAdjusting = focused == RecurrenceCustomRow.ANCHOR && state.adjusting,
            onCycleUp = { state.stepField(RecurrenceCustomRow.ANCHOR, 1) },
            onCycleDown = { state.stepField(RecurrenceCustomRow.ANCHOR, -1) }
        )
    }

    Spacer(modifier = Modifier.height(Spacing.xs))
    HorizontalDivider(color = colors.dividerColor)

    // Save
    PickerItem(
        label = "Save",
        isSelected = focused == RecurrenceCustomRow.SAVE,
        isCurrent = false,
        onClick = { onSelectRule(state.buildCustomRule()) }
    )

    // Back
    PickerItem(
        label = "Back",
        isSelected = focused == RecurrenceCustomRow.BACK,
        isCurrent = false,
        onClick = { state.backToQuick() }
    )
}

@Composable
private fun PickerItem(
    label: String,
    isSelected: Boolean,
    isCurrent: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalWallColors.current
    val rowShape = MaterialTheme.shapes.medium
    val rowBackground by animateColorAsState(
        targetValue = if (isSelected) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent,
        animationSpec = tween(WallAnimations.SHORT),
        label = "pickerItemRow"
    )
    val rowBorder by animateColorAsState(
        targetValue = if (isSelected) colors.accentPrimary else Color.Transparent,
        animationSpec = tween(WallAnimations.SHORT),
        label = "pickerItemRowBorder"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(rowBackground)
            .border(1.dp, rowBorder, rowShape)
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = Spacing.m, vertical = Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (isCurrent) {
            Text(
                text = "✓",
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary
            )
        }
    }
}

/**
 * A stepper row. Focus uses the same tinted background as [PickerItem]; adjust mode
 * paints the value and its arrows in the accent colour, so it is clear that rotating
 * now changes the value rather than moving between rows.
 */
@Composable
private fun CustomField(
    label: String,
    value: String,
    isSelected: Boolean,
    isAdjusting: Boolean,
    onCycleUp: () -> Unit,
    onCycleDown: () -> Unit
) {
    val colors = LocalWallColors.current
    val rowShape = MaterialTheme.shapes.medium
    val rowBackground by animateColorAsState(
        targetValue = if (isSelected) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent,
        animationSpec = tween(WallAnimations.SHORT),
        label = "customFieldRow"
    )
    val rowBorder by animateColorAsState(
        targetValue = if (isSelected) colors.accentPrimary else Color.Transparent,
        animationSpec = tween(WallAnimations.SHORT),
        label = "customFieldRowBorder"
    )
    val valueColor = if (isAdjusting) colors.accentPrimary else colors.textPrimary
    val arrowColor = if (isAdjusting) colors.accentPrimary else colors.textSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(rowBackground)
            .border(1.dp, rowBorder, rowShape)
            .heightIn(min = 48.dp)
            .padding(horizontal = Spacing.m, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isSelected) colors.textPrimary else colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s)
        ) {
            Text(
                text = "◀",
                style = MaterialTheme.typography.bodyMedium,
                color = arrowColor,
                modifier = Modifier.clickable(onClick = onCycleDown)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "▶",
                style = MaterialTheme.typography.bodyMedium,
                color = arrowColor,
                modifier = Modifier.clickable(onClick = onCycleUp)
            )
        }
    }
}

private fun frequencyUnit(frequency: RecurrenceFrequency, interval: Int): String = when (frequency) {
    RecurrenceFrequency.DAILY -> if (interval == 1) "day" else "days"
    RecurrenceFrequency.WEEKLY -> if (interval == 1) "week" else "weeks"
    RecurrenceFrequency.MONTHLY -> if (interval == 1) "month" else "months"
}
