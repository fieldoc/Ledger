package com.example.todowallapp.viewmodel

/**
 * Which next copy belongs to which completion, so Undo deletes the copy its own completion made
 * and never one from an earlier completion of the same repeating task.
 *
 * A record lives only while Undo can still use it: [record] keeps a copy only when the completion's
 * undo offer is still open (or an Undo is already waiting for it), and every completion overwrites
 * or clears the task's earlier record. [forgetExcept] clears the rest when an offer ends (timeout,
 * dismissed, replaced by a newer completion).
 *
 * Call it from one thread (the ViewModel's main thread); it holds no lock.
 */
internal class NextCopyLedger {
    private val copyIdByTaskId = HashMap<String, String>()

    /**
     * A completion of [taskId] finished. [copyId] is the next copy it made, or null when it made
     * none. The earlier record for the task is always dropped; the new one is kept only when
     * [undoCanUseIt].
     */
    fun record(taskId: String, copyId: String?, undoCanUseIt: Boolean) {
        if (copyId != null && undoCanUseIt) copyIdByTaskId[taskId] = copyId else copyIdByTaskId.remove(taskId)
    }

    /** The copy for [taskId], removed so it can be used once. Null when there is none. */
    fun take(taskId: String): String? = copyIdByTaskId.remove(taskId)

    /** An undo offer has ended: forgets every record except those for tasks in [keep] (an Undo is waiting on them). */
    fun forgetExcept(keep: Set<String>) {
        copyIdByTaskId.keys.retainAll(keep)
    }

    /** For tests and checks. */
    fun peek(taskId: String): String? = copyIdByTaskId[taskId]
}
