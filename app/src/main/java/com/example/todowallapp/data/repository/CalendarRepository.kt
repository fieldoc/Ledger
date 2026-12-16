package com.example.todowallapp.data.repository

import android.accounts.Account
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.Task
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Google Calendar operations the app uses. [GoogleCalendarRepository] is the real
 * implementation; the interface exists so tests can supply a fake.
 *
 * Every call returns a [Result] and is safe to call from the main thread. Calls made before
 * [initialize] fail with an [IllegalStateException].
 */
interface CalendarRepository {

    /** Points the repository at the account whose calendars it reads and writes. */
    fun initialize(account: Account?)

    suspend fun getCalendars(): Result<List<GoogleCalendar>>

    /**
     * Fetches all events across [startDate]..[endDateInclusive] in one call and groups them
     * by the day they occur on. A multi-day all-day event appears under every day it covers.
     */
    suspend fun getEventsForDateRange(
        startDate: LocalDate,
        endDateInclusive: LocalDate,
        calendarId: String = PRIMARY_CALENDAR_ID
    ): Result<Map<LocalDate, List<CalendarEvent>>>

    /** Creates an event for [task], tagged so the event can be traced back to the task. */
    suspend fun createEvent(
        task: Task,
        startDateTime: LocalDateTime,
        endDateTime: LocalDateTime,
        calendarId: String = PRIMARY_CALENDAR_ID
    ): Result<CalendarEvent>

    /**
     * Creates a plain event. [recurrence] makes it repeat: a list of RFC 5545 lines, in practice
     * one `RRULE:...` line (see [toCalendarRrule]). Lines that do not start with `RRULE:` are
     * dropped, and null or an empty list makes a single event.
     */
    suspend fun createEvent(
        title: String,
        startDateTime: LocalDateTime,
        endDateTime: LocalDateTime,
        calendarId: String = PRIMARY_CALENDAR_ID,
        description: String? = null,
        recurrence: List<String>? = null
    ): Result<CalendarEvent>

    suspend fun deleteEvent(calendarId: String, eventId: String): Result<Unit>

    companion object {
        const val PRIMARY_CALENDAR_ID = "primary"
    }
}
