package com.example.todowallapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.example.todowallapp.data.model.NightlyLogEntry
import com.example.todowallapp.data.model.NightlyMove
import com.example.todowallapp.ui.components.GroupedRow
import com.example.todowallapp.ui.components.LocalSnackbar
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.viewmodel.NightlyLogPhase
import com.example.todowallapp.viewmodel.NightlyLogUiState
import com.example.todowallapp.viewmodel.nightlyMoveKey
import kotlinx.coroutines.launch

/**
 * The phone's nightly sorting log, opened from Settings: one row per night, newest first, each
 * opening to what the job did that night. A move it made has a quiet "Put back" button. Never
 * shown on the wall. The newest night starts open, so a wrong move shows at a glance.
 */
@Composable
fun NightlyLogScreen(
    state: NightlyLogUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPutBack: (entryId: String, move: NightlyMove) -> Unit,
    onMessageShown: () -> Unit,
    modifier: Modifier = Modifier
) {
    // The snackbar runs in the screen's scope so clearing the message does not cancel it.
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val message = state.message
    LaunchedEffect(message) {
        if (message != null) {
            scope.launch { snackbar.showSnackbar(message) }
            onMessageShown()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = PhoneBottomClearance)
    ) {
        item(key = "title") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.xs, end = Spacing.gutter, top = Spacing.s, bottom = Spacing.m),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Spacer(Modifier.width(Spacing.xs))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Nightly sorting",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        "The last 30 nights",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        when {
            state.phase == NightlyLogPhase.LOADING -> item(key = "loading") {
                QuietLine("Reading the log…")
            }

            state.phase == NightlyLogPhase.FAILED -> item(key = "failed") {
                Column(Modifier.padding(horizontal = Spacing.gutter)) {
                    Text(
                        "The log could not be read. Check the connection.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = Spacing.m)
                    )
                    TextButton(onClick = onRetry) { Text("Try again") }
                }
            }

            state.entries.isEmpty() -> item(key = "empty") {
                QuietLine("The nightly sorting job has not run yet.")
            }

            else -> itemsIndexed(state.entries, key = { _, entry -> entry.id }) { index, entry ->
                GroupedRow(index = index, count = state.entries.size, dividerInset = Spacing.l) {
                    NightlyEntryRow(
                        entry = entry,
                        startOpen = index == 0,
                        putBack = state.putBack,
                        working = state.working,
                        onPutBack = { move -> onPutBack(entry.id, move) }
                    )
                }
            }
        }
    }
}

@Composable
private fun QuietLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.m)
    )
}

/** One night: its title (the date and counts), and when open the lines of what the job did. */
@Composable
private fun NightlyEntryRow(
    entry: NightlyLogEntry,
    startOpen: Boolean,
    putBack: Set<String>,
    working: Set<String>,
    onPutBack: (NightlyMove) -> Unit
) {
    var open by rememberSaveable(entry.id) { mutableStateOf(startOpen) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { open = !open }
                .padding(Spacing.l),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                entry.title,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            Icon(
                if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (open) "Show less" else "Show more",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (open) {
            Column(
                modifier = Modifier.padding(start = Spacing.l, end = Spacing.l, bottom = Spacing.m),
                verticalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                if (entry.humanLines.isEmpty() && entry.moves.isEmpty()) {
                    Text(
                        "No details for this night.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                entry.humanLines.forEach { line ->
                    Text(
                        line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                entry.moves.forEach { move ->
                    val key = nightlyMoveKey(entry.id, move)
                    NightlyMoveRow(
                        move = move,
                        isPutBack = key in putBack,
                        isWorking = key in working,
                        onPutBack = { onPutBack(move) }
                    )
                }
            }
        }
    }
}

/** One move the job made: what moved, where from and to, and the Put back button (or "Put back" once done). */
@Composable
private fun NightlyMoveRow(
    move: NightlyMove,
    isPutBack: Boolean,
    isWorking: Boolean,
    onPutBack: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                move.title.ifBlank { "A task" },
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "From ${move.fromListTitle.ifBlank { "another list" }} to ${move.toListTitle.ifBlank { "another list" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (isPutBack) {
            Text(
                "Put back",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.m)
            )
        } else {
            TextButton(onClick = onPutBack, enabled = !isWorking) { Text("Put back") }
        }
    }
}
