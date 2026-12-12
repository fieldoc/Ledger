package com.example.todowallapp.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskWallAmbientTest {

    private val now = 1_000_000L
    private val thirtySeconds = 30_000L

    private fun tier(
        lastInteractionMs: Long = now - 2 * thirtySeconds,
        lowLightStartMs: Long? = now - 2 * thirtySeconds,
        lux: Float = 2f,
        overlayOpen: Boolean = false,
        inSleepSchedule: Boolean = false
    ) = nextAmbientTier(
        nowMs = now,
        lastInteractionMs = lastInteractionMs,
        lowLightStartMs = lowLightStartMs,
        lux = lux,
        overlayOpen = overlayOpen,
        inSleepSchedule = inSleepSchedule
    )

    @Test
    fun `dark and idle for 30 seconds outside the schedule goes quiet`() {
        assertEquals(AmbientTier.QUIET, tier(
            lastInteractionMs = now - thirtySeconds,
            lowLightStartMs = now - thirtySeconds
        ))
    }

    @Test
    fun `dark and idle inside the sleep schedule goes to sleep`() {
        assertEquals(AmbientTier.SLEEP, tier(inSleepSchedule = true))
    }

    @Test
    fun `stays active while an overlay is open`() {
        assertEquals(AmbientTier.ACTIVE, tier(overlayOpen = true))
        assertEquals(AmbientTier.ACTIVE, tier(overlayOpen = true, inSleepSchedule = true))
    }

    @Test
    fun `stays active if either wait is one millisecond short`() {
        assertEquals(AmbientTier.ACTIVE, tier(lastInteractionMs = now - thirtySeconds + 1))
        assertEquals(AmbientTier.ACTIVE, tier(lowLightStartMs = now - thirtySeconds + 1))
    }

    @Test
    fun `a dark spell that has just started is not long enough`() {
        assertEquals(AmbientTier.ACTIVE, tier(lowLightStartMs = null))
        assertEquals(AmbientTier.ACTIVE, tier(lowLightStartMs = now))
    }

    @Test
    fun `ten lux counts as light`() {
        assertEquals(AmbientTier.QUIET, tier(lux = 9.99f))
        assertEquals(AmbientTier.ACTIVE, tier(lux = 10f))
        assertEquals(AmbientTier.ACTIVE, tier(lux = 300f))
    }

    @Test
    fun `bright light ends the dark spell and a dark reading keeps or starts it`() {
        assertNull(nextLowLightStart(lux = 10f, lowLightStartMs = 500L, nowMs = now))
        assertNull(nextLowLightStart(lux = 400f, lowLightStartMs = null, nowMs = now))
        assertEquals(now, nextLowLightStart(lux = 3f, lowLightStartMs = null, nowMs = now))
        assertEquals(500L, nextLowLightStart(lux = 3f, lowLightStartMs = 500L, nowMs = now))
    }

    @Test
    fun `a bright reading in the middle of a dark spell restarts the 30 second wait`() {
        val darkSince = now - 2 * thirtySeconds
        val afterBright = nextLowLightStart(lux = 50f, lowLightStartMs = darkSince, nowMs = now)
        val darkAgain = nextLowLightStart(lux = 2f, lowLightStartMs = afterBright, nowMs = now)
        assertEquals(AmbientTier.ACTIVE, tier(lowLightStartMs = darkAgain))
    }

    @Test
    fun `idle timer goes quiet or to sleep only after 30 seconds`() {
        assertEquals(AmbientTier.ACTIVE, idleAmbientTier(now, now - thirtySeconds + 1, inSleepSchedule = false))
        assertEquals(AmbientTier.QUIET, idleAmbientTier(now, now - thirtySeconds, inSleepSchedule = false))
        assertEquals(AmbientTier.SLEEP, idleAmbientTier(now, now - thirtySeconds, inSleepSchedule = true))
    }

    @Test
    fun `waking up restarts the idle clock and the dark spell`() {
        val state = AmbientTierState(nowMs = 1L)
        state.tier = AmbientTier.SLEEP
        state.lowLightStartMs = 5L
        state.wakeUp(nowMs = 99L)
        assertEquals(AmbientTier.ACTIVE, state.tier)
        assertEquals(99L, state.lastInteractionMs)
        assertNull(state.lowLightStartMs)
    }
}
