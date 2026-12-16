package com.example.todowallapp.data.repository

import com.example.todowallapp.data.model.PURCHASES_LIST_TITLE
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.isPurchasesList

/** The Purchases list among [lists], or null if there is none. With two matches, the first wins. */
fun findPurchasesList(lists: List<TaskList>): TaskList? = lists.firstOrNull { it.isPurchasesList() }

/**
 * Returns the Purchases list from [knownLists], or creates it in Google Tasks when it is missing.
 * A failed create comes back as a failure so the caller can say so and try again later.
 */
suspend fun ensurePurchasesList(
    tasks: TasksRepository,
    knownLists: List<TaskList>
): Result<TaskList> {
    findPurchasesList(knownLists)?.let { return Result.success(it) }
    return tasks.createTaskList(PURCHASES_LIST_TITLE)
}
