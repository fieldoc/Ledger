package com.example.todowallapp.viewmodel

import com.example.todowallapp.voice.VoiceInputState
import org.junit.Assert.assertEquals
import org.junit.Test

class PlannerVoiceTest {
    @Test
    fun `an error means nothing was heard`() {
        assertEquals(true, plannerReplyNotHeard(VoiceInputState.Error("x"), wasListening = false))
    }

    @Test
    fun `idle after listening means nothing was heard`() {
        assertEquals(true, plannerReplyNotHeard(VoiceInputState.Idle, wasListening = true))
    }

    @Test
    fun `idle before listening started is just the starting state`() {
        assertEquals(false, plannerReplyNotHeard(VoiceInputState.Idle, wasListening = false))
    }

    @Test
    fun `listening and processing are still going`() {
        assertEquals(false, plannerReplyNotHeard(VoiceInputState.Listening(0f, null), wasListening = true))
        assertEquals(false, plannerReplyNotHeard(VoiceInputState.Processing, wasListening = true))
    }
}
