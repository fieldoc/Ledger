package com.example.todowallapp.capture

/** "1 event" or "5 events". */
internal fun eventCountLabel(count: Int): String = "$count event${if (count == 1) "" else "s"}"

/** What the undo toast says right after a plan is written to the calendar. */
internal fun planAddedMessage(count: Int): String = "Added ${eventCountLabel(count)} to calendar"
