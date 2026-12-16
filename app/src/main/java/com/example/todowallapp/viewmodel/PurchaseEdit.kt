package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseLink
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskMetadata

/*
 * Editing one purchase by hand on the phone, as pure data and rules. No Android and no UI, so it can be
 * unit tested. The sheet in the UI builds a [PurchaseInfo] from its fields and the ViewModel saves it
 * through [notesWithPurchaseDetails].
 */

/** What identifies a link: the list, plus the task when it points at one. The saved title is left out. */
private fun linkIdentity(link: PurchaseLink?): Pair<String, String?>? = when (link) {
    null -> null
    is PurchaseLink.ToList -> link.listId to null
    is PurchaseLink.ToTask -> link.listId to link.taskId
}

/** True when [a] and [b] point at the same place. A renamed project keeps the same ids, so it still counts as the same. */
fun sameLinkTarget(a: PurchaseLink?, b: PurchaseLink?): Boolean = linkIdentity(a) == linkIdentity(b)

/**
 * The manually-set rule. True when [after] has a different category from [before] (compared with
 * [normalizeCategoryKey], so case and spaces do not count) or a different link (compared by list id and
 * task id, not by title). Need or wish and quantity never count.
 */
fun categoryOrLinkChanged(before: PurchaseInfo, after: PurchaseInfo): Boolean =
    normalizeCategoryKey(before.category) != normalizeCategoryKey(after.category) ||
        !sameLinkTarget(before.link, after.link)

/**
 * The purchase to save after the user edited an item by hand. Need or wish, quantity, category and link come
 * from [edited]; ordered and processed stay as they were in [before]. The "manually set" flag is on when it
 * already was, or when the category or link changed (see [categoryOrLinkChanged]); the app never clears it.
 * A quantity of 1 or less is saved as no quantity, and a blank category as none.
 */
fun purchaseAfterEdit(before: PurchaseInfo, edited: PurchaseInfo): PurchaseInfo = before.copy(
    link = edited.link,
    category = edited.category?.trim()?.takeIf { it.isNotEmpty() },
    kind = edited.kind,
    quantity = edited.quantity?.takeIf { it > 1 },
    manuallySet = before.manuallySet || categoryOrLinkChanged(before, edited)
)

/**
 * The raw notes text to save so that [task] carries [edited] (see [purchaseAfterEdit]). The recurrence,
 * priority, time of day and the user's own notes are written back as they are.
 */
fun notesWithPurchaseDetails(task: Task, edited: PurchaseInfo): String =
    TaskMetadata.encode(
        task.cleanNotes,
        task.recurrenceRule,
        task.priority,
        task.preferredTime,
        purchaseAfterEdit(task.purchase, edited)
    )

/**
 * The categories to offer as chips on the edit sheet: every category used by any item on the Purchases list
 * (open, ordered, wishes and bought alike), one per [normalizeCategoryKey], as first spelled, sorted by name
 * ignoring case.
 */
fun purchaseCategoryChoices(tasks: List<Task>): List<String> {
    val firstSpelling = LinkedHashMap<String, String>()
    for (task in tasks) {
        val category = task.purchase.category?.trim().orEmpty()
        if (category.isEmpty()) continue
        firstSpelling.getOrPut(normalizeCategoryKey(category)) { category }
    }
    return firstSpelling.values.sortedBy { it.lowercase() }
}

/**
 * The category a typed entry means: null for a blank entry, the existing spelling from [choices] when the
 * entry matches one ignoring case and spaces, otherwise the entry trimmed.
 */
fun categoryFromTypedText(typed: String, choices: List<String>): String? {
    val text = typed.trim()
    if (text.isEmpty()) return null
    val key = normalizeCategoryKey(text)
    return choices.firstOrNull { normalizeCategoryKey(it) == key } ?: text
}

/**
 * How the current link reads on the edit sheet: "None", "For Car repair" for a list, or
 * "For Replace front pads (Car repair)" for a task. [listTitle] and [taskTitle] are the current names when
 * known; otherwise the title saved in the link is used.
 */
fun purchaseLinkSummary(link: PurchaseLink?, listTitle: String?, taskTitle: String?): String = when (link) {
    null -> "None"
    is PurchaseLink.ToList -> "For " + (listTitle?.takeIf { it.isNotBlank() } ?: link.title).ifBlank { "a project" }
    is PurchaseLink.ToTask -> {
        val task = (taskTitle?.takeIf { it.isNotBlank() } ?: link.title).ifBlank { "a task" }
        val list = listTitle?.takeIf { it.isNotBlank() }
        if (list != null) "For $task ($list)" else "For $task"
    }
}
