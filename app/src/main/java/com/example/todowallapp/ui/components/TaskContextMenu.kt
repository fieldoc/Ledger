package com.example.todowallapp.ui.components

import com.example.todowallapp.ui.theme.LocalWallColors

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.ui.theme.WallAnimations

data class TaskContextMenuAction(
    val id: String,
    val label: String,
    val isDestructive: Boolean = false,
    /** If non-null, clicking opens a sub-menu with these items instead of firing directly. */
    val subActions: List<TaskContextMenuAction>? = null,
    /** Suffix indicator shown on the right (e.g., "●" for current priority). */
    val trailingIndicator: String? = null
)

/** Menu id of the row that marks a purchase ordered. */
const val MENU_PURCHASE_ORDERED = "purchase_ordered"

/** Menu id of the row that puts an ordered purchase back to not ordered yet. */
const val MENU_PURCHASE_NOT_ORDERED = "purchase_not_ordered"

/**
 * The one extra row an open item in the Purchases list gets: "Mark ordered", or "Not ordered yet"
 * when it is already ordered. A plain row, so the encoder reaches it like any other.
 */
fun purchaseOrderedMenuAction(task: Task): TaskContextMenuAction =
    if (task.purchase.ordered) {
        TaskContextMenuAction(id = MENU_PURCHASE_NOT_ORDERED, label = "Not ordered yet")
    } else {
        TaskContextMenuAction(id = MENU_PURCHASE_ORDERED, label = "Mark ordered")
    }

@Composable
fun TaskContextMenu(
    visible: Boolean,
    title: String,
    actions: List<TaskContextMenuAction>,
    selectedActionIndex: Int,
    onActionSelected: (TaskContextMenuAction) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!visible) return

    val colors = LocalWallColors.current
    val menuShape = MaterialTheme.shapes.large
    val rowShape = MaterialTheme.shapes.medium
    var subMenu by remember { mutableStateOf<TaskContextMenuAction?>(null) }
    var subMenuSelectedIndex by remember { mutableIntStateOf(0) }

    // The early return above drops this state whenever the menu is hidden, so it starts fresh each time.
    val currentActions = subMenu?.subActions ?: actions
    val currentTitle = subMenu?.label ?: title
    val currentSelectedIndex = if (subMenu != null) subMenuSelectedIndex else selectedActionIndex

    // One requester per row (plus the Back row) so encoder focus can scroll the focused row into view.
    val rowRequesters = remember(currentActions.size) {
        List(currentActions.size + 1) { BringIntoViewRequester() }
    }
    LaunchedEffect(currentSelectedIndex, rowRequesters) {
        rowRequesters.getOrNull(currentSelectedIndex)?.bringIntoView()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.scrim)
            .clickable(onClick = {
                if (subMenu != null) {
                    subMenu = null
                    subMenuSelectedIndex = 0
                } else {
                    onDismiss()
                }
            })
    ) {
        Column(
            modifier = modifier
                .align(Alignment.Center)
                .widthIn(min = 280.dp, max = 420.dp)
                // A recurring task with a Claude key has ten rows, which is taller than the 600 dp wall window.
                .heightIn(max = maxHeight * 0.9f)
                .background(colors.surfaceElevated, menuShape)
                .border(1.dp, colors.borderColor, menuShape)
                .semantics { dialog() }
                .verticalScroll(rememberScrollState())
                .padding(Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            Text(
                text = currentTitle,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.s)
            )
            HorizontalDivider(color = colors.dividerColor, modifier = Modifier.padding(bottom = Spacing.xs))

            currentActions.forEachIndexed { index, action ->
                val isSelected = index == currentSelectedIndex
                val rowBackground by animateColorAsState(
                    targetValue = if (isSelected) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent,
                    animationSpec = tween(WallAnimations.SHORT),
                    label = "taskContextMenuRow"
                )
                val rowBorder by animateColorAsState(
                    targetValue = if (isSelected) colors.accentPrimary else Color.Transparent,
                    animationSpec = tween(WallAnimations.SHORT),
                    label = "taskContextMenuRowBorder"
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(rowRequesters[index])
                        .clip(rowShape)
                        .background(rowBackground)
                        .border(1.dp, rowBorder, rowShape)
                        .clickable {
                            if (action.subActions != null) {
                                subMenu = action
                                subMenuSelectedIndex = 0
                            } else {
                                onActionSelected(action)
                            }
                        }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = Spacing.m, vertical = Spacing.m),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s)
                ) {
                    Text(
                        text = action.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (action.isDestructive) colors.danger else colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (action.trailingIndicator != null) {
                            Text(
                                text = action.trailingIndicator,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary
                            )
                        }
                        if (action.subActions != null) {
                            Text(
                                text = "\u25B6",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }

            // Back action when in sub-menu
            if (subMenu != null) {
                HorizontalDivider(color = colors.dividerColor, modifier = Modifier.padding(vertical = Spacing.xs))
                val backSelected = currentSelectedIndex == currentActions.size
                val backBackground by animateColorAsState(
                    targetValue = if (backSelected) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent,
                    animationSpec = tween(WallAnimations.SHORT),
                    label = "backRow"
                )
                val backBorder by animateColorAsState(
                    targetValue = if (backSelected) colors.accentPrimary else Color.Transparent,
                    animationSpec = tween(WallAnimations.SHORT),
                    label = "backRowBorder"
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(rowRequesters[currentActions.size])
                        .clip(rowShape)
                        .background(backBackground)
                        .border(1.dp, backBorder, rowShape)
                        .clickable {
                            subMenu = null
                            subMenuSelectedIndex = 0
                        }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = Spacing.m, vertical = Spacing.m),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "\u25C0  Back",
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
