package com.example.todowallapp.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate

class DayPlanTargetDateTest {

    /** A Wednesday in the middle of a month. */
    private val midMonth = LocalDate.of(2026, 7, 15)

    /** A Wednesday two days from the end of the year. */
    private val yearEnd = LocalDate.of(2026, 12, 30)

    private fun check(today: LocalDate, table: List<Pair<String, LocalDate>>) {
        val wrong = table.filter { (words, expected) -> dayPlanTargetDate(words, today) != expected }
            .map { (words, expected) -> "\"$words\": wanted $expected, got ${dayPlanTargetDate(words, today)}" }
        assertEquals("Wrong dates:\n" + wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    private fun d(day: Int) = LocalDate.of(2026, 7, day)

    @Test
    fun `today is a Wednesday and the year-end day is too`() {
        assertEquals(java.time.DayOfWeek.WEDNESDAY, midMonth.dayOfWeek)
        assertEquals(java.time.DayOfWeek.WEDNESDAY, yearEnd.dayOfWeek)
    }

    @Test
    fun `no day named plans today`() = check(
        midMonth,
        listOf(
            "plan my day" to midMonth,
            "plan my day, some time on my car and a few chores" to midMonth,
            "" to midMonth,
            "plan my day today" to midMonth,
            "plan tonight" to midMonth,
            "plan this evening" to midMonth,
            "plan this morning" to midMonth,
            "plan my week" to midMonth,
            "plan next week" to midMonth,
        )
    )

    @Test
    fun `tomorrow in its phrasings plans the next day`() = check(
        midMonth,
        listOf(
            "plan my day tomorrow" to d(16),
            "Plan my day Tomorrow" to d(16),
            "PLAN TOMORROW" to d(16),
            "plan my day for tomorrow" to d(16),
            "plan tmrw" to d(16),
            "plan tomorrow's day" to d(16),
            "plan tomorrow\u2019s day" to d(16),
            "tomorrow, please" to d(16),
        )
    )

    @Test
    fun `tomorrow inside another word does not count`() = check(
        midMonth,
        listOf(
            "plan my day for the tomorrowland trip" to midMonth,
            "plan my day, notomorrowhere" to midMonth,
        )
    )

    @Test
    fun `the day after tomorrow is two days out, once`() = check(
        midMonth,
        listOf(
            "plan the day after tomorrow" to d(17),
            "plan my day the Day After Tomorrow" to d(17),
        )
    )

    @Test
    fun `a weekday name is the next one, today's own name means today`() = check(
        midMonth,
        listOf(
            "plan friday" to d(17),
            "plan my day this Friday" to d(17),
            "plan my day on Friday" to d(17),
            "plan friday's schedule" to d(17),
            "plan thursday" to d(16),
            "plan monday" to d(20),
            "plan tuesday" to d(21),
            "plan sunday" to d(19),
            "plan wednesday" to midMonth,
            "plan my day this wednesday" to midMonth,
        )
    )

    @Test
    fun `next weekday is that day plus seven days`() = check(
        midMonth,
        listOf(
            "plan next friday" to d(24),
            "plan next wednesday" to d(22),
            "plan next monday" to d(27),
        )
    )

    @Test
    fun `a past weekday or a habit names no day`() = check(
        midMonth,
        listOf(
            "plan last friday" to midMonth,
            "plan my day, fridays are busy" to midMonth,
            "I sat in the sun on a sat" to midMonth,
        )
    )

    @Test
    fun `in N days takes digits and words`() = check(
        midMonth,
        listOf(
            "plan in 3 days" to d(18),
            "plan in three days" to d(18),
            "plan in one day" to d(16),
            "plan in ten days" to d(25),
            "plan in 2 days" to d(17),
            "plan in 99 days" to midMonth,
        )
    )

    @Test
    fun `month and day, either way round`() = check(
        midMonth,
        listOf(
            "plan July 20" to d(20),
            "plan jul 20th" to d(20),
            "plan jul. 20" to d(20),
            "plan 20 July" to d(20),
            "plan the 20th of July" to d(20),
            "plan 20th of july" to d(20),
            "plan August 1" to LocalDate.of(2026, 8, 1),
            "plan my day for july 15" to midMonth,
        )
    )

    @Test
    fun `a bare ordinal is this month, or next month when past`() = check(
        midMonth,
        listOf(
            "plan the 20th" to d(20),
            "plan the 15th" to midMonth,
            "plan on the 31st" to d(31),
            "plan the 3rd" to LocalDate.of(2026, 8, 3),
            "plan my day, the 5 tasks I have" to midMonth,
        )
    )

    @Test
    fun `a date that is past, impossible or too far out plans today`() = check(
        midMonth,
        listOf(
            "plan July 10" to midMonth,
            "plan December 23" to midMonth,
            "plan february 30" to midMonth,
            "plan September 20" to midMonth,
        )
    )

    @Test
    fun `the first day said wins, and one that cannot be used is skipped`() = check(
        midMonth,
        listOf(
            "plan tomorrow or friday" to d(16),
            "plan friday, no wait, tomorrow" to d(17),
            "plan last friday and then tomorrow" to d(16),
            "plan december 23 or tomorrow" to d(16),
            "plan today and tomorrow" to midMonth,
        )
    )

    @Test
    fun `a day that belongs to a task does not move the plan`() = check(
        midMonth,
        listOf(
            "plan my day, I need to book the ferry for friday" to midMonth,
            "plan my day, some laundry and then pay rent by the 20th" to midMonth,
            "plan my day tomorrow, and book the ferry for friday" to d(16),
            "can you plan the rest of my day tomorrow" to d(16),
            "plan out my whole day for next friday" to d(24),
            "tomorrow, can you plan my day" to d(16),
            "organize saturday for me" to d(18),
            "schedule my sunday" to d(19),
            // No plan word, as when the Plan my day button hears only the rest.
            "what should I do tomorrow" to d(16),
            "laundry, groceries, and call mom about her visit on friday" to midMonth,
        )
    )

    @Test
    fun `a weekday followed by its date uses the date`() = check(
        yearEnd,
        listOf(
            "plan friday december 31" to LocalDate.of(2026, 12, 31),
            "plan friday the 31st" to LocalDate.of(2026, 12, 31),
            "plan friday" to LocalDate.of(2027, 1, 1),
        )
    )

    @Test
    fun `near the end of the year days roll into the next one`() = check(
        yearEnd,
        listOf(
            "plan tomorrow" to LocalDate.of(2026, 12, 31),
            "plan the day after tomorrow" to LocalDate.of(2027, 1, 1),
            "plan in 3 days" to LocalDate.of(2027, 1, 2),
            "plan January 3" to LocalDate.of(2027, 1, 3),
            "plan 3 jan" to LocalDate.of(2027, 1, 3),
            "plan the 3rd" to LocalDate.of(2027, 1, 3),
            "plan the 31st" to LocalDate.of(2026, 12, 31),
            "plan dec 31" to LocalDate.of(2026, 12, 31),
            "plan next friday" to LocalDate.of(2027, 1, 8),
            "plan december 23" to yearEnd,
            "plan february 29" to yearEnd,
        )
    )

    @Test
    fun `the result is never before today`() {
        val words = listOf(
            "plan July 1", "plan last monday", "plan the 1st of january", "plan yesterday",
            "plan in 0 days", "plan march 3", "plan the 2nd"
        )
        for (today in listOf(midMonth, yearEnd)) {
            for (w in words) {
                assertFalse("\"$w\" gave a past day", dayPlanTargetDate(w, today).isBefore(today))
            }
        }
    }

    // ── Heading ───────────────────────────────────────────────────────

    @Test
    fun `the heading says today, tomorrow, the weekday, or the date`() {
        assertEquals("Today's plan", dayPlanTitle(midMonth, midMonth))
        assertEquals("Tomorrow's plan", dayPlanTitle(d(16), midMonth))
        assertEquals("Friday's plan", dayPlanTitle(d(17), midMonth))
        assertEquals("Tuesday's plan", dayPlanTitle(d(21), midMonth))
        assertEquals("Plan for Jul 22", dayPlanTitle(d(22), midMonth))
        assertEquals("Plan for Dec 23", dayPlanTitle(LocalDate.of(2026, 12, 23), midMonth))
    }

    @Test
    fun `the draft names the day before planning starts`() {
        // midMonth is Wednesday 15 July 2026.
        assertEquals("Plan today", dayPlanDraftHeading(midMonth, midMonth))
        assertEquals("Plan tomorrow, Thu Jul 16", dayPlanDraftHeading(d(16), midMonth))
        assertEquals("Plan Friday, Jul 17", dayPlanDraftHeading(d(17), midMonth))
        assertEquals("Plan Wednesday, Jul 29", dayPlanDraftHeading(d(29), midMonth))

        assertEquals("Plan today", dayPlanStartLabel(midMonth, midMonth))
        assertEquals("Plan tomorrow", dayPlanStartLabel(d(16), midMonth))
        assertEquals("Plan Tuesday", dayPlanStartLabel(d(21), midMonth))
        assertEquals("Plan Jul 22", dayPlanStartLabel(d(22), midMonth))
        assertEquals(
            "Plan tomorrow, Thu Jul 16",
            dayPlanDraftHeading(dayPlanTargetDate("plan my day tomorrow", midMonth), midMonth)
        )
    }
}
