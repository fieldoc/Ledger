package com.example.todowallapp.util

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class BuildLabelTest {
    private val mountain = ZoneId.of("America/Edmonton")
    private val commitTime = 1797438571L // 2026-12-16 09:29:31 at UTC-7

    @Test
    fun cleanBuildShowsDateTimeAndHash() {
        assertEquals(
            "Build 16 Dec 2026, 09:29 · 3648b1a",
            formatBuildLabel("3648b1a", commitTime, dirty = false, zone = mountain)
        )
    }

    @Test
    fun changedBuildAddsChanged() {
        assertEquals(
            "Build 16 Dec 2026, 09:29 · 3648b1a · changed",
            formatBuildLabel("3648b1a", commitTime, dirty = true, zone = mountain)
        )
    }

    @Test
    fun timeFollowsTheDeviceZone() {
        assertEquals(
            "Build 16 Dec 2026, 16:29 · 3648b1a",
            formatBuildLabel("3648b1a", commitTime, dirty = false, zone = ZoneId.of("UTC"))
        )
    }

    @Test
    fun singleDigitDayHasNoLeadingZero() {
        // 2026-03-05 08:05 UTC
        assertEquals(
            "Build 5 Mar 2026, 08:05 · abc1234",
            formatBuildLabel("abc1234", 1772697900L, dirty = false, zone = ZoneId.of("UTC"))
        )
    }

    @Test
    fun missingGitFallsBackQuietly() {
        assertEquals("Build unknown", formatBuildLabel("unknown", 0L, dirty = false, zone = mountain))
        assertEquals("Build unknown", formatBuildLabel("unknown", 0L, dirty = true, zone = mountain))
        assertEquals("Build 3648b1a", formatBuildLabel("3648b1a", 0L, dirty = false, zone = mountain))
    }
}
