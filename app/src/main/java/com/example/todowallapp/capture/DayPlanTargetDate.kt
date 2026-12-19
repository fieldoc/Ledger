package com.example.todowallapp.capture

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** The furthest ahead a spoken day may be. Anything beyond is taken for a mishear and plans today. */
internal const val DAY_PLAN_MAX_DAYS_AHEAD = 60L

private val WEEKDAYS = mapOf(
    "monday" to DayOfWeek.MONDAY,
    "tuesday" to DayOfWeek.TUESDAY,
    "wednesday" to DayOfWeek.WEDNESDAY,
    "thursday" to DayOfWeek.THURSDAY,
    "friday" to DayOfWeek.FRIDAY,
    "saturday" to DayOfWeek.SATURDAY,
    "sunday" to DayOfWeek.SUNDAY
)

private val MONTHS = mapOf(
    "january" to 1, "jan" to 1,
    "february" to 2, "feb" to 2,
    "march" to 3, "mar" to 3,
    "april" to 4, "apr" to 4,
    "may" to 5,
    "june" to 6, "jun" to 6,
    "july" to 7, "jul" to 7,
    "august" to 8, "aug" to 8,
    "september" to 9, "sept" to 9, "sep" to 9,
    "october" to 10, "oct" to 10,
    "november" to 11, "nov" to 11,
    "december" to 12, "dec" to 12
)

private val NUMBER_WORDS = mapOf(
    "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
    "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10
)

private const val MONTH_NAMES = "january|jan|february|feb|march|mar|april|apr|may|june|jun|july|jul|" +
    "august|aug|september|sept|sep|october|oct|november|nov|december|dec"
private const val WEEKDAY_NAMES = "monday|tuesday|wednesday|thursday|friday|saturday|sunday"

private val DAY_AFTER_TOMORROW = Regex("""\b(?:the )?day after (?:tomorrow|tmrw)\b""")
private val TOMORROW = Regex("""\b(?:tomorrow|tmrw)\b""")
private val TODAY = Regex("""\b(?:today|tonight|this (?:morning|afternoon|evening))\b""")
private val IN_N_DAYS = Regex("""\bin (\d{1,2}|${NUMBER_WORDS.keys.joinToString("|")}) days?\b""")

// "friday", "this friday", "on friday", "friday's", "next friday". Not "fridays" (a habit, not a
// day), and not when a date follows ("friday december 23", "friday the 23rd"), which names the
// date better.
private val WEEKDAY = Regex(
    """\b(?:(next|this|last|on|coming) )?($WEEKDAY_NAMES)(?:'s)?\b(?!,? (?:the )?(?:\d{1,2}(?:st|nd|rd|th)\b|(?:\d{1,2} (?:of )?)?(?:$MONTH_NAMES)\b))"""
)

// "december 23", "dec 23rd", "dec. 23"
private val MONTH_THEN_DAY = Regex("""\b($MONTH_NAMES)\.? (\d{1,2})(?:st|nd|rd|th)?\b""")

// "23 december", "23rd of december"
private val DAY_THEN_MONTH = Regex("""\b(\d{1,2})(?:st|nd|rd|th)? (?:of )?($MONTH_NAMES)\b""")

// "the 23rd" (the ordinal is required, so "the 5 tasks" is not a date). Not when a month follows.
private val THE_NTH = Regex("""\bthe (\d{1,2})(?:st|nd|rd|th)\b(?! (?:of )?(?:$MONTH_NAMES)\b)""")

private class Mention(val range: IntRange, val date: LocalDate?)

// The words that ask for a plan. A day counts only when it is said close to one of them, so
// "plan my day, I need to book the ferry for friday" still plans today.
private val PLAN_WORDS = Regex("""\b(?:plan|planning|organi[sz]e|schedule|sort out|map out)\b""")

/** How close, in characters, a day must be to a plan word (or to the start, with none) to count. */
private const val NEAR_PLAN_WORD = 30

/**
 * The day the spoken request is about, so "plan my day tomorrow" plans tomorrow. Read from the
 * words, case-insensitive, whole words only:
 *
 * - "today", "tonight", "this morning/afternoon/evening": [today].
 * - "tomorrow", "tmrw": +1. "the day after tomorrow": +2.
 * - A weekday name ("friday", "this friday", "on friday", "friday's"): the first one on or after
 *   [today], so today's own weekday name means today. "next friday" is that day plus 7 days
 *   (on a Wednesday, "friday" is in 2 days and "next friday" in 9). "last friday" is a past day
 *   and is ignored.
 * - "in N days", N as digits or the words one to ten.
 * - A date: "december 23", "dec 23rd", "23 december", "the 23rd of december" (this year, or next
 *   year when it is already past), or "the 23rd" alone (this month, or next month when it is
 *   already past).
 * - "next week" and "this week" name no day and are ignored.
 *
 * Only a day said close to a plan word counts ("plan", "organize", "schedule"...; within
 * [NEAR_PLAN_WORD] characters before or after it), so a day that belongs to one of the tasks
 * ("plan my day, I need to book the ferry for friday") does not move the plan. With no plan word
 * at all (the Plan my day button hears only the rest), the day must be said near the start.
 *
 * When the words name several days, the one said first wins. A day that cannot be used is skipped
 * (a past one, one more than [DAY_PLAN_MAX_DAYS_AHEAD] days out which is likely a mishear, or one
 * that does not exist such as "february 30"). With no usable day the result is [today], and the
 * result is never before [today].
 */
fun dayPlanTargetDate(transcription: String, today: LocalDate): LocalDate {
    val text = transcription.lowercase(Locale.ENGLISH).replace('\u2019', '\'').replace('\u2018', '\'')
    val mentions = buildList {
        for (m in DAY_AFTER_TOMORROW.findAll(text)) add(Mention(m.range, today.plusDays(2)))
        for (m in TOMORROW.findAll(text)) add(Mention(m.range, today.plusDays(1)))
        for (m in TODAY.findAll(text)) add(Mention(m.range, today))
        for (m in IN_N_DAYS.findAll(text)) {
            val word = m.groupValues[1]
            val n = word.toIntOrNull() ?: NUMBER_WORDS[word]
            add(Mention(m.range, n?.let { today.plusDays(it.toLong()) }))
        }
        for (m in WEEKDAY.findAll(text)) {
            val day = WEEKDAYS.getValue(m.groupValues[2])
            val ahead = (day.value - today.dayOfWeek.value + 7) % 7
            val date = when (m.groupValues[1]) {
                "last" -> null
                "next" -> today.plusDays(ahead + 7L)
                else -> today.plusDays(ahead.toLong())
            }
            add(Mention(m.range, date))
        }
        for (m in MONTH_THEN_DAY.findAll(text)) {
            add(Mention(m.range, monthDay(MONTHS.getValue(m.groupValues[1]), m.groupValues[2].toInt(), today)))
        }
        for (m in DAY_THEN_MONTH.findAll(text)) {
            add(Mention(m.range, monthDay(MONTHS.getValue(m.groupValues[2]), m.groupValues[1].toInt(), today)))
        }
        for (m in THE_NTH.findAll(text)) add(Mention(m.range, dayOfMonth(m.groupValues[1].toInt(), today)))
    }
    // "tomorrow" inside "the day after tomorrow" is one mention, not two.
    val standalone = mentions.filter { a ->
        mentions.none { b ->
            b !== a && b.range.first <= a.range.first && b.range.last >= a.range.last &&
                (b.range.last - b.range.first) > (a.range.last - a.range.first)
        }
    }
    val anchors = PLAN_WORDS.findAll(text).map { it.range }.toList().ifEmpty { listOf(IntRange(0, -1)) }
    val nearPlanWord = standalone.filter { mention ->
        anchors.any { anchor ->
            mention.range.first in anchor.first..(anchor.last + 1 + NEAR_PLAN_WORD) ||
                mention.range.last in (anchor.first - 1 - NEAR_PLAN_WORD)..anchor.first
        }
    }
    return nearPlanWord
        .sortedBy { it.range.first }
        .firstNotNullOfOrNull { mention -> mention.date?.takeIf { it.isUsableFrom(today) } }
        ?: today
}

private fun LocalDate.isUsableFrom(today: LocalDate): Boolean =
    !isBefore(today) && !isAfter(today.plusDays(DAY_PLAN_MAX_DAYS_AHEAD))

/** [month]/[day] this year, or next year when it is already past. Null when there is no such day. */
private fun monthDay(month: Int, day: Int, today: LocalDate): LocalDate? {
    val thisYear = runCatching { LocalDate.of(today.year, month, day) }.getOrNull()
    if (thisYear != null && !thisYear.isBefore(today)) return thisYear
    // Feb 29 may exist only in a later year; the 60-day limit then drops it anyway.
    return runCatching { LocalDate.of(today.year + 1, month, day) }.getOrNull()
}

/** [day] of this month, or of next month when it is already past. Null when there is no such day. */
private fun dayOfMonth(day: Int, today: LocalDate): LocalDate? {
    val thisMonth = YearMonth.from(today)
    if (day in 1..thisMonth.lengthOfMonth() && day >= today.dayOfMonth) return thisMonth.atDay(day)
    val next = thisMonth.plusMonths(1)
    return if (day in 1..next.lengthOfMonth()) next.atDay(day) else null
}

/**
 * The heading for a plan: "Today's plan", "Tomorrow's plan", "Saturday's plan" for the next days
 * up to 6 days out, and "Plan for Dec 23" for anything further (or in the past).
 */
fun dayPlanTitle(target: LocalDate, today: LocalDate): String {
    val ahead = java.time.temporal.ChronoUnit.DAYS.between(today, target)
    return when {
        ahead == 0L -> "Today's plan"
        ahead == 1L -> "Tomorrow's plan"
        ahead in 2L..6L -> target.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + "'s plan"
        else -> "Plan for " + target.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + target.dayOfMonth
    }
}

/**
 * The heading of the "plan your day" draft, so the day is clear before planning starts:
 * "Plan today", "Plan tomorrow, Sat Dec 19", "Plan Friday, Dec 25".
 */
fun dayPlanDraftHeading(target: LocalDate, today: LocalDate): String {
    val date = target.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + target.dayOfMonth
    return when (java.time.temporal.ChronoUnit.DAYS.between(today, target)) {
        0L -> "Plan today"
        1L -> "Plan tomorrow, " + target.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + date
        else -> "Plan " + target.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + ", " + date
    }
}

/** The draft's button: "Plan today", "Plan tomorrow", "Plan Friday" within 6 days, "Plan Dec 23" beyond. */
fun dayPlanStartLabel(target: LocalDate, today: LocalDate): String =
    when (val ahead = java.time.temporal.ChronoUnit.DAYS.between(today, target)) {
        0L -> "Plan today"
        1L -> "Plan tomorrow"
        else -> if (ahead in 2L..6L) {
            "Plan " + target.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        } else {
            "Plan " + target.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + target.dayOfMonth
        }
    }
