package com.example.todowallapp.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A [TextStorage] that keeps its text in memory, for tests. */
internal class InMemoryTextStorage(var text: String? = null) : TextStorage {
    override fun read(): String? = text
    override fun write(text: String) {
        this.text = text
    }
}

class PurchaseTickQueueTest {

    private val storage = InMemoryTextStorage()
    private fun newQueue(clock: () -> Long = { 1_000L }) = PurchaseTickQueue(storage, clock)

    @Test
    fun `a second tick on the same item replaces the first and gets a new sequence number`() {
        val queue = newQueue()
        val first = queue.enqueue("t1", "list", "Brake pads", wantBought = true)
        val second = queue.enqueue("t1", "list", "Brake pads", wantBought = false)

        assertEquals(1, queue.snapshot().size)
        assertFalse(queue.get("t1")!!.wantBought)
        assertTrue(second.sequence > first.sequence)
        assertEquals(mapOf("t1" to false), queue.wanted())
    }

    @Test
    fun `ticks on different items are all kept, oldest first`() {
        val queue = newQueue()
        queue.enqueue("a", "list", "A", true)
        queue.enqueue("b", "list", "B", true)
        queue.enqueue("a", "list", "A", false)

        assertEquals(listOf("b", "a"), queue.snapshot().map { it.taskId })
    }

    @Test
    fun `the queue survives the app being killed`() {
        val queue = newQueue { 5_000L }
        queue.enqueue("t1", "list-1", "Brake pads", wantBought = true)
        queue.enqueue("t2", "list-1", "Zip ties", wantBought = false)

        val reopened = newQueue()

        val saved = reopened.snapshot()
        assertEquals(listOf("t1", "t2"), saved.map { it.taskId })
        assertEquals("list-1", saved[0].taskListId)
        assertEquals("Brake pads", saved[0].title)
        assertTrue(saved[0].wantBought)
        assertFalse(saved[1].wantBought)
        assertEquals(5_000L, saved[0].queuedAtMillis)
    }

    @Test
    fun `sequence numbers never go backwards, even after the queue empties and the app restarts`() {
        val queue = newQueue()
        val first = queue.enqueue("t1", "list", "A", true)
        queue.remove("t1", first.sequence)

        val next = newQueue().enqueue("t1", "list", "A", false)

        assertTrue(next.sequence > first.sequence)
    }

    @Test
    fun `remove takes the entry out only if it is still the one that was sent`() {
        val queue = newQueue()
        val sent = queue.enqueue("t1", "list", "A", true)
        val newer = queue.enqueue("t1", "list", "A", false)

        assertFalse(queue.remove("t1", sent.sequence))
        assertNotNull(queue.get("t1"))
        assertTrue(queue.remove("t1", newer.sequence))
        assertNull(queue.get("t1"))
    }

    @Test
    fun `a failure is counted against its own entry, and a newer tick starts clean`() {
        val queue = newQueue()
        val old = queue.enqueue("t1", "list", "A", true)

        assertEquals(1, queue.recordFailure("t1", old.sequence)!!.failedPasses)
        assertEquals(2, queue.recordFailure("t1", old.sequence)!!.failedPasses)

        val newer = queue.enqueue("t1", "list", "A", false)
        assertNull(queue.recordFailure("t1", old.sequence))
        assertEquals(0, queue.get("t1")!!.failedPasses)
        assertEquals(newer.sequence, queue.get("t1")!!.sequence)
    }

    @Test
    fun `text that cannot be read gives an empty queue`() {
        storage.text = "{ not json"
        assertTrue(newQueue().snapshot().isEmpty())
    }

    @Test
    fun `the entries flow follows the queue`() {
        val queue = newQueue()
        assertEquals(0, queue.entries.value.size)
        queue.enqueue("t1", "list", "A", true)
        assertEquals(1, queue.entries.value.size)
        queue.removeTask("t1")
        assertEquals(0, queue.entries.value.size)
    }
}
