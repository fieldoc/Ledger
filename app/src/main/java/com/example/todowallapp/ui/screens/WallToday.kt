package com.example.todowallapp.ui.screens

import java.time.LocalDate

/**
 * Whether the calendar page, left in front, should move on to [today] now that the date changed
 * from [previousToday]. It does only if the page is in front and still on the day that was
 * "today", so a day the user moved to on purpose is left alone.
 */
internal fun shouldRollCalendarToToday(
    selectedDate: LocalDate,
    previousToday: LocalDate,
    today: LocalDate,
    calendarInFront: Boolean
): Boolean = calendarInFront && today != previousToday && selectedDate == previousToday
