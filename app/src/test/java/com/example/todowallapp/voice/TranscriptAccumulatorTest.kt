package com.example.todowallapp.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptAccumulatorTest {

    private fun TranscriptAccumulator.partials(vararg texts: String) = texts.forEach { onPartial(it) }

    @Test
    fun `segments inside one recognizer session are all kept`() {
        // What Google's recognizer does on a long capture: each segment's partials start
        // again from the first word, and the final result holds only the last segment.
        val acc = TranscriptAccumulator()
        acc.partials("buy", "buy milk", "buy milk and eggs")
        acc.partials("call", "call the dentist", "call the dentist about Thursday")
        acc.partials("go", "go to driftwood", "go to Driftwood bar with Austin and Nathan at 4")
        acc.onFinal("go to Driftwood bar with Austin and Nathan at 4")

        assertEquals(
            "buy milk and eggs call the dentist about Thursday " +
                "go to Driftwood bar with Austin and Nathan at 4",
            acc.finish()
        )
    }

    @Test
    fun `speech starting again closes the segment before it`() {
        val acc = TranscriptAccumulator()
        acc.onSpeechStart()
        acc.partials("go home")
        acc.onSpeechStart()
        acc.partials("go", "go to the gym")
        acc.onFinal(null)

        assertEquals("go home go to the gym", acc.finish())
    }

    @Test
    fun `a partial marked final closes its segment`() {
        val acc = TranscriptAccumulator()
        acc.onPartial("call mom")
        acc.onPartial("Call Mom.", segmentFinal = true)
        acc.onPartial("call")
        acc.onPartial("call dad")

        assertEquals("Call Mom. call dad", acc.finish())
    }

    @Test
    fun `a late copy of a closed segment does not repeat it`() {
        val acc = TranscriptAccumulator()
        acc.onPartial("do the laundry")
        acc.onSpeechStart()
        acc.onPartial("do the laundry tonight")

        assertEquals("do the laundry tonight", acc.finish())
    }

    @Test
    fun `a revised partial replaces the one before it`() {
        val acc = TranscriptAccumulator()
        acc.partials("by", "by milk", "buy milk and", "buy milk and eggs")
        acc.onFinal("Buy milk and eggs")

        assertEquals("Buy milk and eggs", acc.finish())
    }

    @Test
    fun `a final holding the whole session replaces the pieces`() {
        val acc = TranscriptAccumulator()
        acc.partials("buy milk")
        acc.partials("call", "call the dentist")
        acc.onFinal("Buy milk. Call the dentist.")

        assertEquals("Buy milk. Call the dentist.", acc.finish())
    }

    @Test
    fun `a final that repeats the end of a running partial is not added twice`() {
        // Some engines send partials that grow across segments, then a final with only
        // the last segment.
        val acc = TranscriptAccumulator()
        acc.partials("buy milk", "buy milk call the dentist")
        acc.onFinal("call the dentist")

        assertEquals("buy milk call the dentist", acc.finish())
    }

    @Test
    fun `text survives recognizer restarts and a session that dies without a result`() {
        val acc = TranscriptAccumulator()
        acc.partials("water the plants")
        acc.onFinal("water the plants")
        acc.partials("email", "email the landlord")
        acc.endRecognizerSession()
        acc.partials("book", "book the ferry")

        assertEquals("water the plants email the landlord book the ferry", acc.heardSoFar())
        assertEquals("water the plants email the landlord book the ferry", acc.finish())
        assertEquals("", acc.finish())
    }

    @Test
    fun `an empty final keeps the partial`() {
        val acc = TranscriptAccumulator()
        acc.partials("pick up the parcel")
        acc.onFinal(null)

        assertEquals("pick up the parcel", acc.finish())
    }

    @Test
    fun `new segment is told apart from a revision`() {
        assertTrue(TranscriptAccumulator.isNewSegment("go to Driftwood bar with Austin at 4", "go"))
        assertTrue(TranscriptAccumulator.isNewSegment("laundry", "call"))
        assertFalse(TranscriptAccumulator.isNewSegment("by milk", "buy milk and"))
        assertFalse(TranscriptAccumulator.isNewSegment("call the", "call the dentist"))
        assertFalse(TranscriptAccumulator.isNewSegment("buy milk and eggs", "Buy milk and eggs."))
    }
}
