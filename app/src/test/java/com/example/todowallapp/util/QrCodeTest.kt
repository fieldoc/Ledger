package com.example.todowallapp.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeTest {

    private val longUrl = "https://photos.google.com/picker/" + "a1B2c3D4e5".repeat(17) // 203 characters

    @Test
    fun `a 200 character link encodes to a square grid`() {
        assertTrue(longUrl.length >= 200)

        val grid = qrMatrix(longUrl)

        assertTrue(grid.size >= 45)
        assertTrue(grid.all { it.size == grid.size })
        // Every QR version is 17 + 4 x version modules wide.
        assertEquals(0, (grid.size - 17) % 4)
    }

    @Test
    fun `the three corner markers are in place`() {
        val grid = qrMatrix(longUrl)
        val last = grid.size - 1

        // Each marker is a 7 x 7 ring with a 3 x 3 centre; check the outer ring and the centre.
        for ((top, left) in listOf(0 to 0, 0 to last - 6, last - 6 to 0)) {
            for (i in 0..6) {
                assertTrue(grid[top][left + i])
                assertTrue(grid[top + 6][left + i])
                assertTrue(grid[top + i][left])
                assertTrue(grid[top + i][left + 6])
            }
            assertTrue(grid[top + 3][left + 3])
            assertFalse(grid[top + 1][left + 1])
        }
    }

    @Test
    fun `the same text always gives the same grid`() {
        val a = qrMatrix("https://photos.google.com/picker/abc")
        val b = qrMatrix("https://photos.google.com/picker/abc")

        assertEquals(a.size, b.size)
        assertTrue(a.indices.all { a[it].contentEquals(b[it]) })
    }
}
