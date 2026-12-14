package com.example.todowallapp.viewmodel

import com.example.todowallapp.voice.VoiceInputState
import org.junit.Assert.assertEquals
import org.junit.Test

class PlannerListenEndTest {

    @Test
    fun `a silent minute that ends in idle hands the recognizer back`() {
        assertEquals(
            PlannerListenEnd.HAND_BACK,
            plannerListenEnd(VoiceInputState.Idle, planWaiting = true)
        )
    }

    @Test
    fun `listening and processing leave the planner holding the recognizer`() {
        assertEquals(PlannerListenEnd.KEEP_WAITING, plannerListenEnd(VoiceInputState.Listening(), planWaiting = true))
        assertEquals(PlannerListenEnd.KEEP_WAITING, plannerListenEnd(VoiceInputState.Processing, planWaiting = false))
    }

    @Test
    fun `nothing heard with a plan on the sheet goes back to the plan`() {
        assertEquals(
            PlannerListenEnd.HAND_BACK_AND_RETURN_TO_PLAN,
            plannerListenEnd(VoiceInputState.Error("Didn't catch that"), planWaiting = true)
        )
    }

    @Test
    fun `nothing heard on the first request keeps the error card`() {
        assertEquals(
            PlannerListenEnd.HAND_BACK,
            plannerListenEnd(VoiceInputState.Error("Didn't catch that"), planWaiting = false)
        )
    }
}
