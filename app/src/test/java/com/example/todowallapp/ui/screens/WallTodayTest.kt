package com.example.todowallapp.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WallTodayTest {

    private val monday = LocalDate.of(2026, 12, 14)
    private val tuesday = monday.plusDays(1)

    @Test
    fun `calendar left on today rolls to the new day at midnight`() {
        assertTrue(shouldRollCalendarToToday(monday, monday, tuesday, calendarInFront = true))
    }

    @Test
    fun `a day the user moved to is left alone`() {
        assertFalse(shouldRollCalendarToToday(monday.plusDays(3), monday, tuesday, calendarInFront = true))
    }

    @Test
    fun `nothing happens when the date did not change or the calendar is not in front`() {
        assertFalse(shouldRollCalendarToToday(monday, monday, monday, calendarInFront = true))
        assertFalse(shouldRollCalendarToToday(monday, monday, tuesday, calendarInFront = false))
    }

    @Test
    fun `sleep ends by itself at the end of the sleep hours and starts at its start`() {
        assertEquals(AmbientTier.QUIET, tierAfterScheduleCheck(AmbientTier.SLEEP, inSleepSchedule = false))
        assertEquals(AmbientTier.SLEEP, tierAfterScheduleCheck(AmbientTier.QUIET, inSleepSchedule = true))
    }

    @Test
    fun `the schedule check never touches an awake wall or a wall that is already right`() {
        assertEquals(AmbientTier.ACTIVE, tierAfterScheduleCheck(AmbientTier.ACTIVE, inSleepSchedule = true))
        assertEquals(AmbientTier.ACTIVE, tierAfterScheduleCheck(AmbientTier.ACTIVE, inSleepSchedule = false))
        assertEquals(AmbientTier.SLEEP, tierAfterScheduleCheck(AmbientTier.SLEEP, inSleepSchedule = true))
        assertEquals(AmbientTier.QUIET, tierAfterScheduleCheck(AmbientTier.QUIET, inSleepSchedule = false))
    }
}
