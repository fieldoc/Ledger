package com.example.todowallapp.data.model

import java.time.LocalDateTime
import java.time.LocalDate

/**
 * Represents a single task from Google Tasks
 */
data class Task(
    val id: String,
    val title: String,
    val notes: String? = null,
    val dueDate: LocalDate? = null,
    val isCompleted: Boolean = false,
    val completedAt: LocalDateTime? = null,
    val position: String = "", // Google Tasks uses position for ordering
    val parentId: String? = null, // For subtasks
    val updatedAt: LocalDateTime = LocalDateTime.now(),
    /** Recurrence rule decoded from notes-field metadata tag. */
    val recurrenceRule: RecurrenceRule? = null,
    /** Priority decoded from notes-field metadata tag. */
    val priority: TaskPriority = TaskPriority.NORMAL,
    /** User-visible notes with ||...|| metadata tags stripped. */
    val cleanNotes: String? = null,
    /** Preferred time-of-day decoded from ||PREFERRED:morning|| metadata tag. */
    val preferredTime: String? = null,
    /** Purchase fields decoded from the notes-field tags; [PurchaseInfo.EMPTY] for an ordinary task. */
    val purchase: PurchaseInfo = PurchaseInfo.EMPTY
) {
    /**
     * Where this purchase stands: bought when Google has the task completed, ordered when the
     * ordered tag is set on an open task, otherwise not bought.
     */
    fun purchaseState(): PurchaseState = when {
        isCompleted -> PurchaseState.BOUGHT
        purchase.ordered -> PurchaseState.ORDERED
        else -> PurchaseState.NOT_BOUGHT
    }

    /**
     * Determines the urgency level of the task based on due date
     */
    fun getUrgencyLevel(today: LocalDate = LocalDate.now()): TaskUrgency {
        if (isCompleted) return TaskUrgency.COMPLETED
        if (dueDate == null) return TaskUrgency.NORMAL

        val daysUntilDue = java.time.temporal.ChronoUnit.DAYS.between(today, dueDate)

        return when {
            daysUntilDue < 0 -> TaskUrgency.OVERDUE
            daysUntilDue == 0L -> TaskUrgency.DUE_TODAY
            daysUntilDue <= 2 -> TaskUrgency.DUE_SOON
            else -> TaskUrgency.NORMAL
        }
    }
}

private fun urgencySortRank(urgency: TaskUrgency): Int {
    return when (urgency) {
        TaskUrgency.OVERDUE -> 0
        TaskUrgency.DUE_TODAY -> 1
        TaskUrgency.DUE_SOON -> 2
        TaskUrgency.NORMAL -> 3
        TaskUrgency.COMPLETED -> 4
    }
}

private fun prioritySortRank(priority: TaskPriority): Int = when (priority) {
    TaskPriority.HIGH -> 0
    TaskPriority.MEDIUM -> 1
    TaskPriority.NORMAL -> 2
}

fun taskDisplayComparator(today: LocalDate = LocalDate.now()): Comparator<Task> {
    return compareBy<Task> { it.isCompleted }
        .thenBy { urgencySortRank(it.getUrgencyLevel(today)) }
        .thenBy { prioritySortRank(it.priority) }
        .thenBy { it.dueDate ?: LocalDate.MAX }
        .thenBy { it.position.ifBlank { "~" } }
        .thenByDescending { it.updatedAt }
}

/** One task with its sort keys worked out once, so comparing two tasks allocates nothing. */
private class SortEntry(val task: Task, today: LocalDate) {
    val completed = task.isCompleted
    val urgencyRank = urgencySortRank(task.getUrgencyLevel(today))
    val priorityRank = prioritySortRank(task.priority)
    val dueDate: LocalDate = task.dueDate ?: LocalDate.MAX
    val position: String = task.position.ifBlank { "~" }
    val updatedAt = task.updatedAt
}

private val SORT_ENTRY_ORDER: Comparator<SortEntry> = compareBy<SortEntry> { it.completed }
    .thenBy { it.urgencyRank }
    .thenBy { it.priorityRank }
    .thenBy { it.dueDate }
    .thenBy { it.position }
    .thenByDescending { it.updatedAt }

/** Same order as [taskDisplayComparator], but each task's keys are computed once, not per comparison. */
fun sortTasksForDisplay(tasks: List<Task>, today: LocalDate = LocalDate.now()): List<Task> {
    if (tasks.size < 2) return tasks.toList()
    return tasks.map { SortEntry(it, today) }.sortedWith(SORT_ENTRY_ORDER).map { it.task }
}

/**
 * Urgency levels for visual styling
 */
enum class TaskUrgency {
    COMPLETED,  // Task is done
    OVERDUE,    // Past due date
    DUE_TODAY,  // Due today
    DUE_SOON,   // Due within 2 days
    NORMAL      // No urgency
}

/**
 * Represents a Google Tasks list
 */
data class TaskList(
    val id: String,
    val title: String,
    val updatedAt: LocalDateTime = LocalDateTime.now()
)

/**
 * Quick filter categories for cross-list task filtering
 */
enum class TaskFilter {
    OVERDUE, DUE_TODAY, DUE_THIS_WEEK, HIGH_PRIORITY, RECURRING
}

/**
 * Mock data for development and preview
 */
object MockData {
    val sampleTasks = listOf(
        Task(
            id = "1",
            title = "Review project proposal",
            notes = "Check budget and timeline sections",
            dueDate = LocalDate.now(),
            isCompleted = false
        ),
        Task(
            id = "2",
            title = "Call dentist for appointment",
            dueDate = LocalDate.now().plusDays(1),
            isCompleted = false
        ),
        Task(
            id = "3",
            title = "Buy groceries",
            notes = "Milk, eggs, bread, vegetables",
            dueDate = LocalDate.now().plusDays(2),
            isCompleted = false
        ),
        Task(
            id = "4",
            title = "Send invoice to client",
            dueDate = LocalDate.now().minusDays(1),
            isCompleted = false
        ),
        Task(
            id = "5",
            title = "Prepare presentation slides",
            notes = "Q4 performance review",
            dueDate = LocalDate.now().plusDays(5),
            isCompleted = false
        ),
        Task(
            id = "6",
            title = "Water the plants",
            isCompleted = true,
            completedAt = LocalDateTime.now().minusHours(2)
        ),
        Task(
            id = "7",
            title = "Schedule team meeting",
            notes = "Discuss sprint planning",
            dueDate = LocalDate.now().plusDays(3),
            isCompleted = false
        )
    )

    val sampleTaskList = TaskList(
        id = "default",
        title = "My Tasks"
    )
}
