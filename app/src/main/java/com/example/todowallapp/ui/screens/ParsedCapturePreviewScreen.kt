package com.example.todowallapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.todowallapp.capture.model.ListTarget
import com.example.todowallapp.capture.model.ParsedCapture
import com.example.todowallapp.capture.model.ParsedTaskDraft
import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.ui.components.AppCard
import com.example.todowallapp.ui.components.CardKind
import com.example.todowallapp.ui.components.QuietActions
import com.example.todowallapp.ui.components.ScreenTitle
import com.example.todowallapp.ui.components.Segmented
import com.example.todowallapp.ui.theme.Spacing

@Composable
fun ParsedCapturePreviewScreen(
    parsedCapture: ParsedCapture,
    existingLists: List<ExistingListRef>,
    isCommitting: Boolean,
    onUpdateListName: (listLocalId: String, newName: String) -> Unit,
    onAssignListToExisting: (listLocalId: String, existingListId: String?) -> Unit,
    onUpdateTaskTitle: (taskLocalId: String, newTitle: String) -> Unit,
    onRemoveTask: (taskLocalId: String) -> Unit,
    onCancel: () -> Unit,
    onAddAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val taskCount = parsedCapture.lists.sumOf { list -> list.tasks.sumOf { it.countAll() } }
    val listCount = parsedCapture.lists.size
    val subtitle = "$taskCount ${if (taskCount == 1) "task" else "tasks"} in " +
        "$listCount ${if (listCount == 1) "list" else "lists"}"

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Column(Modifier.padding(horizontal = Spacing.gutter)) {
            ScreenTitle(title = "Review scan", subtitle = subtitle)
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = Spacing.gutter, vertical = Spacing.s)
        ) {
            if (parsedCapture.warnings.isNotEmpty()) {
                item(key = "warnings") {
                    AppCard(kind = CardKind.Notice) {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            parsedCapture.warnings.forEach { warning ->
                                Text(text = warning, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            items(parsedCapture.lists, key = { it.localId }) { listDraft ->
                val options = listOf("New list") + existingLists.map { it.title }
                val selected = if (listDraft.target == ListTarget.NEW_LIST) {
                    0
                } else {
                    val index = existingLists.indexOfFirst { it.id == listDraft.existingListId }
                    if (index < 0) -1 else index + 1
                }

                AppCard {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                        OutlinedTextField(
                            value = listDraft.name,
                            onValueChange = { onUpdateListName(listDraft.localId, it) },
                            label = { Text("List name") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                            Text(
                                text = "Add to",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Segmented(
                                options = options,
                                selected = selected,
                                onSelect = { index ->
                                    if (index == 0) {
                                        onAssignListToExisting(listDraft.localId, null)
                                    } else {
                                        onAssignListToExisting(listDraft.localId, existingLists[index - 1].id)
                                    }
                                }
                            )
                        }

                        listDraft.tasks.forEach { task ->
                            ParsedTaskEditorRow(
                                task = task,
                                depth = 0,
                                onUpdateTaskTitle = onUpdateTaskTitle,
                                onRemoveTask = onRemoveTask
                            )
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.gutter)
                .padding(top = Spacing.s)
                .navigationBarsPadding()
        ) {
            if (isCommitting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = Spacing.s),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(Spacing.s))
                    Text(
                        text = "Syncing with Google Tasks…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Button(
                onClick = onAddAll,
                enabled = !isCommitting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Add tasks")
            }

            QuietActions {
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        }
    }
}

/** This task and every subtask under it. */
private fun ParsedTaskDraft.countAll(): Int = 1 + subtasks.sumOf { it.countAll() }

@Composable
private fun ParsedTaskEditorRow(
    task: ParsedTaskDraft,
    depth: Int,
    onUpdateTaskTitle: (taskLocalId: String, newTitle: String) -> Unit,
    onRemoveTask: (taskLocalId: String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.l * depth),
        verticalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s)
        ) {
            OutlinedTextField(
                value = task.title,
                onValueChange = { onUpdateTaskTitle(task.localId, it) },
                modifier = Modifier.weight(1f),
                textStyle = MaterialTheme.typography.bodyMedium
            )
            IconButton(onClick = { onRemoveTask(task.localId) }) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = "Remove task",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }

        task.subtasks.forEach { child ->
            ParsedTaskEditorRow(
                task = child,
                depth = depth + 1,
                onUpdateTaskTitle = onUpdateTaskTitle,
                onRemoveTask = onRemoveTask
            )
        }
    }
}
