package com.example.todowallapp.data.repository

import com.example.todowallapp.data.model.RecurrenceFrequency
import com.example.todowallapp.data.model.RecurrenceRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class CalendarRecurrenceTest {

    private fun rule(freq: RecurrenceFrequency, interval: Int = 1, anchor: String? = null) =
        RecurrenceRule(freq, interval, anchor)

    @Test
    fun `daily rules`() {
        assertEquals("RRULE:FREQ=DAILY", rule(RecurrenceFrequency.DAILY).toCalendarRrule())
        assertEquals("RRULE:FREQ=DAILY;INTERVAL=3", rule(RecurrenceFrequency.DAILY, 3).toCalendarRrule())
    }

    @Test
    fun `weekly rules use the anchor weekday`() {
        assertEquals(
            "RRULE:FREQ=WEEKLY;BYDAY=TU",
            rule(RecurrenceFrequency.WEEKLY, 1, "TUESDAY").toCalendarRrule()
        )
        assertEquals(
            "RRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=SU",
            rule(RecurrenceFrequency.WEEKLY, 2, "sunday").toCalendarRrule()
        )
        assertEquals("RRULE:FREQ=WEEKLY", rule(RecurrenceFrequency.WEEKLY).toCalendarRrule())
    }

    @Test
    fun `every weekday maps to its two letter code`() {
        val codes = listOf("MONDAY" to "MO", "TUESDAY" to "TU", "WEDNESDAY" to "WE", "THURSDAY" to "TH",
            "FRIDAY" to "FR", "SATURDAY" to "SA", "SUNDAY" to "SU")
        for ((name, code) in codes) {
            assertEquals(
                "RRULE:FREQ=WEEKLY;BYDAY=$code",
                rule(RecurrenceFrequency.WEEKLY, 1, name).toCalendarRrule()
            )
        }
    }

    @Test
    fun `monthly rules use the anchor day of the month`() {
        assertEquals(
            "RRULE:FREQ=MONTHLY;BYMONTHDAY=15",
            rule(RecurrenceFrequency.MONTHLY, 1, "15").toCalendarRrule()
        )
        assertEquals(
            "RRULE:FREQ=MONTHLY;INTERVAL=3;BYMONTHDAY=1",
            rule(RecurrenceFrequency.MONTHLY, 3, "1").toCalendarRrule()
        )
        assertEquals("RRULE:FREQ=MONTHLY", rule(RecurrenceFrequency.MONTHLY).toCalendarRrule())
    }

    @Test
    fun `an anchor that does not fit the frequency is left out, not sent`() {
        assertEquals("RRULE:FREQ=WEEKLY", rule(RecurrenceFrequency.WEEKLY, 1, "someday").toCalendarRrule())
        assertEquals("RRULE:FREQ=WEEKLY", rule(RecurrenceFrequency.WEEKLY, 1, "15").toCalendarRrule())
        assertEquals("RRULE:FREQ=MONTHLY", rule(RecurrenceFrequency.MONTHLY, 1, "32").toCalendarRrule())
        assertEquals("RRULE:FREQ=MONTHLY", rule(RecurrenceFrequency.MONTHLY, 1, "0").toCalendarRrule())
        assertEquals("RRULE:FREQ=MONTHLY", rule(RecurrenceFrequency.MONTHLY, 1, "TUESDAY").toCalendarRrule())
        assertEquals("RRULE:FREQ=DAILY", rule(RecurrenceFrequency.DAILY, 1, "TUESDAY").toCalendarRrule())
    }

    @Test
    fun `a bad interval gives no rule`() {
        assertNull(rule(RecurrenceFrequency.DAILY, 0).toCalendarRrule())
        assertNull(rule(RecurrenceFrequency.WEEKLY, -2, "MONDAY").toCalendarRrule())
        assertNull(rule(RecurrenceFrequency.MONTHLY, 1000, "1").toCalendarRrule())
    }

    @Test
    fun `the first weekly start is the anchor weekday on or after the date`() {
        val tuesday = rule(RecurrenceFrequency.WEEKLY, 1, "TUESDAY")
        // 2026-12-13 is a Sunday.
        assertEquals(LocalDate.parse("2026-12-15"), tuesday.firstOccurrenceOnOrAfter(LocalDate.parse("2026-12-13")))
        assertEquals(LocalDate.parse("2026-12-15"), tuesday.firstOccurrenceOnOrAfter(LocalDate.parse("2026-12-15")))
        assertEquals(LocalDate.parse("2026-12-22"), tuesday.firstOccurrenceOnOrAfter(LocalDate.parse("2026-12-16")))
        assertEquals(LocalDate.parse("2026-12-13"), rule(RecurrenceFrequency.WEEKLY).firstOccurrenceOnOrAfter(LocalDate.parse("2026-12-13")))
    }

    @Test
    fun `the first monthly start is the anchor day on or after the date`() {
        val fifteenth = rule(RecurrenceFrequency.MONTHLY, 1, "15")
        assertEquals(LocalDate.parse("2026-12-15"), fifteenth.firstOccurrenceOnOrAfter(LocalDate.parse("2026-12-13")))
        assertEquals(LocalDate.parse("2027-01-15"), fifteenth.firstOccurrenceOnOrAfter(LocalDate.parse("2026-12-16")))

        // February has no 31st, so the first start skips to March.
        val thirtyFirst = rule(RecurrenceFrequency.MONTHLY, 1, "31")
        assertEquals(LocalDate.parse("2027-03-31"), thirtyFirst.firstOccurrenceOnOrAfter(LocalDate.parse("2027-02-10")))
    }

    @Test
    fun `daily and anchorless rules keep the date`() {
        val date = LocalDate.parse("2026-12-13")
        assertEquals(date, rule(RecurrenceFrequency.DAILY).firstOccurrenceOnOrAfter(date))
        assertEquals(date, rule(RecurrenceFrequency.MONTHLY).firstOccurrenceOnOrAfter(date))
    }
}
