package com.example.todowallapp.capture

import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.isPurchasesList
import com.example.todowallapp.viewmodel.normalizeCategoryKey

/*
 * What the day planner is told about purchases. Purchases are never scheduled one by one: the
 * planner gets only how many things there are to buy in each category, and which tasks wait on
 * parts (the tasks carry that themselves, see ExistingTaskRef.waitingOn). Plain code, no Android.
 */

/** Shown for open needs that have no category yet. */
internal const val UNSORTED_CATEGORY_LABEL = "Unsorted"

/**
 * A short block for the day plan prompt, or null when there are no open needs.
 *
 * Open needs (not bought, not wishes) that are not yet ordered are counted per category, most
 * first, then by name, with the ones that have no category as "Unsorted" last: "Things to buy:
 * Hardware 4, Groceries/Health 2, Unsorted 3." Categories are compared with [normalizeCategoryKey]
 * and shown as first spelled. Needs that are ordered and waiting are one more line, "On order: 2."
 */
fun dayPlanPurchaseContext(lists: List<TaskListWithTasks>): String? {
    val needs = lists.filter { it.taskList.isPurchasesList() }
        .flatMap { it.tasks }
        .filter { !it.isCompleted && it.purchase.kind == PurchaseKind.NEED }
    val (onOrder, toBuy) = needs.partition { it.purchase.ordered }
    if (needs.isEmpty()) return null

    val byKey = LinkedHashMap<String, Pair<String, Int>>()
    var unsorted = 0
    for (task in toBuy) {
        val category = task.purchase.category?.trim().orEmpty()
        if (category.isEmpty()) {
            unsorted++
            continue
        }
        val key = normalizeCategoryKey(category)
        val (label, count) = byKey[key] ?: (category to 0)
        byKey[key] = label to count + 1
    }
    val parts = byKey.values
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase() })
        .map { (label, count) -> "$label $count" }
        .toMutableList()
    if (unsorted > 0) parts += "$UNSORTED_CATEGORY_LABEL $unsorted"

    return listOfNotNull(
        parts.takeIf { it.isNotEmpty() }?.let { "Things to buy: ${it.joinToString(", ")}." },
        onOrder.size.takeIf { it > 0 }?.let { "On order: $it." }
    ).joinToString("\n")
}
