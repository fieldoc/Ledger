package com.example.todowallapp.ui.screens

import com.example.todowallapp.ui.screens.EncoderClickDetector.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drives the encoder click detector with fake event times, in the same order of calls that
 * TaskWallScreen makes. A wrong reading here completes a real task, so every path that must
 * NOT complete checks that the deferred single click never fires.
 */
class EncoderClickDetectorTest {

    private val window = DOUBLE_CLICK_WINDOW_MS

    @Test
    fun singleClick_completesExactlyOnceAfterTheWindow() {
        val detector = EncoderClickDetector()

        assertEquals(Decision.ARM, detector.onTaskClick(1_000))
        assertEquals(1_000L, detector.armedClickAtMs)

        assertTrue(detector.onWindowElapsed(1_000))
        assertFalse("a single click must complete only once", detector.onWindowElapsed(1_000))
        assertNull(detector.armedClickAtMs)
    }

    @Test
    fun twoClicksInsideTheWindow_openTheMenuAndNeverComplete() {
        val detector = EncoderClickDetector()

        assertEquals(Decision.ARM, detector.onTaskClick(1_000))
        assertEquals(Decision.DOUBLE, detector.onTaskClick(1_011))

        assertFalse(detector.onWindowElapsed(1_000))
        assertFalse(detector.onWindowElapsed(1_011))
    }

    @Test
    fun clicksExactlyOneWindowApart_areTwoSingleClicks() {
        val detector = EncoderClickDetector()

        assertEquals(Decision.ARM, detector.onTaskClick(1_000))
        assertTrue(detector.onWindowElapsed(1_000))
        assertEquals(Decision.ARM, detector.onTaskClick(1_000 + window))
    }

    @Test
    fun doubleClickSoonAfterAnOverlayCloses_stillOpensTheMenu() {
        val detector = EncoderClickDetector()
        // First double-click opens the menu, then menu and detail clicks are consumed.
        detector.onTaskClick(1_000)
        assertEquals(Decision.DOUBLE, detector.onTaskClick(1_011))
        assertFalse(detector.onClickConsumed(3_000)) // "View details"
        assertFalse(detector.onClickConsumed(6_000)) // closes the detail overlay

        // The reviewer's second double-click on the same task, just after the window.
        val first = 6_000 + window
        assertEquals(Decision.ARM, detector.onTaskClick(first))
        assertEquals(Decision.DOUBLE, detector.onTaskClick(first + 11))
        assertFalse(detector.onWindowElapsed(first))
    }

    @Test
    fun clickThatClosesAnOverlay_isNotTheFirstClickOfAPair() {
        val detector = EncoderClickDetector()

        assertFalse(detector.onClickConsumed(5_000)) // the click runs "Close"
        // A quick second click lands on the list behind the closed overlay.
        assertEquals(Decision.SWALLOW, detector.onTaskClick(5_011))

        assertNull(detector.armedClickAtMs)
        assertFalse(detector.onWindowElapsed(5_011))
    }

    @Test
    fun wakeClick_isSwallowedAndDoesNotArm() {
        val detector = EncoderClickDetector()

        // The screen calls onClickConsumed for the click that wakes an ambient wall.
        detector.onClickConsumed(10_000)
        assertNull(detector.armedClickAtMs)

        // Second half of a double-click aimed at a dimmed wall: swallowed, never a single click.
        assertEquals(Decision.SWALLOW, detector.onTaskClick(10_011))
        assertFalse(detector.onWindowElapsed(10_011))

        // Once awake, a real double-click works normally.
        val later = 12_000L
        assertEquals(Decision.ARM, detector.onTaskClick(later))
        assertEquals(Decision.DOUBLE, detector.onTaskClick(later + 20))
        assertFalse(detector.onWindowElapsed(later))
    }

    @Test
    fun wakeClickCancelsAFirstClickThatWasAlreadyArmed() {
        val detector = EncoderClickDetector()

        assertEquals(Decision.ARM, detector.onTaskClick(1_000))
        detector.onClickConsumed(1_100) // wall went ambient and this click woke it

        assertFalse(detector.onWindowElapsed(1_000))
    }

    @Test
    fun threeRapidClicks_openTheMenuOnceAndNeverComplete() {
        val detector = EncoderClickDetector()

        assertEquals(Decision.ARM, detector.onTaskClick(1_000))
        assertEquals(Decision.DOUBLE, detector.onTaskClick(1_011))
        // In the screen the third click reaches the open menu, which checks the guard first.
        assertTrue(detector.isGuarded(1_022))
        assertEquals(Decision.SWALLOW, detector.onTaskClick(1_022))

        assertFalse(detector.onWindowElapsed(1_000))
        assertFalse(detector.onWindowElapsed(1_011))
        assertFalse(detector.onWindowElapsed(1_022))
    }

    @Test
    fun aBurstOfClicksAfterAConsumedClick_staysSwallowedUntilAPause() {
        val detector = EncoderClickDetector()

        detector.onClickConsumed(0)
        assertEquals(Decision.SWALLOW, detector.onTaskClick(300))
        assertEquals(Decision.SWALLOW, detector.onTaskClick(600))
        // A full window after the last swallowed click is a new, deliberate click.
        assertEquals(Decision.ARM, detector.onTaskClick(600 + window))
    }

    @Test
    fun consumedClickInsideTheGuard_reportsItselfAsATail() {
        val detector = EncoderClickDetector()

        assertFalse(detector.onClickConsumed(0))
        assertTrue(detector.onClickConsumed(100))
        assertFalse(detector.onClickConsumed(100 + window))
    }

    @Test
    fun turnAfterAClick_dropsTheClickInsteadOfCompletingTheNewlyFocusedTask() {
        val detector = EncoderClickDetector()

        assertEquals(Decision.ARM, detector.onTaskClick(1_000))
        detector.cancelArmed()

        assertFalse(detector.onWindowElapsed(1_000))
        // The turn is not a consumed click, so the next click is a normal first click.
        assertEquals(Decision.ARM, detector.onTaskClick(1_100))
    }

    @Test
    fun staleDeferredClick_doesNotFireForANewerArmedClick() {
        val detector = EncoderClickDetector()

        assertEquals(Decision.ARM, detector.onTaskClick(1_000))
        detector.cancelArmed()
        assertEquals(Decision.ARM, detector.onTaskClick(2_000))

        assertFalse("the old job must not complete the new click", detector.onWindowElapsed(1_000))
        assertTrue(detector.onWindowElapsed(2_000))
    }
}
