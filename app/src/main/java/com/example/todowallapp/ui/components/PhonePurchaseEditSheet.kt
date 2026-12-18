package com.example.todowallapp.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.PurchaseLink
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.isPurchasesList
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.viewmodel.categoryFromTypedText
import com.example.todowallapp.viewmodel.normalizeCategoryKey
import com.example.todowallapp.viewmodel.purchaseLinkSummary

/**
 * The phone's edit sheet for one purchase, titled with its name: need or wish, quantity, category and
 * the project it is bought for. Save is the one filled button and hands back the edited [PurchaseInfo]
 * (the ViewModel decides what else to keep and whether the nightly job must leave the item alone).
 * Cancel, or closing the sheet any other way, changes nothing.
 *
 * [categoryChoices] are the categories already in use, as first spelled. [lists] is every list; the
 * Purchases list itself is not offered as a project.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun PhonePurchaseEditSheet(
    task: Task,
    categoryChoices: List<String>,
    lists: List<TaskListWithTasks>,
    onSave: (PurchaseInfo) -> Unit,
    onCancel: () -> Unit,
) {
    val original = task.purchase
    val projects = remember(lists) { lists.filterNot { it.taskList.isPurchasesList() } }

    // The draft lives here, so nothing changes until Save.
    var kind by remember(task.id) { mutableStateOf(original.kind) }
    var quantity by remember(task.id) { mutableIntStateOf(original.quantity?.coerceAtLeast(1) ?: 1) }
    var chosenCategory by remember(task.id) { mutableStateOf(original.category?.trim()?.takeIf { it.isNotEmpty() }) }
    var typedCategory by remember(task.id) { mutableStateOf("") }
    var link by remember(task.id) { mutableStateOf(original.link) }

    // A typed category wins over a chip; clearing the box goes back to the chip choice.
    val category = if (typedCategory.isBlank()) chosenCategory else categoryFromTypedText(typedCategory, categoryChoices)

    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = Spacing.xl)
                .padding(bottom = Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            FieldGroup("Need or wish") {
                val options = listOf(PurchaseKind.NEED to "Need", PurchaseKind.WISH to "Wish")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { index, (option, label) ->
                        SegmentedButton(
                            selected = kind == option,
                            onClick = { kind = option },
                            shape = SegmentedButtonDefaults.itemShape(index, options.size),
                        ) { Text(label) }
                    }
                }
            }

            FieldGroup("Quantity") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { quantity -= 1 }, enabled = quantity > 1) {
                        Icon(Icons.Filled.Remove, contentDescription = "One fewer")
                    }
                    Text(
                        text = quantity.toString(),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(min = Spacing.xxl + Spacing.m),
                    )
                    IconButton(onClick = { quantity += 1 }) {
                        Icon(Icons.Filled.Add, contentDescription = "One more")
                    }
                }
            }

            FieldGroup("Category") {
                val options = listOf("None") + categoryChoices
                val selected = if (category == null) {
                    0
                } else {
                    categoryChoices.indexOfFirst { normalizeCategoryKey(it) == normalizeCategoryKey(category) }
                        .let { if (it < 0) -1 else it + 1 }
                }
                Segmented(
                    options = options,
                    selected = selected,
                    onSelect = { index ->
                        typedCategory = ""
                        chosenCategory = if (index == 0) null else categoryChoices[index - 1]
                    },
                )
                OutlinedTextField(
                    value = typedCategory,
                    onValueChange = { typedCategory = it },
                    label = { Text("New category") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            ProjectPicker(
                link = link,
                projects = projects,
                onLinkChange = { link = it },
            )

            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Button(
                    onClick = {
                        onSave(
                            original.copy(
                                kind = kind,
                                quantity = quantity.takeIf { it > 1 },
                                category = category,
                                link = link,
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Save") }
                TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            }
        }
    }
}

/** A small heading over one group of controls. */
@Composable
private fun FieldGroup(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        content()
    }
}

/**
 * The project the purchase is for. The current choice reads "None", "For Car repair" or
 * "For Replace front pads (Car repair)". Below it, a chip for None and one per list; once a list is
 * picked, its open top-level tasks can be picked too (or the whole list).
 */
@Composable
private fun ProjectPicker(
    link: PurchaseLink?,
    projects: List<TaskListWithTasks>,
    onLinkChange: (PurchaseLink?) -> Unit,
) {
    val linkedList = link?.let { current -> projects.firstOrNull { it.taskList.id == current.listId } }
    val linkedTaskTitle = (link as? PurchaseLink.ToTask)?.let { current ->
        linkedList?.tasks?.firstOrNull { it.id == current.taskId }?.title
    }
    FieldGroup("Project") {
        Text(
            text = purchaseLinkSummary(link, linkedList?.taskList?.title, linkedTaskTitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Segmented(
            options = listOf("None") + projects.map { it.taskList.title },
            selected = when {
                link == null -> 0
                linkedList == null -> -1
                else -> projects.indexOf(linkedList) + 1
            },
            onSelect = { index ->
                if (index == 0) {
                    onLinkChange(null)
                } else {
                    val picked = projects[index - 1]
                    // Picking the list it already points into keeps a chosen task.
                    if (linkedList?.taskList?.id != picked.taskList.id) {
                        onLinkChange(PurchaseLink.ToList(picked.taskList.id, picked.taskList.title))
                    }
                }
            },
        )
        if (linkedList != null) {
            val openTasks = linkedList.tasks.filter { it.parentId == null && !it.isCompleted }
            if (openTasks.isNotEmpty()) {
                Text(
                    text = "Or one task in ${linkedList.taskList.title}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = Spacing.xxl * 7)
                        .verticalScroll(rememberScrollState())
                        .selectableGroup(),
                ) {
                    ProjectTaskRow(
                        text = "Whole list",
                        selected = link is PurchaseLink.ToList,
                        onClick = {
                            onLinkChange(PurchaseLink.ToList(linkedList.taskList.id, linkedList.taskList.title))
                        },
                    )
                    openTasks.forEach { candidate ->
                        ProjectTaskRow(
                            text = candidate.title,
                            selected = (link as? PurchaseLink.ToTask)?.taskId == candidate.id,
                            onClick = {
                                onLinkChange(
                                    PurchaseLink.ToTask(linkedList.taskList.id, candidate.id, candidate.title)
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectTaskRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(Spacing.m))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = Spacing.m),
        )
    }
}
