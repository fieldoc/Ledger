package com.example.todowallapp.ui.screens

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.random.Random

// The daytime photo slideshow on the wall's quiet screen (design spec #9). Everything here is free
// of Compose and Android, so the timing and the rules can be unit tested. The screen that draws
// the photos is WallPhotoLayer.kt.

// ---- Tune these -------------------------------------------------------------------------------

/** How long the dim task list stays up between photos. */
internal const val WALL_PHOTO_TASKS_MS = 180_000L

/** How long the cross-fade from the task list to a photo takes. */
internal const val WALL_PHOTO_FADE_IN_MS = 5_000

/** How long one photo stays up once it has faded in. */
internal const val WALL_PHOTO_HOLD_MS = 60_000L

/** How long the cross-fade from a photo back to the task list takes. */
internal const val WALL_PHOTO_FADE_OUT_MS = 5_000

/** How long a photo takes to fade away when the wall stops being eligible (sleep hours, a dark room). */
internal const val WALL_PHOTO_STOP_FADE_MS = 1_000

/** How long it takes to fade away when the owner wakes the wall, so the tasks are back quickly. */
internal const val WALL_PHOTO_WAKE_FADE_MS = 400

/**
 * How strongly a photo is drawn over the page colour in the dark theme: 1 is full strength, lower
 * lets more of the page through.
 */
internal const val WALL_PHOTO_OPACITY_DARK = 0.85f

/**
 * The same for the light theme. Lower than the dark theme, because letting the light page through
 * softens the photo's contrast, which matters more there than darkening it.
 */
internal const val WALL_PHOTO_OPACITY_LIGHT = 0.8f

/** How much of a photo's colour is kept: 1 is untouched, 0 is grey. */
internal const val WALL_PHOTO_SATURATION = 0.55f

/** How bright a photo is drawn in the dark theme, before the page shows through. */
internal const val WALL_PHOTO_BRIGHTNESS_DARK = 0.85f

/** How bright a photo is drawn in the light theme. */
internal const val WALL_PHOTO_BRIGHTNESS_LIGHT = 1.0f

/** A slight warm shift, so photos sit in the page's palette: green and blue are pulled down a touch. */
internal const val WALL_PHOTO_WARM_GREEN = 0.97f
internal const val WALL_PHOTO_WARM_BLUE = 0.9f

// -----------------------------------------------------------------------------------------------

/** The rules for when photos may show and how they leave. */
internal object WallPhotoRules {

    /**
     * Whether the room is dark enough that a photo would light it up. The dark spell start is set
     * from the light sensor; whether the last reading was dark is kept too, because a wake clears
     * the spell and a sensor that only reports changes may say nothing more until the light changes.
     */
    fun roomIsDark(lowLightStartMs: Long?, lastReadingDark: Boolean): Boolean =
        lowLightStartMs != null || lastReadingDark

    /**
     * Photos show only on the quiet daytime screen: the wall is QUIET (never active, and sleep is
     * true black), outside the sleep schedule, in a lit room, with photos switched on and at
     * least one saved.
     */
    fun isEligible(
        tier: AmbientTier,
        inSleepSchedule: Boolean,
        roomIsDark: Boolean,
        photosEnabled: Boolean,
        photoCount: Int
    ): Boolean =
        tier == AmbientTier.QUIET && !inSleepSchedule && !roomIsDark && photosEnabled && photoCount > 0

    /** Fade-out length once photos stop being eligible: quick on a wake, gentle otherwise. */
    fun stopFadeMs(tier: AmbientTier): Int =
        if (tier == AmbientTier.ACTIVE) WALL_PHOTO_WAKE_FADE_MS else WALL_PHOTO_STOP_FADE_MS

    fun photoOpacity(isDarkTheme: Boolean): Float =
        if (isDarkTheme) WALL_PHOTO_OPACITY_DARK else WALL_PHOTO_OPACITY_LIGHT

    /**
     * The colour treatment for a photo, as a 4x5 colour matrix (row by row: red, green, blue,
     * alpha out; columns red, green, blue, alpha in, then an offset in 0..255). It mutes the colour
     * to [WALL_PHOTO_SATURATION], scales the brightness for the theme and adds a slight warm
     * shift, so a photo is no louder than the dim task list it replaces. Alpha is left alone.
     */
    fun photoColourMatrix(isDarkTheme: Boolean): FloatArray {
        val s = WALL_PHOTO_SATURATION
        val brightness = if (isDarkTheme) WALL_PHOTO_BRIGHTNESS_DARK else WALL_PHOTO_BRIGHTNESS_LIGHT
        // Rec. 709 luma weights: the grey a colour fades towards as saturation drops.
        val luma = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
        val warm = floatArrayOf(1f, WALL_PHOTO_WARM_GREEN, WALL_PHOTO_WARM_BLUE)
        val m = FloatArray(20)
        for (row in 0..2) {
            val gain = brightness * warm[row]
            for (col in 0..2) {
                val keep = if (row == col) s else 0f
                m[row * 5 + col] = gain * (keep + (1f - s) * luma[col])
            }
        }
        m[18] = 1f
        return m
    }
}

/**
 * Picks the order of photos: a shuffled round that goes through every photo once, then a new
 * shuffled round. Never gives the same photo twice in a row, even across the turn of a round
 * (unless there is only one photo). Make a new deck whenever the set of photos changes.
 */
internal class PhotoDeck(private val random: Random = Random.Default) {
    private val remaining = mutableListOf<Int>()
    private var deckSize = -1

    /** The index of the next photo, from 0 until [count]. [notAfter] is the one shown last. */
    fun next(count: Int, notAfter: Int? = null): Int {
        require(count > 0) { "There are no photos to pick from" }
        if (count != deckSize) {
            deckSize = count
            remaining.clear()
        }
        if (remaining.isEmpty()) {
            val round = (0 until count).shuffled(random).toMutableList()
            if (count > 1 && round.first() == notAfter) {
                val swapWith = random.nextInt(1, count)
                round[0] = round[swapWith].also { round[swapWith] = round[0] }
            }
            remaining.addAll(round)
        }
        return remaining.removeAt(0)
    }
}

/** What the slideshow needs from the screen. Kept small so the cycle can run in a unit test. */
internal interface PhotoStage<T : Any> {
    /** Puts [frame] on the photo layer, or takes it away when null. It starts invisible. */
    fun setFrame(frame: T?)

    /** Fades the photo layer to [target] opacity (0 to 1) over [durationMs], and returns when done. */
    suspend fun fadeTo(target: Float, durationMs: Int)
}

/**
 * The slideshow loop: the task list for [WALL_PHOTO_TASKS_MS] while the next photo loads in the
 * background, a cross-fade to the photo, the photo for [WALL_PHOTO_HOLD_MS], a cross-fade back.
 * Runs until cancelled, which is how it stops (the caller then fades the layer out).
 *
 * [load] returns the picture for the photo at an index, or null when that photo cannot be shown
 * (the file is gone or won't decode); such a photo is skipped without a word. At most one picture
 * is held ahead of the one on screen, and never both at once, so the memory use stays small.
 */
internal suspend fun <T : Any> runPhotoCycle(
    photoCount: Int,
    deck: PhotoDeck,
    load: suspend (index: Int) -> T?,
    stage: PhotoStage<T>,
    tasksMs: Long = WALL_PHOTO_TASKS_MS,
    fadeInMs: Int = WALL_PHOTO_FADE_IN_MS,
    holdMs: Long = WALL_PHOTO_HOLD_MS,
    fadeOutMs: Int = WALL_PHOTO_FADE_OUT_MS
) {
    if (photoCount <= 0) return
    var lastShown: Int? = null
    while (true) {
        val next: Pair<Int, T>? = coroutineScope {
            val loading = async {
                var found: Pair<Int, T>? = null
                var tried = 0
                while (found == null && tried < photoCount) {
                    tried++
                    val index = deck.next(photoCount, notAfter = lastShown)
                    found = load(index)?.let { index to it }
                }
                found
            }
            delay(tasksMs)
            loading.await()
        }
        // Nothing could be loaded: stay on the task list and try again after another wait.
        if (next == null) continue
        val (index, frame) = next
        stage.setFrame(frame)
        stage.fadeTo(1f, fadeInMs)
        lastShown = index
        delay(holdMs)
        stage.fadeTo(0f, fadeOutMs)
        stage.setFrame(null)
    }
}

/** Sizes for decoding a photo no bigger than the screen. */
internal object PhotoSizing {

    /**
     * The largest power-of-two `inSampleSize` that still leaves the decoded photo at least as big
     * as it will be drawn when fitted inside [maxW] by [maxH]. 1 when the photo is already small.
     */
    fun sampleSize(srcW: Int, srcH: Int, maxW: Int, maxH: Int): Int {
        if (srcW <= 0 || srcH <= 0 || maxW <= 0 || maxH <= 0) return 1
        val ratio = maxOf(srcW.toFloat() / maxW, srcH.toFloat() / maxH)
        var sample = 1
        while (sample * 2 <= ratio) sample *= 2
        return sample
    }

    /** [w] by [h] scaled down to fit inside [maxW] by [maxH], keeping its shape. Never scales up. */
    fun fitWithin(w: Int, h: Int, maxW: Int, maxH: Int): Pair<Int, Int> {
        if (w <= 0 || h <= 0 || maxW <= 0 || maxH <= 0) return w to h
        val scale = minOf(maxW.toFloat() / w, maxH.toFloat() / h, 1f)
        if (scale >= 1f) return w to h
        return maxOf(1, (w * scale).toInt()) to maxOf(1, (h * scale).toInt())
    }
}
