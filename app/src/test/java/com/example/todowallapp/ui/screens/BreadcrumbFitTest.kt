package com.example.todowallapp.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BreadcrumbFitTest {

    // Every character 10 px wide, so widths are easy to reason about.
    private val widthOf: (String) -> Int = { it.length * 10 }

    private val parts = listOf("Household projects and errands", "Renovate the upstairs bathroom", "Fix the leaking tap")
    private val full = parts.joinToString(" › ")

    @Test
    fun `full text is kept whenever it fits`() {
        assertEquals(full, fitBreadcrumb(parts, maxWidthPx = full.length * 10, widthOf = widthOf))
    }

    @Test
    fun `text is shortened only as far as needed to fit`() {
        val maxWidth = (full.length - 10) * 10
        val fitted = fitBreadcrumb(parts, maxWidthPx = maxWidth, widthOf = widthOf)
        assertTrue(widthOf(fitted) <= maxWidth)
        // Uses the room: no more than a few characters short of the limit.
        assertTrue(widthOf(fitted) >= maxWidth - 30)
        // The focused task's title is cut last, so it is still whole here.
        assertTrue(fitted.endsWith(parts.last()))
    }

    @Test
    fun `unknown width keeps the full text`() {
        assertEquals(full, fitBreadcrumb(parts, maxWidthPx = 0, widthOf = widthOf))
    }
}
