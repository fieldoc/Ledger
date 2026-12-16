package com.example.todowallapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.TaskUrgency
import com.example.todowallapp.data.model.purchaseTitleText
import com.example.todowallapp.ui.components.CollapsibleSection
import com.example.todowallapp.ui.components.EmptyState
import com.example.todowallapp.ui.components.GroupDivider
import com.example.todowallapp.ui.components.GroupedRow
import com.example.todowallapp.ui.components.SectionHeader
import com.example.todowallapp.ui.components.StatusCircle
import com.example.todowallapp.ui.components.TaskTouchTarget
import com.example.todowallapp.ui.components.rememberPhoneTimeFormat
import com.example.todowallapp.ui.components.taskDividerInset
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.viewmodel.TripRow
import com.example.todowallapp.viewmodel.TripScope
import com.example.todowallapp.viewmodel.TripSection
import com.example.todowallapp.viewmodel.buildStoreTrip
import com.example.todowallapp.viewmodel.cachedListLine
import com.example.todowallapp.viewmodel.openNeedCount
import com.example.todowallapp.viewmodel.projectTitleResolver
import com.example.todowallapp.viewmodel.queuedTicksLine
import com.example.todowallapp.viewmodel.tripCategories
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TripRowMinHeight = 56.dp

/**
 * Where the store trip is: closed, choosing a category, or on a trip. [categoryKey] null with [chosen]
 * set means "Everything". [ticked] holds the ids of items the user tapped during this trip, which stay
 * in place until the trip is left. Kept by [PhoneRoot] so it survives rotation and a tab switch.
 */
data class TripSession(
    val open: Boolean = false,
    val chosen: Boolean = false,
    val categoryKey: String? = null,
    val categoryLabel: String? = null,
    val ticked: Set<String> = emptySet()
) {
    companion object {
        val Saver = listSaver<TripSession, Any>(
            save = {
                listOf(
                    it.open,
                    it.chosen,
                    it.categoryKey.orEmpty(),
                    it.categoryLabel.orEmpty(),
                    it.ticked.joinToString("\n")
                )
            },
            restore = {
                TripSession(
                    open = it[0] as Boolean,
                    chosen = it[1] as Boolean,
                    categoryKey = (it[2] as String).ifEmpty { null },
                    categoryLabel = (it[3] as String).ifEmpty { null },
                    ticked = (it[4] as String).split("\n").filter { id -> id.isNotEmpty() }.toSet()
                )
            }
        )
    }
}

private fun clockTime(epochMillis: Long, format: DateTimeFormatter): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalTime().format(format)

/**
 * The quiet lines above the Purchases page and the store trip: ticks still waiting to be sent, and,
 * when the list on screen is the saved copy, when it was saved. Draws nothing when there is neither.
 */
@Composable
internal fun PurchasesStatusLines(
    queuedTickCount: Int,
    cachedAtMillis: Long?,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val timeFormat = rememberPhoneTimeFormat()
    val lines = listOfNotNull(
        queuedTicksLine(queuedTickCount),
        cachedAtMillis?.let { cachedListLine(clockTime(it, timeFormat), offline = !isOnline) },
    )
    if (lines.isEmpty()) return
    Column(modifier.fillMaxWidth().padding(bottom = Spacing.s)) {
        lines.forEach { line ->
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One way to start a trip: a category, or null for Everything. */
private data class TripChoice(val key: String?, val label: String, val count: Int)

/**
 * The store trip, in the Purchases page's place in the Lists tab. First a choice of category, then the
 * trip: the unsorted items, then the chosen category's items by project, and the wishes folded at the bottom.
 * Ticking a row goes through [onSetBought] (the offline tick queue), and the row stays where it is.
 */
@Composable
internal fun PhoneStoreTripScreen(
    purchasesList: TaskListWithTasks,
    allLists: List<TaskListWithTasks>,
    session: TripSession,
    onSessionChange: (TripSession) -> Unit,
    queuedTickCount: Int,
    cachedAtMillis: Long?,
    isOnline: Boolean,
    onSetBought: (List<Task>, Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val tasks = purchasesList.tasks
    val projectTitle = remember(allLists) { projectTitleResolver(allLists) }
    val scope = remember(session.categoryKey) {
        session.categoryKey?.let { TripScope.Category(it) } ?: TripScope.Everything
    }
    val onTapRow: (TripRow) -> Unit = { row ->
        onSessionChange(session.copy(ticked = session.ticked + row.tasks.map { it.id }))
        onSetBought(row.tasks, !row.bought)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = PhoneBottomClearance),
    ) {
        item(key = "trip_title") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.xs, end = Spacing.gutter, top = Spacing.s, bottom = Spacing.m),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Purchases")
                }
                Spacer(Modifier.width(Spacing.xs))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Store trip",
                        style = MaterialTheme.typography.headlineSmall,
                        color = scheme.onBackground,
                    )
                    Text(
                        if (!session.chosen) "Where are you shopping?" else session.categoryLabel ?: "Everything",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
        item(key = "trip_status") {
            PhoneGutter { PurchasesStatusLines(queuedTickCount, cachedAtMillis, isOnline) }
        }

        if (!session.chosen) {
            val categories = tripCategories(tasks)
            val total = openNeedCount(tasks)
            if (total == 0) {
                item(key = "trip_nothing") {
                    PhoneGutter {
                        EmptyState(
                            title = "Nothing to buy",
                            body = "Needs you add to Purchases show up here.",
                            icon = Icons.Outlined.ShoppingCart,
                        )
                    }
                }
            } else {
                val choices = categories.map { TripChoice(it.key, it.label, it.openCount) } +
                    TripChoice(null, "Everything", total)
                itemsIndexed(choices, key = { _, choice -> "choice_${choice.key ?: "all"}" }) { index, choice ->
                    GroupedRow(index = index, count = choices.size, dividerInset = Spacing.l) {
                        ChoiceRow(choice) {
                            onSessionChange(
                                session.copy(
                                    chosen = true,
                                    categoryKey = choice.key,
                                    categoryLabel = choice.label,
                                    ticked = emptySet(),
                                )
                            )
                        }
                    }
                }
            }
            return@LazyColumn
        }

        val trip = buildStoreTrip(tasks, scope, session.ticked, projectTitle)
        val showCategory = scope == TripScope.Everything
        if (trip.needs.isEmpty) {
            item(key = "trip_empty") {
                PhoneGutter {
                    EmptyState(
                        title = if (session.categoryKey == null) "Nothing to buy" else "Nothing to buy in ${session.categoryLabel}",
                        body = "Nothing is waiting for this trip.",
                        icon = Icons.Outlined.ShoppingCart,
                    )
                }
            }
        }
        tripSection("needs", trip.needs, showCategory, onTapRow)

        if (!trip.wishes.isEmpty) {
            item(key = "trip_wishes") {
                CollapsibleSection(
                    title = "Wishes",
                    summary = countLabel(trip.wishes.rowCount, "wish", "wishes"),
                    modifier = Modifier.padding(start = Spacing.gutter, end = Spacing.gutter, top = Spacing.l),
                ) {
                    WishSectionContent(trip.wishes, showCategory, onTapRow)
                }
            }
        }
    }
}

/** The unsorted rows, then one block per project, each as a grouped block of rows. */
private fun LazyListScope.tripSection(
    prefix: String,
    section: TripSection,
    showCategory: Boolean,
    onTap: (TripRow) -> Unit,
) {
    if (section.unsorted.isNotEmpty()) {
        item(key = "${prefix}_head_unsorted") {
            PhoneGutter { SectionHeader("Unsorted", count = section.unsorted.size) }
        }
        itemsIndexed(section.unsorted, key = { _, row -> "${prefix}_u_${row.key}" }) { index, row ->
            GroupedRow(index = index, count = section.unsorted.size, dividerInset = taskDividerInset()) {
                TripItemRow(row, showCategory = true) { onTap(row) }
            }
        }
    }
    for (group in section.groups) {
        item(key = "${prefix}_head_${group.key}") {
            PhoneGutter { SectionHeader(group.title, count = group.rows.size) }
        }
        itemsIndexed(group.rows, key = { _, row -> "${prefix}_g_${group.key}_${row.key}" }) { index, row ->
            GroupedRow(index = index, count = group.rows.size, dividerInset = taskDividerInset()) {
                TripItemRow(row, showCategory = showCategory) { onTap(row) }
            }
        }
    }
}

/** The wishes, grouped the same way as the needs, inside the folded section. */
@Composable
private fun WishSectionContent(section: TripSection, showCategory: Boolean, onTap: (TripRow) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        if (section.unsorted.isNotEmpty()) WishBlock("Unsorted", section.unsorted, true, onTap)
        section.groups.forEach { group -> WishBlock(group.title, group.rows, showCategory, onTap) }
    }
}

@Composable
private fun WishBlock(title: String, rows: List<TripRow>, showCategory: Boolean, onTap: (TripRow) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = Spacing.xs),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(scheme.surfaceContainerLow),
        ) {
            rows.forEachIndexed { index, row ->
                key(row.key) {
                    TripItemRow(row, showCategory) { onTap(row) }
                    if (index < rows.size - 1) GroupDivider(taskDividerInset())
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(choice: TripChoice, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TripRowMinHeight)
            .clickable(onClickLabel = "Start the trip", onClick = onClick)
            .padding(start = Spacing.l, end = Spacing.s, top = Spacing.m, bottom = Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            choice.label,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(choice.count.toString(), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = scheme.onSurfaceVariant)
    }
}

/**
 * One merged row: a tick circle (the only thing that ticks it), the title with its summed quantity,
 * and a quiet line with the category and the specs of the items in it. A bought row is struck through.
 */
@Composable
private fun TripItemRow(row: TripRow, showCategory: Boolean, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val supporting = listOfNotNull(
        row.category.takeIf { showCategory },
        row.specs.joinToString("; ").takeIf { it.isNotEmpty() && !row.bought },
    ).joinToString(" · ").ifEmpty { null }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TripRowMinHeight)
            .padding(horizontal = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(TaskTouchTarget)
                .clip(CircleShape)
                .toggleable(value = row.bought, role = Role.Checkbox, onValueChange = { onToggle() })
                .semantics { contentDescription = row.title },
            contentAlignment = Alignment.Center,
        ) {
            StatusCircle(isCompleted = row.bought, urgency = TaskUrgency.NORMAL, checkmarkAlpha = 1f)
        }
        Column(
            Modifier
                .weight(1f)
                .padding(vertical = Spacing.s, horizontal = Spacing.xs),
        ) {
            Text(
                text = purchaseTitleText(row.title, row.quantity),
                style = MaterialTheme.typography.bodyLarge,
                color = if (row.bought) scheme.onSurfaceVariant else scheme.onSurface,
                textDecoration = if (row.bought) TextDecoration.LineThrough else TextDecoration.None,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (supporting != null) {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
