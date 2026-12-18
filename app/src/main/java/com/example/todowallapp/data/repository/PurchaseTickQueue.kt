package com.example.todowallapp.data.repository

import android.content.Context
import androidx.core.content.edit
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Somewhere to keep one piece of text. The phone uses SharedPreferences; tests use memory. */
interface TextStorage {
    fun read(): String?
    fun write(text: String)
}

/** [TextStorage] in one SharedPreferences value. Writes are committed at once, so a killed app keeps them. */
class PrefsTextStorage(context: Context, prefName: String, private val key: String) : TextStorage {
    private val prefs = context.applicationContext.getSharedPreferences(prefName, Context.MODE_PRIVATE)

    override fun read(): String? = prefs.getString(key, null)

    override fun write(text: String) {
        prefs.edit(commit = true) { putString(key, text) }
    }
}

/**
 * One tick on a purchase that has not reached Google yet: the user wants the item bought
 * ([wantBought] true) or open again (false).
 *
 * @property sequence grows with every tick, so a send can tell whether the user ticked again meanwhile
 * @property title kept so a failure can name the item even when the task is gone
 * @property failedPasses how many sending passes failed for a reason other than "no connection"
 * @property lastFailureAtMillis when the last of those failed, so a pass does not retry at once
 */
data class PurchaseTick(
    val taskId: String,
    val taskListId: String,
    val title: String,
    val wantBought: Boolean,
    val sequence: Long,
    val queuedAtMillis: Long,
    val failedPasses: Int = 0,
    val lastFailureAtMillis: Long? = null
)

/** What is saved: the ticks, and the last sequence number handed out, which never goes backwards. */
class PurchaseTickQueueFile(
    val lastSequence: Long = 0L,
    val entries: List<PurchaseTick>? = null
)

/**
 * The ticks on purchases that still have to be sent to Google, kept on the phone so they survive
 * the app being killed. One entry per task: a second tick on the same item replaces the first
 * (the latest wish wins) and gets a new sequence number. Safe to call from any thread.
 */
class PurchaseTickQueue(
    private val storage: TextStorage,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val gson: Gson = Gson()
) {
    private var lastSequence: Long
    private var items: List<PurchaseTick>
    private val _entries: MutableStateFlow<List<PurchaseTick>>

    init {
        val saved = runCatching {
            storage.read()?.let { gson.fromJson(it, PurchaseTickQueueFile::class.java) }
        }.getOrNull()
        val loaded = saved?.entries.orEmpty().filter { runCatching { it.taskId.isNotEmpty() }.getOrDefault(false) }
        items = loaded.sortedBy { it.sequence }
        lastSequence = maxOf(saved?.lastSequence ?: 0L, items.maxOfOrNull { it.sequence } ?: 0L)
        _entries = MutableStateFlow(items)
    }

    /** The waiting ticks, oldest first. Changes whenever one is added, sent or dropped. */
    val entries: StateFlow<List<PurchaseTick>> = _entries.asStateFlow()

    /** Puts a tick on [taskId], replacing any earlier one for it. */
    @Synchronized
    fun enqueue(taskId: String, taskListId: String, title: String, wantBought: Boolean): PurchaseTick {
        val tick = PurchaseTick(
            taskId = taskId,
            taskListId = taskListId,
            title = title,
            wantBought = wantBought,
            sequence = lastSequence + 1,
            queuedAtMillis = clock()
        )
        lastSequence = tick.sequence
        persist(items.filterNot { it.taskId == taskId } + tick)
        return tick
    }

    @Synchronized
    fun get(taskId: String): PurchaseTick? = items.firstOrNull { it.taskId == taskId }

    @Synchronized
    fun snapshot(): List<PurchaseTick> = items

    /** What each waiting task should be: bought (true) or open (false). */
    @Synchronized
    fun wanted(): Map<String, Boolean> = items.associate { it.taskId to it.wantBought }

    /** Removes the entry only if it is still the one with [sequence]. Returns whether it was removed. */
    @Synchronized
    fun remove(taskId: String, sequence: Long): Boolean {
        if (items.none { it.taskId == taskId && it.sequence == sequence }) return false
        persist(items.filterNot { it.taskId == taskId })
        return true
    }

    /** Removes whatever entry [taskId] has, for a task that no longer exists. */
    @Synchronized
    fun removeTask(taskId: String): Boolean {
        if (items.none { it.taskId == taskId }) return false
        persist(items.filterNot { it.taskId == taskId })
        return true
    }

    /**
     * Counts one failed pass against the entry with [sequence]. Returns the updated entry, or null
     * if that entry has gone or was replaced by a newer tick (which starts with a clean count).
     */
    @Synchronized
    fun recordFailure(taskId: String, sequence: Long): PurchaseTick? {
        val current = items.firstOrNull { it.taskId == taskId && it.sequence == sequence } ?: return null
        val updated = current.copy(failedPasses = current.failedPasses + 1, lastFailureAtMillis = clock())
        persist(items.map { if (it.taskId == taskId) updated else it })
        return updated
    }

    private fun persist(newItems: List<PurchaseTick>) {
        items = newItems.sortedBy { it.sequence }
        _entries.value = items
        // The queue still works in memory if the disk write fails.
        runCatching { storage.write(gson.toJson(PurchaseTickQueueFile(lastSequence, items))) }
    }
}
