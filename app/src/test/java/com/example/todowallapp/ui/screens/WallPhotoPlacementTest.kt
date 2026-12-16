package com.example.todowallapp.ui.screens

import org.junit.Assert.assertArrayEquals
import org.junit.Test

/** Where a photo lands in the baked quiet-screen picture: the same as a centred Fit draw. */
class WallPhotoPlacementTest {

    @Test
    fun `a photo the shape of the screen fills it`() {
        assertArrayEquals(intArrayOf(0, 0, 800, 1280), PhotoSizing.fitPlacement(400, 640, 800, 1280))
    }

    @Test
    fun `a wide photo is centred with bands above and below`() {
        assertArrayEquals(intArrayOf(0, 440, 800, 400), PhotoSizing.fitPlacement(1600, 800, 800, 1280))
    }

    @Test
    fun `a photo smaller than the screen is scaled up to fit like the live draw does`() {
        assertArrayEquals(intArrayOf(0, 440, 800, 400), PhotoSizing.fitPlacement(400, 200, 800, 1280))
    }

    @Test
    fun `a photo a pixel short of the screen is stretched to fill it`() {
        assertArrayEquals(intArrayOf(0, 0, 800, 1280), PhotoSizing.fitPlacement(799, 1279, 800, 1280))
    }
}
