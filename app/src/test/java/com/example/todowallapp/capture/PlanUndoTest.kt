package com.example.todowallapp.capture

import android.accounts.Account
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.repository.CalendarRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class PlanUndoTest {

    /** Deletes succeed except for the ids in [failing]; records every id it was asked to delete. */
    private class FakeCalendar(private val failing: Set<String> = emptySet()) : CalendarRepository {
        val asked = mutableListOf<String>()
        override fun initialize(account: Account?) = Unit
        override suspend fun getCalendars(): Result<List<GoogleCalendar>> = Result.success(emptyList())
        override suspend fun getEventsForDateRange(startDate: LocalDate, endDateInclusive: LocalDate, calendarId: String) =
            Result.success(emptyMap<LocalDate, List<CalendarEvent>>())
        override suspend fun createEvent(task: Task, startDateTime: LocalDateTime, endDateTime: LocalDateTime, calendarId: String) =
            Result.failure<CalendarEvent>(UnsupportedOperationException())
        override suspend fun createEvent(title: String, startDateTime: LocalDateTime, endDateTime: LocalDateTime, calendarId: String, description: String?, recurrence: List<String>?) =
            Result.failure<CalendarEvent>(UnsupportedOperationException())
        override suspend fun deleteEvent(calendarId: String, eventId: String): Result<Unit> {
            asked += eventId
            return if (eventId in failing) Result.failure(IllegalStateException("offline")) else Result.success(Unit)
        }
    }

    @Test
    fun theAddedMessageCountsEvents() {
        assertEquals("Added 1 event to calendar", planAddedMessage(1))
        assertEquals("Added 5 events to calendar", planAddedMessage(5))
    }

    @Test
    fun everyEventRemovedSaysSo() = runBlocking {
        val outcome = deletePlanEvents(FakeCalendar(), "primary", listOf("a", "b", "c"))

        assertTrue(outcome.allRemoved)
        assertEquals("Removed 3 events from calendar", outcome.message())
    }

    @Test
    fun aPartialUndoSaysHowManyAndKeepsTheFailedIdsForOneRetry() = runBlocking {
        val calendar = FakeCalendar(failing = setOf("d", "e"))

        val outcome = deletePlanEvents(calendar, "primary", listOf("a", "b", "c", "d", "e"))

        // A failed delete does not stop the others.
        assertEquals(listOf("a", "b", "c", "d", "e"), calendar.asked)
        assertFalse(outcome.allRemoved)
        assertEquals(listOf("d", "e"), outcome.failedIds)
        assertEquals("Removed 3 of 5 events. 2 could not be removed.", outcome.message())
    }

    @Test
    fun anUndoThatRemovedNothingDoesNotClaimZeroRemoved() = runBlocking {
        val outcome = deletePlanEvents(FakeCalendar(failing = setOf("a", "b")), "primary", listOf("a", "b"))

        assertEquals("Couldn't remove those 2 events. They are still on your calendar.", outcome.message())
        assertEquals("Couldn't remove that event. It is still on your calendar.",
            PlanUndoOutcome(removedIds = emptyList(), failedIds = listOf("a")).message())
    }

    @Test
    fun theRetryThatFailsAgainTellsWhereToDeleteByHand() {
        val outcome = PlanUndoOutcome(removedIds = emptyList(), failedIds = listOf("d", "e"))

        assertEquals("2 events are still on your calendar. Delete them from the calendar page.", outcome.stillThereMessage())
        assertEquals("1 event is still on your calendar. Delete it from the calendar page.",
            PlanUndoOutcome(emptyList(), listOf("d")).stillThereMessage())
    }

    @Test
    fun theRetryOnlyAsksForTheEventsThatFailed() = runBlocking {
        val calendar = FakeCalendar()

        val outcome = deletePlanEvents(calendar, "primary", listOf("d", "e"))

        assertEquals(listOf("d", "e"), calendar.asked)
        assertEquals("Removed 2 events from calendar", outcome.message())
    }
}
