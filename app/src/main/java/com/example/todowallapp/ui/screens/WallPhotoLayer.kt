package com.example.todowallapp.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.annotation.SuppressLint
import android.media.ExifInterface
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.graphics.scale
import com.example.todowallapp.ui.theme.LocalWallColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val PHOTO_LOG_TAG = "WallPhotos"

/** One photo ready to show: the photo itself, and the blurred copy that fills the bands around it. */
internal class WallPhotoFrame(val photo: ImageBitmap, val backdrop: ImageBitmap?)

/**
 * The owner's photos on the quiet daytime screen, drawn over the whole wall (both pages).
 *
 * It only draws. It takes no focus, no key and no touch: there is no focusable, clickable or
 * pointer handler here, so every key and touch goes to the page underneath exactly as before. The
 * wake rules (the first input on a dimmed wall only wakes it) are decided by the pages from the
 * tier, which is QUIET the whole time a photo is up, so a click while a photo shows only wakes.
 *
 * [eligible] comes from [WallPhotoRules.isEligible]. While it is true the layer runs
 * [runPhotoCycle]; when it turns false the photo, if one is up, fades out over [WallPhotoRules.stopFadeMs]
 * for [tier] (quick when the owner woke the wall). [photos] is the current saved list: the store
 * deletes old files when a new set arrives, so no file is held longer than one decode.
 */
@Composable
internal fun WallPhotoLayer(
    photos: List<File>,
    eligible: Boolean,
    tier: AmbientTier,
    modifier: Modifier = Modifier
) {
    val colors = LocalWallColors.current
    val screen = LocalWindowInfo.current.containerSize
    val currentScreen by rememberUpdatedState(screen)
    val currentTier by rememberUpdatedState(tier)
    val opacity = remember { Animatable(0f) }
    var frame by remember { mutableStateOf<WallPhotoFrame?>(null) }
    val colourFilter = remember(colors.isDark) {
        ColorFilter.colorMatrix(ColorMatrix(WallPhotoRules.photoColourMatrix(colors.isDark)))
    }

    LaunchedEffect(eligible, photos) {
        // Anything still up from before (a photo when the wall woke, or when the set changed)
        // fades away first.
        if (frame != null) {
            opacity.animateTo(
                0f,
                tween(durationMillis = WallPhotoRules.stopFadeMs(currentTier), easing = FastOutSlowInEasing)
            )
        }
        frame = null
        if (!eligible || photos.isEmpty()) return@LaunchedEffect

        val stage = object : PhotoStage<WallPhotoFrame> {
            override fun setFrame(picture: WallPhotoFrame?) {
                frame = picture
            }

            override suspend fun fadeTo(target: Float, durationMs: Int) {
                opacity.animateTo(
                    target,
                    tween(durationMillis = durationMs, easing = FastOutSlowInEasing)
                )
            }
        }
        runPhotoCycle(
            photoCount = photos.size,
            deck = PhotoDeck(),
            load = { index ->
                withContext(Dispatchers.IO) {
                    val w = currentScreen.width
                    val h = currentScreen.height
                    decodeWallPhoto(photos[index], w, h)?.let { photo ->
                        WallPhotoFrame(photo.asImageBitmap(), makeBackdrop(photo, w, h)?.asImageBitmap())
                    }
                }
            },
            stage = stage
        )
    }

    val shown = frame
    if (shown != null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .graphicsLayer { alpha = opacity.value }
                // The page colour behind the photo, so the bars beside it match the dimmed wall.
                .background(colors.surfaceBackground)
        ) {
            // The bands above and below (or beside) the photo: a blurred, muted copy of the photo
            // itself, zoomed to fill, as most photo frames do. Drawn at a fraction of the photo's
            // strength so the page colour still shows through.
            shown.backdrop?.let { backdrop ->
                Image(
                    bitmap = backdrop,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    alpha = WALL_PHOTO_BACKDROP_OPACITY,
                    colorFilter = colourFilter,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Image(
                bitmap = shown.photo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                alignment = Alignment.Center,
                alpha = WallPhotoRules.photoOpacity(colors.isDark),
                // Muted, slightly warm colour, so the photo is no louder than the dim task list.
                colorFilter = colourFilter,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Decodes [file] no bigger than [maxW] by [maxH] (the screen), upright, in RGB_565 to halve the
 * memory. Returns null for a file that is gone or will not decode, so the caller skips it. Call
 * this off the main thread.
 */
internal fun decodeWallPhoto(file: File, maxW: Int, maxH: Int): Bitmap? {
    if (!file.isFile || maxW <= 0 || maxH <= 0) return null
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val orientation = exifOrientation(file)
        val turned = orientation in EXIF_AXES_SWAPPED
        val shownW = if (turned) bounds.outHeight else bounds.outWidth
        val shownH = if (turned) bounds.outWidth else bounds.outHeight

        val options = BitmapFactory.Options().apply {
            inSampleSize = PhotoSizing.sampleSize(shownW, shownH, maxW, maxH)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        var bitmap = BitmapFactory.decodeFile(file.path, options) ?: return null

        val matrix = exifMatrix(orientation)
        if (matrix != null) {
            val upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (upright !== bitmap) bitmap.recycle()
            bitmap = upright
        }

        // The power-of-two decode can still be up to twice the screen. Trim it to fit exactly.
        val (fitW, fitH) = PhotoSizing.fitWithin(bitmap.width, bitmap.height, maxW, maxH)
        if (fitW != bitmap.width || fitH != bitmap.height) {
            val scaled = bitmap.scale(fitW, fitH, filter = true)
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }
        bitmap
    } catch (e: Exception) {
        Log.d(PHOTO_LOG_TAG, "Skipping a photo that would not decode: ${e.javaClass.simpleName}")
        null
    } catch (e: OutOfMemoryError) {
        Log.d(PHOTO_LOG_TAG, "Skipping a photo: out of memory")
        null
    }
}

/**
 * A tiny, blurred copy of [photo] in the screen's shape, from its centre (what a zoom-to-fill
 * would show). Drawn stretched over the whole screen, the bilinear scaling smooths it further.
 * Returns null if it cannot be made; the photo then shows over the plain page colour. Call this
 * off the main thread.
 */
internal fun makeBackdrop(photo: Bitmap, screenW: Int, screenH: Int): Bitmap? = try {
    val (crop0, crop1, cropW, cropH) = PhotoSizing.coverCrop(photo.width, photo.height, screenW, screenH).toList()
    val (bw, bh) = PhotoSizing.backdropSize(screenW, screenH)
    val cropped = Bitmap.createBitmap(photo, crop0, crop1, cropW, cropH)
    val small = cropped.scale(bw, bh, filter = true)
    if (cropped !== photo && cropped !== small) cropped.recycle()
    val pixels = IntArray(bw * bh)
    small.getPixels(pixels, 0, bw, 0, 0, bw, bh)
    if (small !== photo) small.recycle()
    val blurred = blurArgb(pixels, bw, bh, WALL_PHOTO_BACKDROP_RADIUS, WALL_PHOTO_BACKDROP_PASSES)
    Bitmap.createBitmap(blurred, bw, bh, Bitmap.Config.ARGB_8888)
} catch (e: Exception) {
    Log.d(PHOTO_LOG_TAG, "No backdrop for this photo: ${e.javaClass.simpleName}")
    null
} catch (e: OutOfMemoryError) {
    null
}

/** The EXIF orientations that turn the photo on its side, so its width and height swap. */
private val EXIF_AXES_SWAPPED = setOf(
    ExifInterface.ORIENTATION_TRANSPOSE,
    ExifInterface.ORIENTATION_ROTATE_90,
    ExifInterface.ORIENTATION_TRANSVERSE,
    ExifInterface.ORIENTATION_ROTATE_270
)

/** What turns a photo with this EXIF orientation upright, or null when it already is. */
private fun exifMatrix(orientation: Int): Matrix? {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return null
    }
    return matrix
}

// The framework class is fine here: it only reads photos this app saved itself from Google, and
// pulling in the androidx one would add a library for one tag.
@SuppressLint("ExifInterface")
private fun exifOrientation(file: File): Int = try {
    ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
} catch (e: Exception) {
    ExifInterface.ORIENTATION_NORMAL
}
