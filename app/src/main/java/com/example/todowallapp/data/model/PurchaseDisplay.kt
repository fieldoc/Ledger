package com.example.todowallapp.data.model

/*
 * Pure text and notes helpers for showing and changing one purchase on the phone. No Android and
 * no UI, so they can be unit tested.
 */

/** The title with its quantity, "Brake pads × 2". A quantity of 1, or none, adds nothing. */
fun purchaseTitleText(title: String, quantity: Int?): String =
    if (quantity != null && quantity > 1) "$title × $quantity" else title

/**
 * The quiet line under a purchase's title: its category when set, then "Ordered" while it is
 * ordered and waiting, then its spec from the notes. Null when there is nothing to say, which is
 * the case for an item the nightly job has not sorted yet. A bought item shows only its category.
 */
fun purchaseSupportingText(task: Task): String? {
    val open = !task.isCompleted
    val parts = listOfNotNull(
        task.purchase.category?.trim()?.takeIf { it.isNotEmpty() },
        "Ordered".takeIf { open && task.purchase.ordered },
        task.cleanNotes?.trim()?.takeIf { open && it.isNotEmpty() }
    )
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/**
 * The raw notes text to save so that [task] is (or is no longer) ordered. Every other tag
 * (recurrence, priority, time of day, link, category, need or wish, quantity, the nightly job's
 * flags) and the user's own notes are written back as they are. It does not touch the "manually
 * set" flag: ordering an item is not a change of category, link or list.
 */
fun notesWithPurchaseOrdered(task: Task, ordered: Boolean): String =
    TaskMetadata.encode(
        task.cleanNotes,
        task.recurrenceRule,
        task.priority,
        task.preferredTime,
        task.purchase.copy(ordered = ordered)
    )
