package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.TaskUrgency
import java.time.LocalDate

/*
 * Pure pieces of the phone's answers that have no screen of their own: the reply to a spoken
 * question about the lists, and the undo offers that follow a delete or a move.
 */

/**
 * The one-line answer to "what's on my list?", the same summary the wall gives: how many tasks
 * are open, how many are overdue or due today, and the next one with a due date.
 */
internal fun pendingTasksSummary(lists: List<TaskListWithTasks>, today: LocalDate): String {
    val pending = lists.flatMap { it.tasks }.filter { !it.isCompleted }
    if (pending.isEmpty()) return "Nothing on your lists. All clear."
    val overdue = pending.count { it.getUrgencyLevel(today) == TaskUrgency.OVERDUE }
    val dueToday = pending.count { it.getUrgencyLevel(today) == TaskUrgency.DUE_TODAY }
    val nextDue = pending.filter { it.dueDate != null }.minByOrNull { it.dueDate ?: LocalDate.MAX }
    return buildString {
        append("${pending.size} open task${if (pending.size != 1) "s" else ""}")
        if (overdue > 0) append(" · $overdue overdue")
        if (dueToday > 0) append(" · $dueToday due today")
        if (nextDue != null) append(" · Next: ${nextDue.title}")
    }
}

/** What an Undo on the phone's snackbar takes back. */
internal enum class PhoneUndoKind { COMPLETE, DELETE, RESCHEDULE }

/** The snackbar line that goes with an Undo offer. */
internal fun phoneUndoLabel(kind: PhoneUndoKind, title: String, rescheduleMessage: String? = null): String =
    when (kind) {
        PhoneUndoKind.COMPLETE -> "Task completed"
        PhoneUndoKind.DELETE -> "Deleted \"$title\""
        PhoneUndoKind.RESCHEDULE -> rescheduleMessage ?: "Moved \"$title\""
    }
