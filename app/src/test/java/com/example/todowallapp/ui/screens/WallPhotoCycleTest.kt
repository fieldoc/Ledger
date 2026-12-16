package com.example.todowallapp.ui.screens

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * The daytime photo slideshow: when photos may show, how long each phase lasts, the order of the
 * photos, and the sizes they are decoded at. The drawing itself (WallPhotoLayer) is not tested here.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WallPhotoCycleTest {

    // ---- Eligibility ----------------------------------------------------------------------

    private fun eligible(
        tier: AmbientTier = AmbientTier.QUIET,
        inSleepSchedule: Boolean = false,
        roomIsDark: Boolean = false,
        enabled: Boolean = true,
        count: Int = 5
    ) = WallPhotoRules.isEligible(tier, inSleepSchedule, roomIsDark, enabled, count)

    @Test
    fun `photos show on the quiet daytime screen in a lit room`() {
        assertTrue(eligible())
    }

    @Test
    fun `an awake wall never shows photos`() {
        assertFalse(eligible(tier = AmbientTier.ACTIVE))
    }

    @Test
    fun `sleep is true black with no photos`() {
        assertFalse(eligible(tier = AmbientTier.SLEEP))
    }

    @Test
    fun `no photos during the sleep schedule even if the wall is still quiet`() {
        assertFalse(eligible(inSleepSchedule = true))
    }

    @Test
    fun `a dark room gets no photos`() {
        assertFalse(eligible(roomIsDark = true))
    }

    @Test
    fun `photos switched off or none saved means none shown`() {
        assertFalse(eligible(enabled = false))
        assertFalse(eligible(count = 0))
    }

    @Test
    fun `a room is dark from a dark spell or from the last reading`() {
        assertTrue(WallPhotoRules.roomIsDark(lowLightStartMs = 1_000L, lastReadingDark = false))
        // A wake clears the spell, but the sensor may have nothing new to say: the last reading counts.
        assertTrue(WallPhotoRules.roomIsDark(lowLightStartMs = null, lastReadingDark = true))
        // No sensor, or no dark reading: not known to be dark.
        assertFalse(WallPhotoRules.roomIsDark(lowLightStartMs = null, lastReadingDark = false))
    }

    @Test
    fun `the last reading is dark only below the threshold, and survives a wake`() {
        val wall = AmbientTierState(nowMs = 0L)
        assertFalse(wall.lastReadingDark)
        wall.onLuxReading(AMBIENT_LOW_LIGHT_LUX - 1f)
        assertTrue(wall.lastReadingDark)
        wall.wakeUp(nowMs = 1_000L)
        assertTrue(wall.lastReadingDark)
        wall.onLuxReading(AMBIENT_LOW_LIGHT_LUX)
        assertFalse(wall.lastReadingDark)
    }

    @Test
    fun `a wake fades the photo out quickly and anything else gently`() {
        assertEquals(WALL_PHOTO_WAKE_FADE_MS, WallPhotoRules.stopFadeMs(AmbientTier.ACTIVE))
        assertEquals(WALL_PHOTO_STOP_FADE_MS, WallPhotoRules.stopFadeMs(AmbientTier.SLEEP))
        assertEquals(WALL_PHOTO_STOP_FADE_MS, WallPhotoRules.stopFadeMs(AmbientTier.QUIET))
        assertTrue(WALL_PHOTO_WAKE_FADE_MS < WALL_PHOTO_STOP_FADE_MS)
    }

    @Test
    fun `the tuning constants are the agreed ones and the photo is dimmed`() {
        assertEquals(180_000L, WALL_PHOTO_TASKS_MS)
        assertEquals(5_000, WALL_PHOTO_FADE_IN_MS)
        assertEquals(60_000L, WALL_PHOTO_HOLD_MS)
        assertEquals(5_000, WALL_PHOTO_FADE_OUT_MS)
        assertEquals(0.85f, WallPhotoRules.photoOpacity(isDarkTheme = true))
        assertEquals(0.8f, WallPhotoRules.photoOpacity(isDarkTheme = false))
    }

    // ---- Order -----------------------------------------------------------------------------

    @Test
    fun `every photo is shown once before any repeats`() {
        val deck = PhotoDeck(Random(7))
        repeat(4) {
            val round = List(10) { deck.next(10) }
            assertEquals((0 until 10).toSet(), round.toSet())
        }
    }

    @Test
    fun `never the same photo twice in a row, even across rounds`() {
        for (seed in 0 until 50) {
            val deck = PhotoDeck(Random(seed))
            var last: Int? = null
            repeat(60) {
                val next = deck.next(3, notAfter = last)
                assertNotEquals("seed $seed", last, next)
                last = next
            }
        }
    }

    @Test
    fun `one photo is simply shown again`() {
        val deck = PhotoDeck(Random(1))
        assertEquals(0, deck.next(1))
        assertEquals(0, deck.next(1, notAfter = 0))
    }

    @Test
    fun `a new set of photos reshuffles`() {
        val deck = PhotoDeck(Random(3))
        deck.next(5)
        val afterChange = List(8) { deck.next(8) }
        assertEquals((0 until 8).toSet(), afterChange.toSet())
    }

    // ---- Timing ----------------------------------------------------------------------------

    private class Event(val atMs: Long, val what: String)

    private class RecordingStage(private val clock: () -> Long) : PhotoStage<String> {
        val events = mutableListOf<Event>()
        override fun setFrame(frame: String?) {
            events += Event(clock(), "frame ${frame ?: "none"}")
        }

        override suspend fun fadeTo(target: Float, durationMs: Int) {
            events += Event(clock(), "fade to $target over $durationMs")
            kotlinx.coroutines.delay(durationMs.toLong())
        }
    }

    @Test
    fun `tasks 3 minutes then a 5 s fade in, 60 s hold, 5 s fade back, then tasks again`() = runTest {
        val stage = RecordingStage { currentTime }
        val job = async {
            runPhotoCycle(
                photoCount = 4,
                deck = PhotoDeck(Random(5)),
                load = { index -> "photo$index" },
                stage = stage
            )
        }
        // Nothing happens for the whole task phase.
        advanceTimeBy(WALL_PHOTO_TASKS_MS - 1)
        assertTrue(stage.events.isEmpty())

        // A bit past the first cycle's end.
        val firstCycleMs = WALL_PHOTO_TASKS_MS + WALL_PHOTO_FADE_IN_MS + WALL_PHOTO_HOLD_MS + WALL_PHOTO_FADE_OUT_MS
        advanceTimeBy(firstCycleMs - WALL_PHOTO_TASKS_MS + 2)
        val first = stage.events
        assertEquals(4, first.size)
        assertTrue(first[0].what.startsWith("frame photo"))
        assertEquals(WALL_PHOTO_TASKS_MS, first[0].atMs)
        assertEquals("fade to 1.0 over $WALL_PHOTO_FADE_IN_MS", first[1].what)
        assertEquals(WALL_PHOTO_TASKS_MS, first[1].atMs)
        assertEquals("fade to 0.0 over $WALL_PHOTO_FADE_OUT_MS", first[2].what)
        assertEquals(WALL_PHOTO_TASKS_MS + WALL_PHOTO_FADE_IN_MS + WALL_PHOTO_HOLD_MS, first[2].atMs)
        assertEquals("frame none", first[3].what)
        assertEquals(firstCycleMs, first[3].atMs)

        // The next photo comes a full task phase later.
        advanceTimeBy(WALL_PHOTO_TASKS_MS)
        assertEquals(firstCycleMs + WALL_PHOTO_TASKS_MS, stage.events[4].atMs)
        job.cancel()
    }

    @Test
    fun `the photo on screen is never the same as the one before`() = runTest {
        val shown = mutableListOf<String>()
        val stage = object : PhotoStage<String> {
            override fun setFrame(frame: String?) {
                if (frame != null) shown += frame
            }

            override suspend fun fadeTo(target: Float, durationMs: Int) {
                kotlinx.coroutines.delay(durationMs.toLong())
            }
        }
        val job = async {
            runPhotoCycle(2, PhotoDeck(Random(11)), load = { "photo$it" }, stage = stage)
        }
        advanceTimeBy(20 * (WALL_PHOTO_TASKS_MS + WALL_PHOTO_FADE_IN_MS + WALL_PHOTO_HOLD_MS + WALL_PHOTO_FADE_OUT_MS))
        job.cancel()
        assertTrue(shown.size >= 10)
        shown.zipWithNext().forEach { (a, b) -> assertNotEquals(a, b) }
    }

    @Test
    fun `a photo that will not load is skipped and the next one is shown`() = runTest {
        val shown = mutableListOf<String>()
        val stage = object : PhotoStage<String> {
            override fun setFrame(frame: String?) {
                if (frame != null) shown += frame
            }

            override suspend fun fadeTo(target: Float, durationMs: Int) {
                kotlinx.coroutines.delay(durationMs.toLong())
            }
        }
        val job = async {
            // Photo 0 is a missing file.
            runPhotoCycle(3, PhotoDeck(Random(2)), load = { if (it == 0) null else "photo$it" }, stage = stage)
        }
        advanceTimeBy(30 * (WALL_PHOTO_TASKS_MS + WALL_PHOTO_FADE_IN_MS + WALL_PHOTO_HOLD_MS + WALL_PHOTO_FADE_OUT_MS))
        job.cancel()
        assertTrue(shown.isNotEmpty())
        assertFalse(shown.contains("photo0"))
    }

    @Test
    fun `when no photo will load nothing is shown and nothing blows up`() = runTest {
        val shown = mutableListOf<String>()
        val stage = object : PhotoStage<String> {
            override fun setFrame(frame: String?) {
                if (frame != null) shown += frame
            }

            override suspend fun fadeTo(target: Float, durationMs: Int) {}
        }
        val job = async {
            runPhotoCycle(3, PhotoDeck(Random(2)), load = { null }, stage = stage)
        }
        advanceTimeBy(5 * WALL_PHOTO_TASKS_MS)
        job.cancel()
        assertTrue(shown.isEmpty())
    }

    @Test
    fun `the next photo is loaded during the task phase, not at the fade`() = runTest {
        var loadedAtMs = -1L
        val stage = RecordingStage { currentTime }
        val job = async {
            runPhotoCycle(
                photoCount = 2,
                deck = PhotoDeck(Random(1)),
                load = { index ->
                    if (loadedAtMs < 0) loadedAtMs = currentTime
                    "photo$index"
                },
                stage = stage
            )
        }
        advanceTimeBy(1)
        assertEquals(0L, loadedAtMs)
        assertTrue(stage.events.isEmpty())
        job.cancel()
    }

    // ---- Sizes -----------------------------------------------------------------------------

    @Test
    fun `a photo is decoded at the largest power of two that is still as big as the screen needs`() {
        // 4000 x 3000 on a 1280 x 800 screen: fitted it is 1067 x 800, so 2 is as far as it can go.
        assertEquals(2, PhotoSizing.sampleSize(4000, 3000, 1280, 800))
        // Already smaller than the screen: no reduction.
        assertEquals(1, PhotoSizing.sampleSize(1024, 768, 1280, 800))
        // Very large.
        assertEquals(8, PhotoSizing.sampleSize(12000, 9000, 1280, 800))
        // Nonsense sizes are left alone.
        assertEquals(1, PhotoSizing.sampleSize(0, 0, 1280, 800))
    }

    @Test
    fun `a decoded photo is trimmed to fit the screen and never scaled up`() {
        // Wide: limited by the width.
        assertEquals(1280 to 640, PhotoSizing.fitWithin(4000, 2000, 1280, 800))
        // Tall: limited by the height.
        assertEquals(400 to 800, PhotoSizing.fitWithin(1000, 2000, 1280, 800))
        // Exactly the screen, and smaller than the screen.
        assertEquals(1280 to 800, PhotoSizing.fitWithin(1280, 800, 1280, 800))
        assertEquals(640 to 480, PhotoSizing.fitWithin(640, 480, 1280, 800))
    }

    // ---- Colour treatment ------------------------------------------------------------------

    private fun apply(m: FloatArray, r: Float, g: Float, b: Float): FloatArray =
        FloatArray(3) { row -> m[row * 5] * r + m[row * 5 + 1] * g + m[row * 5 + 2] * b + m[row * 5 + 4] }

    @Test
    fun `white stays bright and only warms slightly`() {
        val out = apply(WallPhotoRules.photoColourMatrix(isDarkTheme = false), 255f, 255f, 255f)
        assertEquals(255f, out[0], 0.5f)
        assertTrue(out[1] < out[0] && out[2] < out[1])
        assertTrue(out[2] > 255f * 0.85f)
    }

    @Test
    fun `the dark theme draws photos dimmer than the light theme`() {
        val dark = apply(WallPhotoRules.photoColourMatrix(isDarkTheme = true), 255f, 255f, 255f)
        val light = apply(WallPhotoRules.photoColourMatrix(isDarkTheme = false), 255f, 255f, 255f)
        assertTrue(dark[0] < light[0])
    }

    @Test
    fun `a strong colour is muted towards grey`() {
        val out = apply(WallPhotoRules.photoColourMatrix(isDarkTheme = false), 255f, 0f, 0f)
        // Pure red keeps most of its red but gains some green and blue, so it reads softer.
        assertTrue(out[0] < 255f && out[0] > 150f)
        assertTrue(out[1] > 20f && out[2] > 5f)
    }

    @Test
    fun `alpha passes through and nothing is added as an offset`() {
        val m = WallPhotoRules.photoColourMatrix(isDarkTheme = true)
        assertEquals(1f, m[18])
        for (i in listOf(4, 9, 14, 19, 15, 16, 17)) assertEquals(0f, m[i])
    }

    // ---- Blurred backdrop -----------------------------------------------------------------

    @Test
    fun `a landscape photo on the upright wall is cropped to its centre for the backdrop`() {
        val crop = PhotoSizing.coverCrop(1200, 800, 800, 1280)
        // 800 * 800 / 1280 = 500 wide, centred in 1200.
        assertEquals(listOf(350, 0, 500, 800), crop.toList())
    }

    @Test
    fun `a tall photo is cropped top and bottom instead`() {
        val crop = PhotoSizing.coverCrop(800, 2000, 800, 1280)
        assertEquals(listOf(0, 360, 800, 1280), crop.toList())
    }

    @Test
    fun `the backdrop keeps the screen's shape`() {
        assertEquals(WALL_PHOTO_BACKDROP_WIDTH to 64, PhotoSizing.backdropSize(800, 1280))
    }

    @Test
    fun `a flat colour stays the same colour after blurring`() {
        val colour = 0xFF336699.toInt()
        val out = blurArgb(IntArray(12 * 9) { colour }, 12, 9, radius = 3, passes = 3)
        assertTrue(out.all { it == colour })
    }

    @Test
    fun `blurring softens a hard edge and keeps the overall brightness`() {
        val w = 20
        val h = 4
        val px = IntArray(w * h) { if (it % w < w / 2) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val out = blurArgb(px, w, h, radius = 2, passes = 2)
        val red = { v: Int -> (v shr 16) and 0xFF }
        // Next to the edge the values are now in between, and the far ends are untouched.
        assertTrue(red(out[w / 2 - 1]) in 1..254)
        assertTrue(red(out[w / 2]) in 1..254)
        assertEquals(0, red(out[0]))
        assertEquals(255, red(out[w - 1]))
        // Each row's left half got darker as much as its right half got lighter (within rounding).
        val total = (0 until w).sumOf { red(out[it]) }
        assertTrue(total in (255 * w / 2 - w)..(255 * w / 2 + w))
        assertTrue(out.all { (it ushr 24) == 0xFF })
    }
}
