package com.example.todowallapp.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A saving or destructive row outside the task list must not run twice on a double press. */
class OneShotClickGuardTest {

    @Test
    fun theFirstPressActs() {
        assertTrue(OneShotClickGuard().accept(10_000))
    }

    @Test
    fun aSecondPressInsideTheWindowIsSwallowed() {
        val guard = OneShotClickGuard()
        assertTrue(guard.accept(10_000))
        assertFalse(guard.accept(10_000 + DOUBLE_CLICK_WINDOW_MS - 1))
    }

    @Test
    fun aLaterPressActsAgain() {
        val guard = OneShotClickGuard()
        assertTrue(guard.accept(10_000))
        assertTrue(guard.accept(10_000 + DOUBLE_CLICK_WINDOW_MS))
    }

    @Test
    fun aBurstKeepsBeingSwallowedUntilItStops() {
        val guard = OneShotClickGuard()
        assertTrue(guard.accept(0))
        assertFalse(guard.accept(300))
        assertFalse(guard.accept(600))
        assertTrue(guard.accept(600 + DOUBLE_CLICK_WINDOW_MS))
    }
}
