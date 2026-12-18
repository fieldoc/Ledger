package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.PurchaseLink
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskListWithTasks

/*
 * The store trip, as pure data: which categories to offer, and for one choice the rows to show,
 * grouped and merged. No Android and no UI, so it can be unit tested.
 */

/** What a trip covers: every category, or one (by its [Category.key], see [normalizeCategoryKey]). */
sealed interface TripScope {
    object Everything : TripScope
    data class Category(val key: String) : TripScope
}

/** A category that has open needs. [label] is the first spelling met; [openCount] counts items, not rows. */
data class TripCategory(val key: String, val label: String, val openCount: Int)

/**
 * One row of the trip: all the items that are the same thing, merged. [quantity] is their sum (an item
 * with no quantity counts as 1). Ticking the row ticks every task in [tasks].
 */
data class TripRow(
    val key: String,
    val title: String,
    val quantity: Int,
    val category: String?,
    val specs: List<String>,
    val tasks: List<Task>
) {
    /** Shown as bought only when every item in it is bought. */
    val bought: Boolean get() = tasks.all { it.isCompleted }
}

/** The rows bought for one project, under a title such as "For Car repair". */
data class TripGroup(val key: String, val title: String, val rows: List<TripRow>)

/** Unsorted rows first, then one group per project, "No project" last. */
data class TripSection(val unsorted: List<TripRow>, val groups: List<TripGroup>) {
    val rowCount: Int get() = unsorted.size + groups.sumOf { it.rows.size }
    val isEmpty: Boolean get() = rowCount == 0
}

data class StoreTrip(val needs: TripSection, val wishes: TripSection)

private const val NO_PROJECT_KEY = "none"

/** A category compared ignoring case and spaces: "Groceries / Health" and "groceries/health" are one. */
fun normalizeCategoryKey(category: String?): String =
    category.orEmpty().lowercase().filterNot { it.isWhitespace() }

/** A title compared ignoring case, spaces and punctuation. A title with nothing else left keeps its own text. */
fun normalizeItemTitle(title: String): String {
    val stripped = title.lowercase().filter { it.isLetterOrDigit() }
    return stripped.ifEmpty { title.lowercase().trim() }
}

private fun isOpenNeed(task: Task): Boolean =
    !task.isCompleted && !task.purchase.ordered && task.purchase.kind == PurchaseKind.NEED

/** How many open needs there are in all, which is what "Everything" covers. */
fun openNeedCount(tasks: List<Task>): Int = tasks.count(::isOpenNeed)

/** The categories that have open needs, with their counts, ordered by name. */
fun tripCategories(tasks: List<Task>): List<TripCategory> {
    val byKey = LinkedHashMap<String, MutableList<Task>>()
    for (task in tasks) {
        if (!isOpenNeed(task)) continue
        val category = task.purchase.category?.trim().orEmpty()
        if (category.isEmpty()) continue
        byKey.getOrPut(normalizeCategoryKey(category)) { mutableListOf() }.add(task)
    }
    return byKey.map { (key, items) ->
        TripCategory(key, items.first().purchase.category!!.trim(), items.size)
    }.sortedBy { it.label.lowercase() }
}

/** Not sorted yet: no category, or the nightly job has not processed it. These show in every trip. */
private fun isUnsorted(task: Task): Boolean =
    task.purchase.category.isNullOrBlank() || !task.purchase.processed

/**
 * The trip for [scope] over the Purchases list's [tasks].
 *
 * Ordered items are left out. Bought items are left out too, except those whose id is in [tickedIds]
 * (ticked during this trip), which stay in place, shown bought. Wishes come back in their own section,
 * grouped the same way. Unsorted items show in every trip. [projectTitle] gives a link's current name.
 */
fun buildStoreTrip(
    tasks: List<Task>,
    scope: TripScope,
    tickedIds: Set<String> = emptySet(),
    projectTitle: (PurchaseLink) -> String = { it.title }
): StoreTrip {
    val candidates = tasks.filter { task ->
        if (task.isCompleted) task.id in tickedIds else !task.purchase.ordered
    }
    return StoreTrip(
        needs = buildSection(candidates.filter { it.purchase.kind == PurchaseKind.NEED }, scope, projectTitle),
        wishes = buildSection(candidates.filter { it.purchase.kind == PurchaseKind.WISH }, scope, projectTitle)
    )
}

private fun buildSection(items: List<Task>, scope: TripScope, projectTitle: (PurchaseLink) -> String): TripSection {
    val unsorted = items.filter(::isUnsorted)
    val inScope = items.filterNot(::isUnsorted).filter { task ->
        when (scope) {
            TripScope.Everything -> true
            is TripScope.Category -> normalizeCategoryKey(task.purchase.category) == scope.key
        }
    }
    val byProject = LinkedHashMap<String, MutableList<Task>>()
    val titles = HashMap<String, String>()
    for (task in inScope) {
        val link = task.purchase.link
        val key = when (link) {
            null -> NO_PROJECT_KEY
            is PurchaseLink.ToList -> "list:${link.listId}"
            is PurchaseLink.ToTask -> "task:${link.listId}:${link.taskId}"
        }
        byProject.getOrPut(key) { mutableListOf() }.add(task)
        if (link != null && key !in titles) titles[key] = projectTitle(link)
    }
    val groups = byProject.map { (key, list) ->
        val title = if (key == NO_PROJECT_KEY) "No project" else "For " + titles[key].orEmpty().ifBlank { "a project" }
        TripGroup(key, title, mergeRows(list))
    }
    val ordered = groups.filter { it.key != NO_PROJECT_KEY }.sortedBy { it.title.lowercase() } +
        groups.filter { it.key == NO_PROJECT_KEY }
    return TripSection(unsorted = mergeRows(unsorted), groups = ordered)
}

/** Items with the same title (ignoring case, spaces and punctuation) and category become one row. */
private fun mergeRows(items: List<Task>): List<TripRow> {
    val byKey = LinkedHashMap<String, MutableList<Task>>()
    for (task in items) {
        val key = normalizeItemTitle(task.title) + "|" + normalizeCategoryKey(task.purchase.category)
        byKey.getOrPut(key) { mutableListOf() }.add(task)
    }
    return byKey.map { (key, list) ->
        TripRow(
            key = key,
            title = list.first().title,
            quantity = list.sumOf { it.purchase.quantity ?: 1 },
            category = list.first().purchase.category?.trim()?.takeIf { it.isNotEmpty() },
            specs = list.mapNotNull { it.cleanNotes?.trim()?.takeIf { text -> text.isNotEmpty() } }.distinct(),
            tasks = list
        )
    }
}

/** A link's current name: the project list's or task's title as it is now, else the title saved in the link. */
fun projectTitleResolver(lists: List<TaskListWithTasks>): (PurchaseLink) -> String = { link ->
    when (link) {
        is PurchaseLink.ToList -> lists.firstOrNull { it.taskList.id == link.listId }?.taskList?.title
        is PurchaseLink.ToTask -> lists.asSequence()
            .flatMap { it.tasks.asSequence() }
            .firstOrNull { it.id == link.taskId }?.title
    }?.takeIf { it.isNotBlank() } ?: link.title
}

/** "1 tick waiting to send", "3 ticks waiting to send", or null when none wait. */
fun queuedTicksLine(count: Int): String? = when {
    count <= 0 -> null
    count == 1 -> "1 tick waiting to send"
    else -> "$count ticks waiting to send"
}

/**
 * The quiet line when the Purchases list on screen is the saved copy. [time] is the clock time it was saved,
 * already formatted. "Offline" only when the phone has no connection; otherwise the load failed for another reason.
 */
fun cachedListLine(time: String, offline: Boolean): String {
    val lead = if (offline) "Offline." else "Couldn't update."
    // "2:05 p.m." already ends in a full stop.
    return "$lead Showing the list from $time" + if (time.endsWith(".")) "" else "."
}
