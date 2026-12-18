package com.example.todowallapp.ui.components

import com.example.todowallapp.data.repository.PhotoPickState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** The wall's Photos page: what each row says, which rows each page has, and that every page has a way out. */
class WallPhotosOverlayTest {

    private val allStates: List<PhotoPickState> = listOf(
        PhotoPickState.Idle,
        PhotoPickState.NeedsPermission,
        PhotoPickState.CreatingSession,
        PhotoPickState.WaitingForPick("https://example.test/picker", null),
        PhotoPickState.Saving(12, 140),
        PhotoPickState.Done(140),
        PhotoPickState.Failed("Couldn't reach Google Photos.")
    )

    @Test
    fun `the settings row says how many photos and whether they show`() {
        assertEquals("142 photos · On", photosRowValue(142, enabled = true))
        assertEquals("142 photos · Off", photosRowValue(142, enabled = false))
        assertEquals("1 photo · On", photosRowValue(1, enabled = true))
        assertEquals("None picked", photosRowValue(0, enabled = true))
        assertEquals("None picked", photosRowValue(0, enabled = false))
    }

    @Test
    fun `the saved line counts the photos`() {
        assertEquals("Saved 140 photos. They'll show on the dimmed screen during the day.", photosDoneText(140))
        assertEquals("Saved 1 photo. It'll show on the dimmed screen during the day.", photosDoneText(1))
    }

    @Test
    fun `the code's end time is in 24-hour time`() {
        val utc = ZoneId.of("UTC")
        assertEquals(
            "The code works until 14:32.",
            photosCodeExpiryText(Instant.parse("2026-12-14T14:32:10Z"), utc)
        )
        assertEquals(
            "The code works until 06:05.",
            photosCodeExpiryText(Instant.parse("2026-12-14T06:05:00Z"), utc)
        )
        assertNull(photosCodeExpiryText(null, utc))
    }

    @Test
    fun `each picking state gets its own page`() {
        assertEquals(PhotosStage.MENU, photosStage(PhotoPickState.Idle, confirmingRemove = false))
        assertEquals(PhotosStage.CONFIRM_REMOVE, photosStage(PhotoPickState.Idle, confirmingRemove = true))
        assertEquals(PhotosStage.PERMISSION, photosStage(PhotoPickState.NeedsPermission, false))
        assertEquals(PhotosStage.CREATING, photosStage(PhotoPickState.CreatingSession, false))
        assertEquals(PhotosStage.CODE, photosStage(PhotoPickState.WaitingForPick("u", null), false))
        assertEquals(PhotosStage.SAVING, photosStage(PhotoPickState.Saving(1, 2), false))
        assertEquals(PhotosStage.DONE, photosStage(PhotoPickState.Done(2), false))
        assertEquals(PhotosStage.FAILED, photosStage(PhotoPickState.Failed("x"), false))
        // The remove question only belongs to the idle page.
        assertEquals(PhotosStage.CREATING, photosStage(PhotoPickState.CreatingSession, confirmingRemove = true))
    }

    @Test
    fun `the menu offers pick, show and close, and remove only when photos are saved`() {
        assertEquals(
            listOf(PhotosItem.PICK, PhotosItem.TOGGLE, PhotosItem.CLOSE),
            photosItems(PhotosStage.MENU, photoCount = 0)
        )
        assertEquals(
            listOf(PhotosItem.PICK, PhotosItem.TOGGLE, PhotosItem.REMOVE, PhotosItem.CLOSE),
            photosItems(PhotosStage.MENU, photoCount = 142)
        )
    }

    @Test
    fun `removing asks once and starts on the safe answer`() {
        val items = photosItems(PhotosStage.CONFIRM_REMOVE, photoCount = 142)
        assertEquals(listOf(PhotosItem.KEEP, PhotosItem.CONFIRM_REMOVE), items)
        // The first row has focus when a page opens, so a stray click keeps the photos.
        assertEquals(PhotosItem.KEEP, items.first())
    }

    @Test
    fun `the code, the saving and the getting-a-code pages start on Cancel`() {
        listOf(PhotosStage.CREATING, PhotosStage.CODE, PhotosStage.SAVING).forEach { stage ->
            assertEquals(listOf(PhotosItem.CANCEL), photosItems(stage, photoCount = 3))
        }
    }

    @Test
    fun `a failure or a missing permission can be retried or closed`() {
        assertEquals(listOf(PhotosItem.TRY_AGAIN, PhotosItem.CLOSE), photosItems(PhotosStage.FAILED, 0))
        assertEquals(listOf(PhotosItem.TRY_AGAIN, PhotosItem.CLOSE), photosItems(PhotosStage.PERMISSION, 0))
        assertEquals(listOf(PhotosItem.CLOSE), photosItems(PhotosStage.DONE, 5))
    }

    @Test
    fun `every page can be left with the dial alone`() {
        val leaves = setOf(PhotosItem.CLOSE, PhotosItem.CANCEL, PhotosItem.KEEP)
        for (state in allStates) {
            for (confirming in listOf(false, true)) {
                for (count in listOf(0, 3)) {
                    val items = photosItems(photosStage(state, confirming), count)
                    assertTrue("$state / confirming=$confirming has no way out", items.any { it in leaves })
                    assertFalse(items.isEmpty())
                }
            }
        }
    }
}
