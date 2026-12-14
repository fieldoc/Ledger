package com.example.todowallapp.viewmodel

/**
 * Remembers which tasks the user has changed on the wall, so a sync never writes an older copy
 * from Google over them.
 *
 * A key is a task id, or `"order:<listId>"` for a reorder of that list. A key is protected while a
 * change to it is still being saved, and also if a change to it started or finished after a sync
 * began fetching. The second rule closes the gap where a sync fetched a task, the user completed
 * it, the save finished, and only then did the sync land with the old copy.
 *
 * Counted rather than a plain set, so two changes to one task do not unprotect it when the first
 * save returns. Safe to call from any thread.
 */
internal class InFlightChanges {
    private var sequence = 0L
    private val pendingCounts = HashMap<String, Int>()
    private val lastChangeAt = HashMap<String, Long>()

    /** Call when a fetch starts; pass the result to [protectedSince] when its result is merged. */
    @Synchronized
    fun mark(): Long = sequence

    /** A change to [key] starts saving. */
    @Synchronized
    fun begin(key: String) {
        sequence++
        pendingCounts[key] = (pendingCounts[key] ?: 0) + 1
        lastChangeAt[key] = sequence
    }

    /** The save for [key] has returned, successfully or not. */
    @Synchronized
    fun end(key: String) {
        sequence++
        val remaining = (pendingCounts[key] ?: 0) - 1
        if (remaining > 0) pendingCounts[key] = remaining else pendingCounts.remove(key)
        lastChangeAt[key] = sequence
        trim()
    }

    /** A change to [key] that has no save of its own, such as one step of a reorder. */
    @Synchronized
    fun touch(key: String) {
        sequence++
        lastChangeAt[key] = sequence
    }

    /** Keys still saving, plus keys changed after [mark] was taken. */
    @Synchronized
    fun protectedSince(mark: Long): Set<String> {
        val keys = HashSet<String>(pendingCounts.keys)
        for ((key, at) in lastChangeAt) {
            if (at > mark) keys += key
        }
        return keys
    }

    private fun trim() {
        if (lastChangeAt.size <= MAX_REMEMBERED) return
        val removable = lastChangeAt.entries
            .filter { it.key !in pendingCounts }
            .sortedBy { it.value }
            .take(lastChangeAt.size - MAX_REMEMBERED)
        for (entry in removable) lastChangeAt.remove(entry.key)
    }

    private companion object {
        const val MAX_REMEMBERED = 200
    }
}

/** Key for "the order of this list is being changed". */
internal fun orderKey(listId: String): String = "order:$listId"
