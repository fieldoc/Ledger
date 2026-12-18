package com.example.todowallapp.data.repository

import android.accounts.Account
import android.content.Context
import android.util.Log
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.occursOn
import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.util.suspendRunCatching
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.json.gson.GsonFactory
import com.google.api.client.util.DateTime
import com.google.api.services.calendar.Calendar
import com.google.api.services.calendar.CalendarScopes
import com.google.api.services.calendar.model.CalendarListEntry
import com.google.api.services.calendar.model.Event
import com.google.api.services.calendar.model.EventDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * [CalendarRepository] backed by the Google Calendar API.
 */
class GoogleCalendarRepository(
    context: Context
) : CalendarRepository {
    companion object {
        private const val TAG = "CalendarRepo"
        const val PRIMARY_CALENDAR_ID = CalendarRepository.PRIMARY_CALENDAR_ID
        private const val TASK_TAG_REGEX = "\\[todowallapp:task:([^\\]]+)]"
        private val TASK_TAG_PATTERN = Regex(TASK_TAG_REGEX)
        private val TASK_ID_IN_DESCRIPTION = Regex("\\[todowallapp:task:(.+?)]")
    }

    private val context = context.applicationContext
    private var calendarService: Calendar? = null

    override fun initialize(account: Account?) {
        val credential = GoogleAccountCredential.usingOAuth2(
            context,
            listOf(CalendarScopes.CALENDAR_EVENTS)
        ).apply {
            selectedAccount = account
        }

        val transport = GoogleApiTransportFactory.createTransport()

        calendarService = Calendar.Builder(
            transport,
            GsonFactory.getDefaultInstance(),
            credential
        )
            .setApplicationName(GoogleApiTransportFactory.APP_NAME)
            .build()
    }

    private suspend inline fun <T> withCalendarService(block: (Calendar) -> T): Result<T> {
        val service = calendarService ?: return Result.failure(
            IllegalStateException("Calendar service not initialized")
        )
        return suspendRunCatching { block(service) }
    }

    override suspend fun getCalendars(): Result<List<GoogleCalendar>> = withContext(Dispatchers.IO) {
        withCalendarService { service ->
            val items = service.calendarList()
                .list()
                .setShowDeleted(false)
                .setMinAccessRole("reader")
                .execute()
                .items
                .orEmpty()

            items
                .mapNotNull(::mapCalendarEntry)
                .sortedWith(
                    compareByDescending<GoogleCalendar> { it.isPrimary }
                        .thenBy { it.title.lowercase() }
                )
        }
    }

    override suspend fun getEventsForDateRange(
        startDate: LocalDate,
        endDateInclusive: LocalDate,
        calendarId: String
    ): Result<Map<LocalDate, List<CalendarEvent>>> = withContext(Dispatchers.IO) {
        withCalendarService { service ->
            val zoneId = ZoneId.systemDefault()
            val rangeStart = startDate.atStartOfDay(zoneId).toInstant()
            val rangeEnd = endDateInclusive.plusDays(1).atStartOfDay(zoneId).toInstant()

            val response = service.events().list(calendarId)
                .setShowDeleted(false)
                .setSingleEvents(true)
                .setOrderBy("startTime")
                .setTimeMin(DateTime(rangeStart.toEpochMilli()))
                .setTimeMax(DateTime(rangeEnd.toEpochMilli()))
                .setMaxResults(500)
                .execute()

            val allEvents = response.items
                ?.mapNotNull { it.toCalendarEvent(calendarId = calendarId, zoneId = zoneId) }
                ?: emptyList()

            // Build map: each date in range → events that occur on that date
            // Pre-build the map with empty lists for every date in range
            val grouped = linkedMapOf<LocalDate, MutableList<CalendarEvent>>()
            var cursor = startDate
            while (!cursor.isAfter(endDateInclusive)) {
                grouped[cursor] = mutableListOf()
                cursor = cursor.plusDays(1)
            }

            // Single comparator instance for all days
            val eventComparator = compareBy<CalendarEvent> { it.isAllDay.not() }
                .thenBy { it.startDateTime ?: it.allDayStartDate?.atStartOfDay() ?: LocalDateTime.MIN }
                .thenBy { it.title.lowercase() }

            // Add each event to every date it occurs on
            for (event in allEvents) {
                for ((date, list) in grouped) {
                    if (event.occursOn(date)) {
                        list.add(event)
                    }
                }
            }

            // Sort each day's events
            grouped.mapValues { (_, events) -> events.sortedWith(eventComparator) }
        }
    }

    override suspend fun createEvent(
        task: Task,
        startDateTime: LocalDateTime,
        endDateTime: LocalDateTime,
        calendarId: String
    ): Result<CalendarEvent> = withContext(Dispatchers.IO) {
        if (!endDateTime.isAfter(startDateTime)) {
            return@withContext Result.failure(
                IllegalArgumentException("Event end time must be after start time")
            )
        }

        withCalendarService { service ->
            val zoneId = ZoneId.systemDefault()
            val startInstant = startDateTime.atZone(zoneId).toInstant()
            val endInstant = endDateTime.atZone(zoneId).toInstant()
            val taskTag = "[todowallapp:task:${task.id}]"
            val description = buildString {
                append("Scheduled from Ledger")
                append('\n')
                append(taskTag)
                if (!task.notes.isNullOrBlank()) {
                    append('\n')
                    append(task.notes.trim())
                }
            }

            val event = Event()
                .setSummary(task.title)
                .setDescription(description)
                .setExtendedProperties(
                    Event.ExtendedProperties()
                        .setPrivate(mapOf("todowall_task_id" to task.id))
                )
                .setStart(startInstant.toEventDateTime(zoneId))
                .setEnd(endInstant.toEventDateTime(zoneId))

            val created = service.events().insert(calendarId, event).execute()
            created.toCalendarEvent(calendarId = calendarId, zoneId = zoneId)
                ?: throw IllegalStateException("Calendar API returned an invalid event payload")
        }
    }

    override suspend fun createEvent(
        title: String,
        startDateTime: LocalDateTime,
        endDateTime: LocalDateTime,
        calendarId: String,
        description: String?,
        recurrence: List<String>?
    ): Result<CalendarEvent> = withContext(Dispatchers.IO) {
        if (!endDateTime.isAfter(startDateTime)) {
            return@withContext Result.failure(
                IllegalArgumentException("Event end time must be after start time")
            )
        }

        withCalendarService { service ->
            val zoneId = ZoneId.systemDefault()
            val startInstant = startDateTime.atZone(zoneId).toInstant()
            val endInstant = endDateTime.atZone(zoneId).toInstant()

            val event = Event()
                .setSummary(title)
                .apply { if (description != null) setDescription(description) }
                .setStart(startInstant.toEventDateTime(zoneId))
                .setEnd(endInstant.toEventDateTime(zoneId))

            // Google needs the time zone on start and end for a repeating event, and
            // toEventDateTime sets it. Only well-formed RRULE lines are sent.
            val rules = recurrence.orEmpty().filter { it.startsWith("RRULE:") && it.length > "RRULE:".length }
            if (rules.isNotEmpty()) event.recurrence = rules

            val taskIdMatch = TASK_ID_IN_DESCRIPTION.find(description ?: "")
            if (taskIdMatch != null) {
                event.extendedProperties = Event.ExtendedProperties()
                    .setPrivate(mapOf("todowall_task_id" to taskIdMatch.groupValues[1]))
            }

            val created = service.events().insert(calendarId, event).execute()
            created.toCalendarEvent(calendarId = calendarId, zoneId = zoneId)
                ?: throw IllegalStateException("Calendar API returned an invalid event payload")
        }
    }

    override suspend fun deleteEvent(
        calendarId: String,
        eventId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        withCalendarService { service ->
            service.events().delete(calendarId, eventId).execute()
            Unit
        }
    }

    private fun Instant.toEventDateTime(zoneId: ZoneId): EventDateTime =
        EventDateTime()
            .setDateTime(DateTime(toEpochMilli()))
            .setTimeZone(zoneId.id)

    private fun mapCalendarEntry(entry: CalendarListEntry): GoogleCalendar? {
        val id = entry.id ?: return null
        val title = entry.summary ?: id
        val accessRole = entry.accessRole ?: "reader"
        val isWritable = accessRole == "owner" || accessRole == "writer"
        return GoogleCalendar(
            id = id,
            title = title,
            isPrimary = entry.primary == true || id == PRIMARY_CALENDAR_ID,
            isWritable = isWritable
        )
    }

    private fun Event.toCalendarEvent(
        calendarId: String,
        zoneId: ZoneId
    ): CalendarEvent? {
        val eventId = id ?: return null

        val startDateOnly = parseDateOnly(start?.date)
        val endDateOnly = parseDateOnly(end?.date)
        val startDateTime = parseDateTime(start?.dateTime, zoneId)
        val endDateTime = parseDateTime(end?.dateTime, zoneId)

        val isAllDay = startDateOnly != null && startDateTime == null
        if (startDateOnly == null && startDateTime == null) return null

        val taskIdFromExt = extendedProperties
            ?.private
            ?.get("todowall_task_id")
            ?.takeIf { it.isNotBlank() }
        val taskIdFromDescription = TASK_TAG_PATTERN
            .find(description.orEmpty())
            ?.groupValues
            ?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }
        val sourceTaskId = taskIdFromExt ?: taskIdFromDescription
        return CalendarEvent(
            id = eventId,
            calendarId = calendarId,
            title = summary ?: "",
            description = description,
            location = location,
            startDateTime = startDateTime,
            endDateTime = endDateTime,
            isAllDay = isAllDay,
            allDayStartDate = startDateOnly,
            allDayEndDateExclusive = endDateOnly,
            isPromotedTask = sourceTaskId != null,
            sourceTaskId = sourceTaskId,
            htmlLink = htmlLink
        )
    }

    private fun parseDateOnly(dateTime: DateTime?): LocalDate? {
        if (dateTime == null) return null
        return try {
            LocalDate.parse(dateTime.toStringRfc3339().take(10))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse date-only value", e)
            null
        }
    }

    private fun parseDateTime(dateTime: DateTime?, zoneId: ZoneId): LocalDateTime? {
        if (dateTime == null) return null
        return try {
            LocalDateTime.ofInstant(Instant.ofEpochMilli(dateTime.value), zoneId)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse datetime value", e)
            null
        }
    }
}
