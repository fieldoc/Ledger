package com.example.todowallapp.data.repository

import com.example.todowallapp.data.model.RecurrenceFrequency
import com.example.todowallapp.data.model.RecurrenceRule
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** The largest repeat interval sent to Google Calendar; anything above is treated as malformed. */
private const val MAX_CALENDAR_INTERVAL = 999

/** The weekday written in the rule's anchor ("TUESDAY"), or null when there is none or it is invalid. */
private fun RecurrenceRule.anchorWeekday(): DayOfWeek? =
    anchor?.let { runCatching { DayOfWeek.valueOf(it.trim().uppercase()) }.getOrNull() }

/** The day of the month written in the rule's anchor ("15"), or null when none or out of 1..31. */
private fun RecurrenceRule.anchorMonthDay(): Int? =
    anchor?.trim()?.toIntOrNull()?.takeIf { it in 1..31 }

private fun DayOfWeek.toRruleDay(): String = when (this) {
    DayOfWeek.MONDAY -> "MO"
    DayOfWeek.TUESDAY -> "TU"
    DayOfWeek.WEDNESDAY -> "WE"
    DayOfWeek.THURSDAY -> "TH"
    DayOfWeek.FRIDAY -> "FR"
    DayOfWeek.SATURDAY -> "SA"
    DayOfWeek.SUNDAY -> "SU"
}

/**
 * This task repeat rule as the one line Google Calendar wants in an event's `recurrence` list
 * (RFC 5545), such as `RRULE:FREQ=WEEKLY;BYDAY=TU` or `RRULE:FREQ=MONTHLY;INTERVAL=2;BYMONTHDAY=15`.
 *
 * An anchor that is missing or not valid for the frequency is left out, the same way
 * [RecurrenceRule.nextDueDate] ignores it, and Google then repeats on the start date's own
 * weekday or day of the month. Returns null when the rule cannot be sent safely (an interval
 * below 1 or above 999), so the caller saves a single event instead of a malformed rule.
 */
fun RecurrenceRule.toCalendarRrule(): String? {
    if (interval < 1 || interval > MAX_CALENDAR_INTERVAL) return null
    val parts = mutableListOf<String>()
    when (frequency) {
        RecurrenceFrequency.DAILY -> parts += "FREQ=DAILY"
        RecurrenceFrequency.WEEKLY -> parts += "FREQ=WEEKLY"
        RecurrenceFrequency.MONTHLY -> parts += "FREQ=MONTHLY"
    }
    if (interval > 1) parts += "INTERVAL=$interval"
    when (frequency) {
        RecurrenceFrequency.WEEKLY -> anchorWeekday()?.let { parts += "BYDAY=${it.toRruleDay()}" }
        RecurrenceFrequency.MONTHLY -> anchorMonthDay()?.let { parts += "BYMONTHDAY=$it" }
        RecurrenceFrequency.DAILY -> Unit
    }
    return "RRULE:" + parts.joinToString(";")
}

/**
 * The first day on or after [date] that this rule's anchor allows. A repeating event's first
 * instance should be a day the rule itself produces, so "every Tuesday" starting from a Monday
 * date begins the next day. With no usable anchor, [date] is returned unchanged.
 */
fun RecurrenceRule.firstOccurrenceOnOrAfter(date: LocalDate): LocalDate = when (frequency) {
    RecurrenceFrequency.DAILY -> date
    RecurrenceFrequency.WEEKLY ->
        anchorWeekday()?.let { date.with(TemporalAdjusters.nextOrSame(it)) } ?: date
    RecurrenceFrequency.MONTHLY -> {
        val day = anchorMonthDay()
        if (day == null) {
            date
        } else {
            // Months too short for the day (the 31st) are skipped, as Google Calendar does.
            var month = date.withDayOfMonth(1)
            var found: LocalDate? = null
            for (i in 0 until 14) {
                if (day <= month.lengthOfMonth()) {
                    val candidate = month.withDayOfMonth(day)
                    if (!candidate.isBefore(date)) {
                        found = candidate
                        break
                    }
                }
                month = month.plusMonths(1)
            }
            found ?: date
        }
    }
}
