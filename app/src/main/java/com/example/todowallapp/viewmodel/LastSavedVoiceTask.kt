package com.example.todowallapp.viewmodel

import com.example.todowallapp.capture.repository.ExistingTaskRef

/**
 * The one task the last voice add saved, so a follow-up "actually make that Friday" changes it
 * in place instead of saving a second copy. It is forgotten after [keepForMs] (two minutes), so
 * an amendment much later is saved as a new task rather than changing something long gone from
 * the user's mind. Both modes keep one each; neither is shared.
 */
internal class LastSavedVoiceTask(
    private val keepForMs: Long = KEEP_FOR_MS,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var ref: ExistingTaskRef? = null
    private var savedAt = 0L

    /** Remembers [task], or forgets the last one when it is null. */
    fun set(task: ExistingTaskRef?) {
        ref = task
        savedAt = now()
    }

    fun clear() {
        ref = null
    }

    /** The remembered task, or null when there is none or it is over two minutes old. */
    fun current(): ExistingTaskRef? {
        val task = ref ?: return null
        if (now() - savedAt > keepForMs) {
            ref = null
            return null
        }
        return task
    }

    companion object {
        const val KEEP_FOR_MS = 2 * 60 * 1000L

        /** The task an add saved, when it saved exactly one task and no calendar events. */
        fun from(summary: com.example.todowallapp.capture.VoiceAddSummary): ExistingTaskRef? =
            summary.savedTasks.singleOrNull()?.takeIf { summary.events == 0 }
    }
}
