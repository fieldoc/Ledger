package com.example.todowallapp.data.model

import java.time.LocalDate

/*
 * Pure helpers that join the Purchases list to the project lists and tasks it is bought for.
 * No Android and no UI, so the wall and the phone use the same counts and the same wording.
 */

/**
 * How many open needs (wishes never count) wait on one task or one list.
 *
 * @property toBuy purchases not yet bought and not yet ordered
 * @property ordered purchases ordered and waiting to arrive
 */
data class PurchaseCount(val toBuy: Int, val ordered: Int) {
    val total: Int get() = toBuy + ordered
}

/**
 * The open needs bound to a single task, counted by that task's id. Only items in the
 * Purchases list that are not bought (not completed), are needs (a wish holds nothing up), and
 * whose link is [PurchaseLink.ToTask] count. A task with nothing waiting on it has no entry.
 */
fun purchaseCountsByTask(lists: List<TaskListWithTasks>): Map<String, PurchaseCount> =
    countOpenPurchasesBy(lists) { link -> (link as? PurchaseLink.ToTask)?.taskId }

/**
 * The open needs bound to a whole list, counted by that list's id. Same rules as
 * [purchaseCountsByTask], for links that are [PurchaseLink.ToList].
 */
fun purchaseCountsByList(lists: List<TaskListWithTasks>): Map<String, PurchaseCount> =
    countOpenPurchasesBy(lists) { link -> (link as? PurchaseLink.ToList)?.listId }

private fun countOpenPurchasesBy(
    lists: List<TaskListWithTasks>,
    keyOf: (PurchaseLink) -> String?
): Map<String, PurchaseCount> {
    val toBuy = mutableMapOf<String, Int>()
    val ordered = mutableMapOf<String, Int>()
    for (list in lists) {
        if (!list.taskList.isPurchasesList()) continue
        for (task in list.tasks) {
            if (task.isCompleted || task.purchase.kind == PurchaseKind.WISH) continue
            val key = task.purchase.link?.let(keyOf) ?: continue
            val bucket = if (task.purchase.ordered) ordered else toBuy
            bucket[key] = (bucket[key] ?: 0) + 1
        }
    }
    return (toBuy.keys + ordered.keys).associateWith { key ->
        PurchaseCount(toBuy = toBuy[key] ?: 0, ordered = ordered[key] ?: 0)
    }
}

/**
 * The short, quiet text for a task or list that purchases wait on: "1 thing to buy",
 * "3 things to buy", "2 ordered", or "1 to buy, 1 ordered". Null when nothing is waiting.
 */
fun purchaseLabel(count: PurchaseCount): String? = when {
    count.total <= 0 -> null
    count.ordered == 0 -> if (count.toBuy == 1) "1 thing to buy" else "${count.toBuy} things to buy"
    count.toBuy == 0 -> "${count.ordered} ordered"
    else -> "${count.toBuy} to buy, ${count.ordered} ordered"
}

/**
 * The Purchases list in the order it is shown: open needs first (not bought before ordered),
 * then open wishes (same rule), then bought items. Inside each group the normal task order
 * applies ([taskDisplayComparator]). The result is flat: a purchase that has a parent keeps its
 * [Task.parentId], and the caller groups children under parents as it does for any list.
 */
fun orderPurchasesForDisplay(tasks: List<Task>, today: LocalDate = LocalDate.now()): List<Task> {
    // A bought item sorts on being bought alone; its leftover ordered and wish tags do not matter.
    val groups = compareBy<Task>(
        { it.isCompleted },
        { !it.isCompleted && it.purchase.kind == PurchaseKind.WISH },
        { !it.isCompleted && it.purchase.ordered }
    )
    return tasks.sortedWith(groups.then(taskDisplayComparator(today)))
}
