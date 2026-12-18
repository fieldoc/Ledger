package com.example.todowallapp.data.repository

import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.TaskMetadata
import com.google.gson.Gson
import java.time.LocalDateTime

/** One purchase as saved for offline use: raw notes, so the purchase tags can be read back. */
class CachedPurchaseTask(
    val id: String = "",
    val title: String = "",
    val notes: String? = null,
    val completed: Boolean = false,
    val position: String = "",
    val parentId: String? = null
)

/** The Purchases list as last read from Google, with when it was read. */
class CachedPurchases(
    val listId: String = "",
    val listTitle: String = "",
    val savedAtMillis: Long = 0L,
    val tasks: List<CachedPurchaseTask>? = null
)

/** The saved copy of [list], made from the tasks exactly as Google returned them. */
fun cachedPurchasesOf(list: TaskListWithTasks, savedAtMillis: Long): CachedPurchases = CachedPurchases(
    listId = list.taskList.id,
    listTitle = list.taskList.title,
    savedAtMillis = savedAtMillis,
    tasks = list.tasks.map { task ->
        CachedPurchaseTask(
            id = task.id,
            title = task.title,
            notes = task.notes,
            completed = task.isCompleted,
            position = task.position,
            parentId = task.parentId
        )
    }
)

/** The saved list as the app's own model, with every tag in the notes read again. */
fun CachedPurchases.toTaskList(): TaskListWithTasks = TaskListWithTasks(
    taskList = TaskList(id = listId, title = listTitle),
    tasks = tasks.orEmpty().map { saved ->
        val decoded = TaskMetadata.decode(saved.notes)
        Task(
            id = saved.id,
            title = saved.title,
            notes = saved.notes,
            isCompleted = saved.completed,
            position = saved.position,
            parentId = saved.parentId,
            updatedAt = LocalDateTime.MIN,
            recurrenceRule = decoded.recurrenceRule,
            priority = decoded.priority,
            cleanNotes = decoded.cleanNotes,
            preferredTime = decoded.preferredTime,
            purchase = decoded.purchase
        )
    }
)

/**
 * The Purchases list saved after every good load, so the phone can show it (and the store trip
 * can run) when it opens with no connection. Only this one list is kept.
 */
class PurchasesCache(
    private val storage: TextStorage,
    private val gson: Gson = Gson()
) {
    /** The saved list, or null if none was saved or the saved text cannot be read. */
    fun read(): CachedPurchases? = runCatching {
        storage.read()?.let { gson.fromJson(it, CachedPurchases::class.java) }
    }.getOrNull()?.takeIf { it.listId.isNotEmpty() }

    fun write(purchases: CachedPurchases) {
        storage.write(gson.toJson(purchases))
    }
}
