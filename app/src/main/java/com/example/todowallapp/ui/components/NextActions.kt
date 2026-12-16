package com.example.todowallapp.ui.components

import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskUrgency
import com.example.todowallapp.data.model.isPurchasesListTitle
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class SpotlightTask(
    val task: Task,
    val listName: String,
    val subtaskCount: Int,
    val subtaskCompleted: Int
)

/**
 * Priority cascade for selecting the single most actionable task:
 * 1. Overdue tasks (oldest due date first)
 * 2. Due-today tasks
 * 3. Due-soon tasks (within 3 days)
 * 4. Tasks with due dates (nearest first)
 * 5. Tasks without due dates (by position — first in list)
 *
 * A purchase is never picked: it can only be done at a store, so the Purchases list (matched by
 * its list title in each pair) is skipped.
 */
fun computeNextAction(
    allTasks: List<Pair<String, Task>>,
    subtaskCounts: Map<String, Pair<Int, Int>>
): SpotlightTask? = computeNextActions(allTasks, subtaskCounts, limit = 1).firstOrNull()

/**
 * The first [limit] tasks in the same priority cascade as [computeNextAction]. The quiet ambient
 * tier shows two or three of these as faint text (design decision 9).
 */
fun computeNextActions(
    allTasks: List<Pair<String, Task>>,
    subtaskCounts: Map<String, Pair<Int, Int>>,
    limit: Int
): List<SpotlightTask> {
    if (allTasks.isEmpty() || limit <= 0) return emptyList()

    val today = LocalDate.now()
    val scored = allTasks
        .filter { (listTitle, task) ->
            !task.isCompleted && task.parentId == null && !isPurchasesListTitle(listTitle)
        }
        .sortedWith(
            compareBy<Pair<String, Task>> { (_, task) ->
                when (task.getUrgencyLevel()) {
                    TaskUrgency.OVERDUE -> 0
                    TaskUrgency.DUE_TODAY -> 1
                    TaskUrgency.DUE_SOON -> 2
                    TaskUrgency.NORMAL -> 3
                    TaskUrgency.COMPLETED -> 4
                }
            }.thenBy { (_, task) ->
                task.dueDate?.let { ChronoUnit.DAYS.between(today, it) } ?: Long.MAX_VALUE
            }
        )

    return scored.take(limit).map { (listName, task) ->
        val (total, completed) = subtaskCounts[task.id] ?: (0 to 0)
        SpotlightTask(task, listName, total, completed)
    }
}
