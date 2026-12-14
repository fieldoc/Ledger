package com.example.todowallapp.capture

import com.example.todowallapp.data.repository.CalendarRepository

/** "1 event" or "5 events". */
internal fun eventCountLabel(count: Int): String = "$count event${if (count == 1) "" else "s"}"

/** What the undo toast says right after a plan is written to the calendar. */
internal fun planAddedMessage(count: Int): String = "Added ${eventCountLabel(count)} to calendar"

/**
 * What undoing an accepted plan actually did: which events were deleted and which could not be.
 * Both lists hold calendar event ids.
 */
data class PlanUndoOutcome(val removedIds: List<String>, val failedIds: List<String>) {
    val total: Int get() = removedIds.size + failedIds.size
    val allRemoved: Boolean get() = failedIds.isEmpty()

    /**
     * The sentence for the owner. All gone: "Removed 5 events from calendar". Some gone:
     * "Removed 3 of 5 events. 2 could not be removed." None gone: says so and that they are still
     * on the calendar.
     */
    fun message(): String = when {
        allRemoved -> "Removed ${eventCountLabel(total)} from calendar"
        removedIds.isEmpty() ->
            if (total == 1) "Couldn't remove that event. It is still on your calendar."
            else "Couldn't remove those ${total} events. They are still on your calendar."
        else -> "Removed ${removedIds.size} of $total events. ${failedIds.size} could not be removed."
    }

    /** The sentence after the one retry, when some events still could not be removed. */
    fun stillThereMessage(): String =
        if (failedIds.size == 1) "1 event is still on your calendar. Delete it from the calendar page."
        else "${failedIds.size} events are still on your calendar. Delete them from the calendar page."
}

/**
 * Deletes [eventIds] from [calendarId] one by one and reports what happened. A failed delete does
 * not stop the rest, so one bad event never leaves the others behind.
 */
internal suspend fun deletePlanEvents(
    calendarRepository: CalendarRepository,
    calendarId: String,
    eventIds: List<String>
): PlanUndoOutcome {
    val removed = mutableListOf<String>()
    val failed = mutableListOf<String>()
    for (eventId in eventIds) {
        if (calendarRepository.deleteEvent(calendarId = calendarId, eventId = eventId).isSuccess) {
            removed += eventId
        } else {
            failed += eventId
        }
    }
    return PlanUndoOutcome(removedIds = removed, failedIds = failed)
}
