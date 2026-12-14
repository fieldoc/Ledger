package com.example.todowallapp.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class SyncStatusTest {

    private val now = LocalDateTime.of(2026, 12, 14, 7, 5)

    @Test
    fun `stale after fifteen minutes by default and twice a long interval`() {
        assertEquals(15, staleAfterMinutes(5))
        assertEquals(20, staleAfterMinutes(10))
        assertEquals(60, staleAfterMinutes(30))
    }

    @Test
    fun `a failed sync is said plainly with the last good time`() {
        assertEquals("Sync failed. Last good 12m ago", syncStatusText(12, lastSyncSuccess = false))
        assertEquals("Sync failed. Last good 2h ago", syncStatusText(130, lastSyncSuccess = false))
        assertEquals("Couldn't sync", syncStatusText(null, lastSyncSuccess = false))
    }

    @Test
    fun `a healthy sync keeps the usual lines`() {
        assertEquals("Synced just now", syncStatusText(0, lastSyncSuccess = null))
        assertEquals("Synced 7m ago", syncStatusText(7, lastSyncSuccess = true))
        assertEquals("Stale: last sync 45m ago", syncStatusText(45, lastSyncSuccess = null))
        assertNull(syncStatusText(null, lastSyncSuccess = null))
    }

    @Test
    fun `the quiet line shows after a failed sync`() {
        val last = LocalDateTime.of(2026, 12, 14, 6, 40)
        assertEquals("Last updated 6:40 am", quietStaleLine(last, lastSyncSuccess = false, now = now, staleAfterMinutes = 15))
    }

    @Test
    fun `the quiet line shows when data is older than the limit and not before`() {
        val old = LocalDateTime.of(2026, 12, 14, 6, 40)
        assertEquals("Last updated 6:40 am", quietStaleLine(old, null, now, 15))
        val fresh = LocalDateTime.of(2026, 12, 14, 6, 55)
        assertNull(quietStaleLine(fresh, null, now, 15))
        val exactly = LocalDateTime.of(2026, 12, 14, 6, 50)
        assertNull(quietStaleLine(exactly, true, now, 15))
    }

    @Test
    fun `the quiet line says the day when the last update was not today`() {
        val yesterday = LocalDateTime.of(2026, 12, 13, 21, 15)
        assertEquals("Last updated Dec 13, 9:15 pm", quietStaleLine(yesterday, null, now, 15))
    }

    @Test
    fun `no quiet line before anything has loaded`() {
        assertNull(quietStaleLine(null, false, now, 15))
    }
}
