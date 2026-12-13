package com.example.todowallapp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.TaskFilter
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.ui.theme.WallAnimations

private val filterLabels = mapOf(
    TaskFilter.OVERDUE to "Overdue",
    TaskFilter.DUE_TODAY to "Due today",
    TaskFilter.DUE_THIS_WEEK to "Due this week",
    TaskFilter.HIGH_PRIORITY to "High priority",
    TaskFilter.RECURRING to "Recurring"
)

/**
 * Row indices shared by the overlay and the wall's encoder handler, so both agree on
 * which row is focused. Typing a query needs a keyboard the encoder does not have, so
 * the encoder works through these rows only.
 */
object SearchFilterRows {
    const val VOICE = 0
    /** Clear All sits after the filters and only shows when a filter or search is active. */
    val CLEAR_ALL: Int get() = TaskFilter.entries.size + 1
    /** Done is always last and closes the overlay without changing anything. */
    val DONE: Int get() = TaskFilter.entries.size + 2

    /** Encoder order, top to bottom. */
    fun order(showClearAll: Boolean): List<Int> = buildList {
        add(VOICE)
        TaskFilter.entries.indices.forEach { add(it + 1) }
        if (showClearAll) add(CLEAR_ALL)
        add(DONE)
    }

    /** The filter a row index stands for, or null for the non-filter rows. */
    fun filterAt(index: Int): TaskFilter? =
        if (index >= 1) TaskFilter.entries.getOrNull(index - 1) else null
}

@Composable
fun SearchFilterOverlay(
    visible: Boolean,
    activeFilters: Set<TaskFilter>,
    selectedIndex: Int,
    hasActiveSearch: Boolean,
    onVoiceSearch: () -> Unit,
    onToggleFilter: (TaskFilter) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!visible) return

    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.large

    // Items: Voice Search, the filters, Clear All (only when something is active), Done.
    val showClearAll = activeFilters.isNotEmpty() || hasActiveSearch
    val clearAllIndex = SearchFilterRows.CLEAR_ALL
    val doneIndex = SearchFilterRows.DONE

    // One requester per row index so encoder focus scrolls the focused row into view
    // when the card is taller than the window.
    val rowRequesters = remember { List(doneIndex + 1) { BringIntoViewRequester() } }
    LaunchedEffect(selectedIndex) {
        rowRequesters.getOrNull(selectedIndex)?.bringIntoView()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.scrim)
            .clickable(onClick = onDismiss)
    ) {
        Column(
            modifier = modifier
                .align(Alignment.Center)
                .widthIn(min = 280.dp, max = 420.dp)
                .heightIn(max = maxHeight * 0.9f)
                .background(colors.surfaceElevated, shape)
                .border(1.dp, colors.borderColor, shape)
                .semantics { dialog() }
                .verticalScroll(rememberScrollState())
                .padding(Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            // A plain title, not a row: larger and bolder than the rows, with the same left edge as
            // their text, and no divider that would make it read as the first row. The encoder
            // never lands on it.
            Text(
                text = "Find tasks",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = Spacing.m, end = Spacing.m, top = Spacing.xs, bottom = Spacing.m)
            )

            // Voice search item
            SearchFilterItem(
                label = "Voice search",
                isSelected = selectedIndex == SearchFilterRows.VOICE,
                isActive = hasActiveSearch,
                requester = rowRequesters[SearchFilterRows.VOICE],
                onClick = onVoiceSearch
            )

            HorizontalDivider(
                color = colors.dividerColor,
                modifier = Modifier.padding(vertical = Spacing.xs)
            )

            Text(
                text = "Quick filters",
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.xs)
            )

            // Filter items
            TaskFilter.entries.forEachIndexed { filterIndex, filter ->
                val itemIndex = filterIndex + 1
                val isActive = filter in activeFilters
                SearchFilterItem(
                    label = filterLabels[filter] ?: filter.name,
                    isSelected = selectedIndex == itemIndex,
                    isActive = isActive,
                    requester = rowRequesters[itemIndex],
                    onClick = { onToggleFilter(filter) }
                )
            }

            HorizontalDivider(
                color = colors.dividerColor,
                modifier = Modifier.padding(vertical = Spacing.xs)
            )

            // Clear all (only shown when filters are active)
            if (showClearAll) {
                SearchFilterItem(
                    label = "Clear all filters",
                    isSelected = selectedIndex == clearAllIndex,
                    isActive = false,
                    requester = rowRequesters[clearAllIndex],
                    onClick = onClearAll
                )
            }

            // Done: the encoder's way out, since it has no Escape or Back.
            SearchFilterItem(
                label = "Done",
                isSelected = selectedIndex == doneIndex,
                isActive = false,
                requester = rowRequesters[doneIndex],
                onClick = onDismiss
            )
        }
    }
}

@Composable
private fun SearchFilterItem(
    label: String,
    isSelected: Boolean,
    isActive: Boolean,
    requester: BringIntoViewRequester,
    onClick: () -> Unit
) {
    val colors = LocalWallColors.current
    val rowShape = MaterialTheme.shapes.medium
    val rowBackground by animateColorAsState(
        targetValue = when {
            isSelected -> colors.accentPrimary.copy(alpha = 0.14f)
            isActive -> colors.surfaceCard
            else -> Color.Transparent
        },
        animationSpec = tween(WallAnimations.SHORT),
        label = "searchFilterRow"
    )
    val rowBorder by animateColorAsState(
        targetValue = if (isSelected) colors.accentPrimary else Color.Transparent,
        animationSpec = tween(WallAnimations.SHORT),
        label = "searchFilterRowBorder"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(requester)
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
        if (isActive) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "On",
                tint = colors.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
