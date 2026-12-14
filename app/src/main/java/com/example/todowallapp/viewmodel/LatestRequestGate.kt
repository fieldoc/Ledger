package com.example.todowallapp.viewmodel

/**
 * Lets only the newest of several overlapping requests write its answer. Each request takes a
 * ticket with [begin] before it starts; when its answer arrives it writes only if [isLatest]
 * still holds for that ticket. Used for the calendar's event loads: turning quickly through days
 * starts several fetches at once, and the one asked for last must win, not the one that
 * happens to answer last.
 *
 * Call it from one thread (the ViewModel's main thread); it holds no lock.
 */
internal class LatestRequestGate {
    private var latest = 0L

    /** Starts a request and makes every earlier one stale. */
    fun begin(): Long = ++latest

    fun isLatest(ticket: Long): Boolean = ticket == latest
}
