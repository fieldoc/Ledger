package com.example.todowallapp.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextCopyLedgerTest {

    @Test
    fun `a completion's copy is remembered while its undo is on offer, and used once`() {
        val ledger = NextCopyLedger()

        ledger.record("x", "x2", undoCanUseIt = true)

        assertEquals("x2", ledger.take("x"))
        assertNull(ledger.take("x"))
    }

    @Test
    fun `a copy made after the undo offer ended is not remembered`() {
        val ledger = NextCopyLedger()

        ledger.record("x", "x2", undoCanUseIt = false)

        assertNull(ledger.take("x"))
    }

    @Test
    fun `the copy is forgotten when the undo offer ends`() {
        val ledger = NextCopyLedger()
        ledger.record("x", "x2", undoCanUseIt = true)

        ledger.forgetExcept(emptySet())

        assertNull(ledger.take("x"))
    }

    @Test
    fun `an undo already waiting on a save keeps its copy when the offer is replaced`() {
        val ledger = NextCopyLedger()
        ledger.record("x", "x2", undoCanUseIt = true)
        ledger.record("y", "y2", undoCanUseIt = true)

        ledger.forgetExcept(setOf("x"))

        assertEquals("x2", ledger.take("x"))
        assertNull(ledger.take("y"))
    }

    @Test
    fun `a later completion that made no copy clears the earlier completion's copy`() {
        // X completed (copy X2), reopened by hand, then skipped: Undo of the skip must not delete X2.
        val ledger = NextCopyLedger()
        ledger.record("x", "x2", undoCanUseIt = true)

        ledger.record("x", null, undoCanUseIt = true)

        assertNull(ledger.take("x"))
    }

    @Test
    fun `a later completion replaces the earlier copy with its own`() {
        val ledger = NextCopyLedger()
        ledger.record("x", "x2", undoCanUseIt = true)

        ledger.record("x", "x3", undoCanUseIt = true)

        assertEquals("x3", ledger.take("x"))
    }

    @Test
    fun `a record for one task is not touched by another task's completion`() {
        val ledger = NextCopyLedger()
        ledger.record("x", "x2", undoCanUseIt = true)

        ledger.record("y", null, undoCanUseIt = true)

        assertEquals("x2", ledger.peek("x"))
    }
}
