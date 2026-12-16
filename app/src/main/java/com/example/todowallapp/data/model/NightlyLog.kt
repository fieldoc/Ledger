package com.example.todowallapp.data.model

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDate

/** The line in a log entry's notes that ends the human lines and starts the undo lines. */
const val NIGHTLY_UNDO_MARKER = "--- undo ---"

/** How many nights the log screen shows. */
const val NIGHTLY_LOG_LIMIT = 30

/**
 * One move the nightly job made, as written in the undo lines of a log entry. [taskId] is the id
 * the task has now, in [toListId]. Putting it back means moving it from [toListId] to [fromListId].
 * The titles are only for showing; the ids are what the app acts on.
 */
data class NightlyMove(
    val taskId: String,
    val title: String,
    val fromListId: String,
    val fromListTitle: String,
    val toListId: String,
    val toListTitle: String
) {
    /** Tells one move from another within a log entry, for remembering which were put back. */
    val key: String get() = "$taskId|$fromListId|$toListId"
}

/** What a log entry's notes hold: the lines to read, and the moves that can be put back. */
data class NightlyNotes(val humanLines: List<String>, val moves: List<NightlyMove>)

/** One night in the log, newest first on screen. [id] is the Google task id of the entry. */
data class NightlyLogEntry(
    val id: String,
    val title: String,
    val humanLines: List<String>,
    val moves: List<NightlyMove>
)

/**
 * Reads the notes of a log entry. Everything before the line that is exactly `--- undo ---`
 * (ignoring spaces and a trailing carriage return around it) is a human line; blank lines are
 * dropped. Every line after it is one JSON object. A line that is not valid JSON, or is not a move,
 * or has an `op` this version does not know, or lacks a task id or list ids, is ignored, so a
 * newer job can add kinds of undo line without breaking this reader. Notes with no marker are all
 * human lines and have no moves.
 */
fun parseNightlyNotes(notes: String?): NightlyNotes {
    if (notes.isNullOrBlank()) return NightlyNotes(emptyList(), emptyList())
    val lines = notes.lines()
    val markerAt = lines.indexOfFirst { it.trim() == NIGHTLY_UNDO_MARKER }
    val humanPart = if (markerAt >= 0) lines.subList(0, markerAt) else lines
    val undoPart = if (markerAt >= 0) lines.subList(markerAt + 1, lines.size) else emptyList()
    return NightlyNotes(
        humanLines = humanPart.map { it.trim() }.filter { it.isNotEmpty() },
        moves = undoPart.mapNotNull(::parseUndoLine)
    )
}

private fun parseUndoLine(line: String): NightlyMove? {
    val text = line.trim()
    if (text.isEmpty()) return null
    val obj = try {
        JsonParser.parseString(text).takeIf { it.isJsonObject }?.asJsonObject
    } catch (e: Exception) {
        null
    } ?: return null
    if (obj.text("op") != "move") return null
    val taskId = obj.text("taskId")?.takeIf { it.isNotBlank() } ?: return null
    val fromListId = obj.text("fromListId")?.takeIf { it.isNotBlank() } ?: return null
    val toListId = obj.text("toListId")?.takeIf { it.isNotBlank() } ?: return null
    return NightlyMove(
        taskId = taskId,
        title = obj.text("title").orEmpty(),
        fromListId = fromListId,
        fromListTitle = obj.text("fromListTitle").orEmpty(),
        toListId = toListId,
        toListTitle = obj.text("toListTitle").orEmpty()
    )
}

/** The value of a string field, or null when it is missing, null or not a string. */
private fun JsonObject.text(name: String): String? {
    val value = get(name) ?: return null
    return if (value.isJsonPrimitive && value.asJsonPrimitive.isString) value.asString else null
}

private val TITLE_DATE = Regex("""\b(\d{4}-\d{2}-\d{2})\b""")

/** The date a log entry's title names ("Nightly 2026-12-16: filed 6, ..."), or null if it has none. */
internal fun nightlyTitleDate(title: String): LocalDate? =
    TITLE_DATE.find(title)?.groupValues?.get(1)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/**
 * Turns the tasks of the log list into entries, newest night first, at most [limit]. A subtask or a
 * task with no title is left out. The night comes from the date in the title; with the same date
 * (a second run), the later one is first, and an entry with no readable date comes last.
 */
fun nightlyLogEntries(tasks: List<Task>, limit: Int = NIGHTLY_LOG_LIMIT): List<NightlyLogEntry> =
    tasks
        .filter { it.parentId == null && it.title.isNotBlank() }
        .sortedWith(
            compareByDescending<Task> { nightlyTitleDate(it.title) ?: LocalDate.MIN }
                .thenByDescending { it.completedAt ?: it.updatedAt }
        )
        .take(limit)
        .map { task ->
            val notes = parseNightlyNotes(task.notes)
            NightlyLogEntry(
                id = task.id,
                title = task.title.trim(),
                humanLines = notes.humanLines,
                moves = notes.moves
            )
        }
