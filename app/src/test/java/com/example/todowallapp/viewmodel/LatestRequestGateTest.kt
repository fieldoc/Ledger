package com.example.todowallapp.viewmodel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LatestRequestGateTest {

    @Test
    fun aLoneRequestIsTheLatest() {
        val gate = LatestRequestGate()
        assertTrue(gate.isLatest(gate.begin()))
    }

    @Test
    fun aNewerRequestMakesTheOlderOneStaleWhateverOrderTheyAnswerIn() {
        val gate = LatestRequestGate()
        val older = gate.begin()
        val newer = gate.begin()

        // The newer answer arrives first, then the older: only the newer may write.
        assertTrue(gate.isLatest(newer))
        assertFalse(gate.isLatest(older))
    }

    @Test
    fun aRequestStartedAfterAnAnswerIsStillLatest() {
        val gate = LatestRequestGate()
        val first = gate.begin()
        assertTrue(gate.isLatest(first))
        val second = gate.begin()
        assertFalse(gate.isLatest(first))
        assertTrue(gate.isLatest(second))
    }
}
