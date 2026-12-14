package com.example.todowallapp.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InFlightChangesTest {

    @Test
    fun `a change that is still saving is protected`() {
        val changes = InFlightChanges()
        val mark = changes.mark()
        changes.begin("t1")
        assertTrue("t1" in changes.protectedSince(mark))
    }

    @Test
    fun `a change that finished before the fetch started is not protected`() {
        val changes = InFlightChanges()
        changes.begin("t1")
        changes.end("t1")
        val mark = changes.mark()
        assertFalse("t1" in changes.protectedSince(mark))
    }

    @Test
    fun `a save that finishes after the fetch started is still protected`() {
        val changes = InFlightChanges()
        val mark = changes.mark()
        changes.begin("t1")
        changes.end("t1")
        assertTrue("t1" in changes.protectedSince(mark))
    }

    @Test
    fun `a change begun before the fetch and ended during it is protected`() {
        val changes = InFlightChanges()
        changes.begin("t1")
        val mark = changes.mark()
        changes.end("t1")
        assertTrue("t1" in changes.protectedSince(mark))
    }

    @Test
    fun `two changes to one task stay protected until both have returned`() {
        val changes = InFlightChanges()
        changes.begin("t1")
        changes.begin("t1")
        changes.end("t1")
        val mark = changes.mark()
        assertTrue("t1" in changes.protectedSince(mark))
        changes.end("t1")
        val laterMark = changes.mark()
        assertFalse("t1" in changes.protectedSince(laterMark))
    }

    @Test
    fun `touch protects a key against a fetch that began earlier`() {
        val changes = InFlightChanges()
        val mark = changes.mark()
        changes.touch(orderKey("a"))
        assertEquals(setOf("order:a"), changes.protectedSince(mark))
        assertTrue(changes.protectedSince(changes.mark()).isEmpty())
    }

    @Test
    fun `old finished entries are forgotten so memory stays small`() {
        val changes = InFlightChanges()
        repeat(500) { index ->
            changes.begin("t$index")
            changes.end("t$index")
        }
        changes.begin("busy")
        // Everything is still reported for a fetch that began at the very start.
        val protectedIds = changes.protectedSince(0L)
        assertTrue("busy" in protectedIds)
        assertTrue(protectedIds.size <= 201)
    }
}
