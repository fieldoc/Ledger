package com.example.todowallapp.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wall's one idle state: when the wall is dimmed, what restarts the timer, and whether a key
 * wakes or acts. The wall used to keep this state inside the tasks page, so its timer stopped
 * whenever the calendar was in front and the calendar never dimmed.
 */
class WallIdleTest {

    private val tasksPage = 0
    private val calendarPage = WALL_CALENDAR_PAGE

    /** A wall that has just started on the tasks page at time 0. */
    private fun startedWall(): AmbientTierState =
        AmbientTierState(nowMs = 0L).also { it.onPageShown(tasksPage, 0L) }

    @Test
    fun `no input for 31 s while the calendar is in front gives quiet`() {
        val wall = startedWall()
        wall.onPageShown(calendarPage, 1_000L)
        wall.onIdleCheck(nowMs = 32_000L, holdAwake = false, inSleepSchedule = false)
        assertEquals(AmbientTier.QUIET, wall.tier)
        assertTrue(WallIdleRules.showsCalendarVeil(wall.tier, calendarPage))
    }

    @Test
    fun `no input for 31 s on the tasks page gives quiet the same way`() {
        val wall = startedWall()
        wall.onIdleCheck(nowMs = 31_000L, holdAwake = false, inSleepSchedule = false)
        assertEquals(AmbientTier.QUIET, wall.tier)
        assertFalse(WallIdleRules.showsCalendarVeil(wall.tier, tasksPage))
    }

    @Test
    fun `inside sleep hours the idle wall goes to sleep, not quiet`() {
        val wall = startedWall()
        wall.onPageShown(calendarPage, 0L)
        wall.onIdleCheck(nowMs = 31_000L, holdAwake = false, inSleepSchedule = true)
        assertEquals(AmbientTier.SLEEP, wall.tier)
        assertTrue(WallIdleRules.showsCalendarVeil(wall.tier, calendarPage))
    }

    @Test
    fun `29 s without input stays active`() {
        val wall = startedWall()
        wall.onIdleCheck(nowMs = 29_000L, holdAwake = false, inSleepSchedule = false)
        assertEquals(AmbientTier.ACTIVE, wall.tier)
    }

    @Test
    fun `a page change resets once, not continuously`() {
        val wall = startedWall()
        assertTrue(wall.onPageShown(calendarPage, 10_000L))
        // The same page reported again (a recomposition, the page settling) is not a change.
        assertFalse(wall.onPageShown(calendarPage, 20_000L))
        assertFalse(wall.onPageShown(calendarPage, 30_000L))
        assertEquals(10_000L, wall.lastInteractionMs)
        wall.onIdleCheck(nowMs = 40_000L, holdAwake = false, inSleepSchedule = false)
        assertEquals(AmbientTier.QUIET, wall.tier)
    }

    @Test
    fun `the first page report at start is not a page change`() {
        val wall = AmbientTierState(nowMs = 0L)
        assertFalse(wall.onPageShown(tasksPage, 5_000L))
        assertEquals(0L, wall.lastInteractionMs)
    }

    @Test
    fun `a programmatic focus request does not reset the timer`() {
        // Focus requests, recompositions, syncs, the clock and calendar loading have no reset
        // reason: only real input on either page and a page change can restart the timer.
        assertEquals(
            setOf("TASKS_INPUT", "CALENDAR_KEY", "CALENDAR_TOUCH", "PAGE_CHANGE"),
            WallIdleReset.values().map { it.name }.toSet()
        )
        val wall = startedWall()
        // The calendar asking for key focus again and again while idle touches none of this.
        repeat(6) { wall.onPageShown(calendarPage, 0L) }
        wall.onIdleCheck(nowMs = 31_000L, holdAwake = false, inSleepSchedule = false)
        assertEquals(AmbientTier.QUIET, wall.tier)
    }

    @Test
    fun `real input on either page restarts the timer`() {
        val wall = startedWall()
        wall.reset(WallIdleReset.CALENDAR_KEY, 20_000L)
        wall.onIdleCheck(nowMs = 31_000L, holdAwake = false, inSleepSchedule = false)
        assertEquals(AmbientTier.ACTIVE, wall.tier)
        wall.reset(WallIdleReset.TASKS_INPUT, 40_000L)
        wall.onIdleCheck(nowMs = 69_000L, holdAwake = false, inSleepSchedule = false)
        assertEquals(AmbientTier.ACTIVE, wall.tier)
        wall.onIdleCheck(nowMs = 70_000L, holdAwake = false, inSleepSchedule = false)
        assertEquals(AmbientTier.QUIET, wall.tier)
    }

    @Test
    fun `an open overlay holds the wall awake`() {
        val wall = startedWall()
        wall.onIdleCheck(nowMs = 120_000L, holdAwake = true, inSleepSchedule = false)
        assertEquals(AmbientTier.ACTIVE, wall.tier)
    }

    @Test
    fun `the idle check never wakes a dimmed wall`() {
        val wall = startedWall()
        wall.tier = AmbientTier.SLEEP
        wall.onIdleCheck(nowMs = 1_000L, holdAwake = false, inSleepSchedule = false)
        assertEquals(AmbientTier.SLEEP, wall.tier)
    }

    @Test
    fun `the first key while dimmed only wakes, and the next one acts`() {
        val wall = startedWall()
        wall.onPageShown(calendarPage, 0L)
        wall.onIdleCheck(nowMs = 31_000L, holdAwake = false, inSleepSchedule = false)
        assertEquals(WallKeyDecision.WAKE_ONLY, WallIdleRules.keyDown(wall.tier, 100_000L, wakeGuardUntilMs = 0L))
        wall.reset(WallIdleReset.CALENDAR_KEY, 31_500L)
        assertEquals(AmbientTier.ACTIVE, wall.tier)
        assertFalse(WallIdleRules.showsCalendarVeil(wall.tier, calendarPage))
        // A later key, outside the wake gesture, reaches the calendar.
        assertEquals(WallKeyDecision.ACT, WallIdleRules.keyDown(wall.tier, 101_000L, wakeGuardUntilMs = 100_400L))
    }

    @Test
    fun `the second click of the waking gesture is swallowed too`() {
        assertEquals(
            WallKeyDecision.SWALLOW_TAIL,
            WallIdleRules.keyDown(AmbientTier.ACTIVE, eventTimeMs = 100_200L, wakeGuardUntilMs = 100_400L)
        )
    }

    @Test
    fun `an awake wall never swallows a key`() {
        assertEquals(WallKeyDecision.ACT, WallIdleRules.keyDown(AmbientTier.ACTIVE, 5_000L, wakeGuardUntilMs = 0L))
        assertFalse(WallIdleRules.isDimmed(AmbientTier.ACTIVE))
        assertFalse(WallIdleRules.showsCalendarVeil(AmbientTier.ACTIVE, calendarPage))
    }
}
