package com.example.todowallapp.viewmodel

import com.example.todowallapp.voice.VoiceInputState

/** What to do when the voice state changes while the day planner has the recognizer. */
internal enum class PlannerListenEnd {
    /** Still listening or working on the words: leave everything as it is. */
    KEEP_WAITING,

    /** The listen is over with no answer: hand the recognizer back to the voice parser. */
    HAND_BACK,

    /**
     * Over with an error while a plan or question is waiting: hand it back, clear the error and
     * go back to the plan with the error as a short notice, so Cancel is not the only way out.
     */
    HAND_BACK_AND_RETURN_TO_PLAN
}

internal fun plannerListenEnd(voice: VoiceInputState, planWaiting: Boolean): PlannerListenEnd = when {
    voice is VoiceInputState.Idle -> PlannerListenEnd.HAND_BACK
    voice is VoiceInputState.Error ->
        if (planWaiting) PlannerListenEnd.HAND_BACK_AND_RETURN_TO_PLAN else PlannerListenEnd.HAND_BACK
    else -> PlannerListenEnd.KEEP_WAITING
}
