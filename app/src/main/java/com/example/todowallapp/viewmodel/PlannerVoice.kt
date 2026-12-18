package com.example.todowallapp.viewmodel

import com.example.todowallapp.voice.VoiceInputState

/**
 * True when a capture started for the planner's answer or change has ended with nothing heard:
 * it went to an error, or it was listening and then went back to idle without handing over words.
 * Words handed over are tracked by the caller, since the state then also goes back to idle.
 */
internal fun plannerReplyNotHeard(state: VoiceInputState, wasListening: Boolean): Boolean =
    state is VoiceInputState.Error || (state is VoiceInputState.Idle && wasListening)
