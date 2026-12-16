package com.example.todowallapp.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.capture.repository.NewListOffer
import com.example.todowallapp.capture.allowsTitleEdits
import com.example.todowallapp.capture.draftDestinationLine
import com.example.todowallapp.capture.draftDestinations
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.TaskPriority
import com.example.todowallapp.capture.subtaskFlags
import com.example.todowallapp.capture.withPurchasesApplied
import com.example.todowallapp.data.repository.findPurchasesList
import com.example.todowallapp.capture.voiceRescheduleDateLabel
import com.example.todowallapp.capture.offersSaveAndPlan
import com.example.todowallapp.capture.visibleNewListOffer
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.voice.VoiceInputState
import java.time.LocalDate

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun PhoneVoiceBottomSheet(
    visible: Boolean,
    voiceState: VoiceInputState,
    onDismiss: () -> Unit,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onCancelListening: () -> Unit,
    onConfirm: (String?) -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    onRetryParse: () -> Unit = {},
    calendarAvailable: Boolean = true,
    onRequestCalendarAccess: () -> Unit = {},
    amplitudeLevel: () -> Float = { 0f },
    onToggleNewList: () -> Unit = {},
    // "Save and plan my day": saves the draft, then opens the day planner for it.
    onConfirmAndPlan: (String?) -> Unit = {},
    // The user's lists, to show and change where the draft will be saved.
    taskLists: List<TaskListWithTasks> = emptyList(),
    // Titles typed over on the draft, keyed by task index; applied before any save.
    onEditTitles: (Map<Int, String>) -> Unit = {}
) {
    if (!visible) return

    val cs = MaterialTheme.colorScheme
    val isDayPlan = voiceState is VoiceInputState.Preview &&
        voiceState.response.intent == VoiceIntent.DAY_PLAN
    val canEdit = voiceState is VoiceInputState.Preview && voiceState.response.allowsTitleEdits()

    // Typing over a misheard or misparsed title. The edits stay here until a save or "Done",
    // so the draft is not rebuilt on every keystroke.
    var editing by remember { mutableStateOf(false) }
    val edits = remember { mutableStateMapOf<Int, TextFieldValue>() }
    // A list picked on the sheet, which every item of the draft goes to instead of Claude's.
    var pickedListId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(voiceState is VoiceInputState.Preview) {
        if (voiceState !is VoiceInputState.Preview) {
            editing = false
            edits.clear()
            pickedListId = null
        }
    }
    val hasBlankEdit = editing && edits.values.any { it.text.isBlank() }
    fun startEditing(preview: VoiceInputState.Preview) {
        edits.clear()
        editableTitles(preview).forEach { (index, title) ->
            edits[index] = TextFieldValue(title, TextRange(title.length))
        }
        editing = true
    }
    fun commitEdits() {
        if (editing) onEditTitles(edits.mapValues { it.value.text })
        edits.clear()
        editing = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        containerColor = cs.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Spacing.xl)
                .padding(bottom = Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = when (voiceState) {
                    is VoiceInputState.Listening -> "Listening"
                    VoiceInputState.Processing -> "Thinking"
                    is VoiceInputState.Preview -> if (isDayPlan) "Day planning" else "Is this right?"
                    is VoiceInputState.Error -> "Something went wrong"
                    else -> "Voice capture"
                },
                style = MaterialTheme.typography.titleLarge,
                color = if (voiceState is VoiceInputState.Listening) cs.primary else cs.onSurface
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 140.dp),
                contentAlignment = Alignment.Center
            ) {
                when (voiceState) {
                    VoiceInputState.Idle -> {
                        Text(
                            text = "Tap Start listening, then speak naturally.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = cs.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }

                    is VoiceInputState.Listening -> {
                        WaveformVisualizer(
                            amplitudeLevel = amplitudeLevel,
                            isActive = true,
                            modifier = Modifier.size(120.dp)
                        )
                    }

                    VoiceInputState.Processing -> {
                        CircularProgressIndicator(color = cs.primary)
                    }

                    is VoiceInputState.Preview -> {
                        if (isDayPlan) {
                            Text(
                                text = "Handing this to the day planner.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = cs.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        } else if (editing) {
                            DraftTitleFields(
                                preview = voiceState,
                                edits = edits,
                                onDone = { if (!hasBlankEdit) commitEdits() }
                            )
                        } else {
                            val clarificationText = voiceState.clarification
                            // What will really be saved: a purchase picked into another list is
                            // an ordinary task, so the sheet shows its full sentence then.
                            val shown = voiceState.copy(
                                response = voiceState.response.withPurchasesApplied(
                                    pickedListId,
                                    findPurchasesList(taskLists.map { it.taskList })?.id
                                )
                            )
                            Surface(
                                onClick = { if (canEdit) startEditing(voiceState) },
                                enabled = canEdit,
                                color = if (clarificationText != null) cs.tertiaryContainer else cs.surfaceContainerHigh,
                                contentColor = if (clarificationText != null) cs.onTertiaryContainer else cs.onSurface,
                                shape = MaterialTheme.shapes.large,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(Spacing.l),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(Spacing.s)
                                ) {
                                    if (clarificationText != null) {
                                        Text(
                                            text = clarificationText,
                                            style = MaterialTheme.typography.titleMedium,
                                            textAlign = TextAlign.Center
                                        )
                                        DraftTaskLines(
                                            preview = shown,
                                            style = MaterialTheme.typography.bodyMedium,
                                            childStyle = MaterialTheme.typography.bodyMedium,
                                            italic = true,
                                            quoted = true
                                        )
                                    } else {
                                        DraftTaskLines(
                                            preview = shown,
                                            style = MaterialTheme.typography.titleLarge,
                                            childStyle = MaterialTheme.typography.titleMedium,
                                            italic = false,
                                            quoted = false
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is VoiceInputState.Error -> {
                        Text(
                            text = voiceState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.error,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Spacing.s),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (voiceState) {
                    VoiceInputState.Idle -> {
                        SheetMainButton("Start listening", onStartListening)
                    }

                    is VoiceInputState.Listening -> {
                        SheetMainButton("Stop", onStopListening)
                        TextButton(onClick = onCancelListening) { Text("Cancel") }
                    }

                    VoiceInputState.Processing -> {
                        TextButton(onClick = onCancelListening) { Text("Cancel") }
                    }

                    is VoiceInputState.Preview -> {
                        if (isDayPlan) {
                            SheetMainButton("Plan my day", onClick = { onConfirm(null) })
                        } else {
                            // Items with a clock time go on the calendar. Say so, and say
                            // what happens instead when the app may not write to it.
                            if (hasTimedItems(voiceState)) {
                                Text(
                                    text = if (calendarAvailable) {
                                        "Items with a time go on your calendar."
                                    } else {
                                        "Calendar access is off, so items with a time are saved as tasks."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                if (!calendarAvailable) {
                                    TextButton(onClick = onRequestCalendarAccess) {
                                        Text("Allow calendar access")
                                    }
                                }
                            }
                            // Where it will be saved, so a list Claude picked from misheard
                            // words is seen, and can be changed, before anything is saved.
                            val destinationLine = draftDestinationLine(
                                draftDestinations(voiceState.response, taskLists, calendarAvailable, pickedListId)
                            )
                            if (destinationLine != null) {
                                ListPickerChip(
                                    label = destinationLine,
                                    lists = taskLists,
                                    pickedListId = pickedListId,
                                    onPick = { pickedListId = it }
                                )
                            }
                            // A picked list replaces the new list, so the offer is moot then.
                            if (pickedListId == null) {
                                voiceState.response.visibleNewListOffer()?.let { offer ->
                                    NewListChip(offer, onToggleNewList)
                                }
                            }
                            SheetMainButton(
                                label = confirmLabel(voiceState),
                                enabled = !hasBlankEdit,
                                onClick = {
                                    commitEdits()
                                    onConfirm(pickedListId)
                                }
                            )
                            // Two or more things for today: offer to plan the day with them.
                            if (offersSaveAndPlan(voiceState.response, LocalDate.now())) {
                                OutlinedButton(
                                    onClick = {
                                        commitEdits()
                                        onConfirmAndPlan(pickedListId)
                                    },
                                    enabled = !hasBlankEdit,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Save and plan my day")
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                                if (editing) {
                                    TextButton(onClick = ::commitEdits, enabled = !hasBlankEdit) { Text("Done") }
                                } else if (canEdit) {
                                    TextButton(onClick = { startEditing(voiceState) }) { Text("Edit") }
                                }
                                TextButton(onClick = onStartListening) { Text("Retry") }
                            }
                        }
                    }

                    is VoiceInputState.Error -> {
                        SheetMainButton("Retry", if (voiceState.canRetry) onRetryParse else onStartListening)
                        TextButton(onClick = onDismissError) { Text("Dismiss") }
                    }
                }
            }
        }
    }
}

/** One line of the draft: the words to show, and whether it is a subtask of the line above it. */
private data class DraftLine(val text: String, val isSubtask: Boolean, val details: String? = null)

private fun previewLines(preview: VoiceInputState.Preview): List<DraftLine> {
    val flags = preview.response.subtaskFlags()
    val lines = preview.response.tasks.mapIndexedNotNull { index, task ->
        if (task.title.isBlank()) return@mapIndexedNotNull null
        // The time leads, so it is never the part a long title pushes off the line.
        val named = task.timeLabel()?.let { "$it \u00B7 ${task.title}" } ?: task.title
        // A purchase going to the Purchases list shows the quantity that was heard.
        val text = task.purchase?.takeIf { it.enabled }?.quantity?.let { "$named \u00D7 $it" } ?: named
        // A move shows where the task is going, so the tap on Reschedule is an informed one.
        val withDate = if (preview.response.intent == VoiceIntent.RESCHEDULE && task.dueDate != null) {
            "$text \u00B7 ${voiceRescheduleDateLabel(task.dueDate)}"
        } else {
            text
        }
        // The facts the wall's draft card shows under a title, on one quiet line.
        val intent = preview.response.intent
        val details = buildList {
            if (intent != VoiceIntent.RESCHEDULE) task.dueDate?.let { add("Due ${voiceRescheduleDateLabel(it)}") }
            if (intent == VoiceIntent.ADD && task.priority == TaskPriority.HIGH) add("High priority")
            if (intent == VoiceIntent.ADD) task.recurrenceRule?.let { add(it.toHumanReadable()) }
            if (task.duplicateOf != null) add("Similar task already exists")
        }.joinToString(" · ").ifEmpty { null }
        DraftLine(withDate, flags[index], details)
    }
    return lines.ifEmpty { listOf(DraftLine(preview.response.rawTranscript, isSubtask = false)) }
}

/**
 * Every task the command covers, one per line. Showing only the first hid the rest of a
 * multi-task capture until after it was saved. Subtasks sit indented under their parent; with
 * none, the lines stay centred as a plain block.
 */
@Composable
private fun DraftTaskLines(
    preview: VoiceInputState.Preview,
    style: TextStyle,
    childStyle: TextStyle,
    italic: Boolean,
    quoted: Boolean,
) {
    val lines = previewLines(preview)
    val fontStyle = if (italic) FontStyle.Italic else null
    if (lines.none { it.isSubtask || it.details != null }) {
        val joined = lines.joinToString("\n") { it.text }
        Text(
            text = if (quoted) "\"$joined\"" else joined,
            style = style,
            fontStyle = fontStyle,
            textAlign = TextAlign.Center
        )
        return
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        lines.forEach { line ->
            Text(
                text = line.text,
                style = if (line.isSubtask) childStyle else style,
                fontStyle = fontStyle,
                textAlign = TextAlign.Start,
                modifier = Modifier.padding(start = if (line.isSubtask) Spacing.l else 0.dp)
            )
            line.details?.let { details ->
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = if (line.isSubtask) Spacing.l else 0.dp)
                )
            }
        }
    }
}

/** The draft's titles that can be typed over, with their task indexes. */
private fun editableTitles(preview: VoiceInputState.Preview): List<Pair<Int, String>> =
    preview.response.tasks.withIndex()
        .filter { it.value.title.isNotBlank() }
        .map { it.index to it.value.title }

/**
 * One text box per item of the draft, in place of the read-only lines. A subtask sits indented
 * under its parent, and a spoken time stays as a fixed prefix so only the words are edited.
 * The first box takes focus so the keyboard comes up at once.
 */
@Composable
private fun DraftTitleFields(
    preview: VoiceInputState.Preview,
    edits: MutableMap<Int, TextFieldValue>,
    onDone: () -> Unit,
) {
    val flags = preview.response.subtaskFlags()
    val firstField = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstField.requestFocus() }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        edits.keys.sorted().forEachIndexed { position, index ->
            val task = preview.response.tasks[index]
            val value = edits[index] ?: return@forEachIndexed
            OutlinedTextField(
                value = value,
                onValueChange = { edits[index] = it },
                prefix = task.timeLabel()?.let { time -> { Text("$time \u00B7 ") } },
                isError = value.text.isBlank(),
                singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = if (flags.getOrElse(index) { false }) Spacing.l else 0.dp)
                    .let { if (position == 0) it.focusRequester(firstField) else it }
            )
        }
    }
}

/** True when an add command holds at least one item that was given a clock time. */
private fun hasTimedItems(preview: VoiceInputState.Preview): Boolean =
    preview.response.intent == VoiceIntent.ADD &&
        preview.response.tasks.any { it.title.isNotBlank() && it.startTime != null }

/** Names what the button will really do; a delete must never be labelled "Add task". */
private fun confirmLabel(preview: VoiceInputState.Preview): String = when (preview.response.intent) {
    VoiceIntent.ADD, VoiceIntent.AMEND ->
        if (preview.response.tasks.count { it.title.isNotBlank() } > 1) "Add all" else "Add task"
    VoiceIntent.COMPLETE -> "Mark done"
    VoiceIntent.DELETE -> "Delete task"
    VoiceIntent.RESCHEDULE -> "Reschedule"
    VoiceIntent.QUERY -> "Show answer"
    VoiceIntent.DAY_PLAN -> "Plan my day"
}

/**
 * "New list: Camping trip", selected (on) by default. Tapping it turns the new list off, and
 * those tasks are then saved where they would have gone without the offer.
 */
@Composable
private fun NewListChip(offer: NewListOffer, onToggle: () -> Unit) {
    FilterChip(
        selected = offer.enabled,
        onClick = onToggle,
        label = { Text("New list: ${offer.name}") },
        leadingIcon = if (offer.enabled) {
            {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                )
            }
        } else {
            null
        }
    )
}

/**
 * "Goes to Home ▾". Tapping opens the user's lists; picking one sends every item of the draft
 * there (a subtask still goes to its parent's list, which Google Tasks requires). "As
 * suggested" puts Claude's choice back.
 */
@Composable
private fun ListPickerChip(
    label: String,
    lists: List<TaskListWithTasks>,
    pickedListId: String?,
    onPick: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { open = true },
            enabled = lists.isNotEmpty(),
            label = { Text(label) },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = "Change list",
                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                )
            }
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (pickedListId != null) {
                DropdownMenuItem(
                    text = { Text("As suggested") },
                    onClick = {
                        onPick(null)
                        open = false
                    }
                )
            }
            lists.forEach { list ->
                val id = list.taskList.id
                DropdownMenuItem(
                    text = { Text(list.taskList.title) },
                    leadingIcon = if (id == pickedListId) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        onPick(id)
                        open = false
                    }
                )
            }
        }
    }
}

/** The one filled button of a sheet state. */
@Composable
private fun SheetMainButton(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Text(label)
    }
}
