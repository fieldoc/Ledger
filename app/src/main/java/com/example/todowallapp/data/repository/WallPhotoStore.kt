package com.example.todowallapp.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

/**
 * Where picked photos are saved. The picking coordinator only needs this one call, which also
 * lets its tests use a fake.
 */
interface PhotoImporter {

    /**
     * Saves [photos] as the new set, replacing the old one only if at least one saved.
     * [download] fetches one photo into the file it is given. [onProgress] is told how many photos
     * have been dealt with (saved or failed) out of the total. Returns how many were saved; 0
     * means the old set was left alone.
     */
    suspend fun replaceWith(
        photos: List<PickedPhoto>,
        download: suspend (baseUrl: String, dest: File) -> Result<Unit>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Int
}

/**
 * The wall's own copies of the photos the owner picked, in `wall_photos/` under [filesDir].
 * Google's download links expire after about an hour, so the slideshow always shows these files.
 *
 * [photos] is the saved set. It starts empty and is filled by [load], which reads the folder off
 * the main thread (the app container calls it once at start). A new set is downloaded into
 * `wall_photos_incoming/` first and swapped in only when at least one photo arrived, so a bad
 * run, a cancel or a dropped connection never empties the slideshow. The swap itself moves the
 * old folder aside to `wall_photos_old/` before the new one takes its place, and [load] puts the
 * old one back if the app was killed in between, so a full disk or a crash cannot lose the set.
 *
 * [rename] moves a folder and says whether it worked. Tests pass their own to make it fail.
 *
 * When the set is swapped, the old files are deleted. A screen that is still showing one of them
 * should switch to the new list from [photos] rather than keep a [File] it was given earlier.
 */
class WallPhotoStore(
    filesDir: File,
    private val rename: (from: File, to: File) -> Boolean = { from, to -> from.renameTo(to) }
) : PhotoImporter {

    private val photoDir = File(filesDir, PHOTO_DIR_NAME)
    private val incomingDir = File(filesDir, INCOMING_DIR_NAME)
    private val oldDir = File(filesDir, OLD_DIR_NAME)
    private val swapLock = Mutex()

    private val _photos = MutableStateFlow<List<File>>(emptyList())

    /** The saved photos, sorted by file name. Order has no meaning, so shuffle if you want variety. */
    val photos: StateFlow<List<File>> = _photos.asStateFlow()

    /**
     * Reads the saved photos from disk, off the main thread, after tidying up whatever an
     * interrupted swap left behind. Call it once when the app starts.
     */
    suspend fun load() {
        swapLock.withLock {
            withContext(Dispatchers.IO) {
                recoverFromInterruptedSwap()
                _photos.value = listSavedPhotos()
            }
        }
    }

    /**
     * A swap that was cut short leaves the old set in `wall_photos_old/` (the new one never took
     * its place) or leaves it behind after taking its place. Either way the set is whole again
     * here, and any half-downloaded incoming folder is thrown away.
     */
    private fun recoverFromInterruptedSwap() {
        if (!photoDir.exists() && oldDir.exists()) {
            rename(oldDir, photoDir)
        } else {
            oldDir.deleteRecursively()
        }
        incomingDir.deleteRecursively()
    }

    override suspend fun replaceWith(
        photos: List<PickedPhoto>,
        download: suspend (baseUrl: String, dest: File) -> Result<Unit>,
        onProgress: (done: Int, total: Int) -> Unit
    ): Int = swapLock.withLock {
        val unique = photos.distinctBy { photoFileName(it.id) }
        if (unique.isEmpty()) return@withLock 0
        try {
            withContext(Dispatchers.IO) {
                incomingDir.deleteRecursively()
                incomingDir.mkdirs()
                downloadAll(unique, download, onProgress)
                val saved = unique
                    .map { File(incomingDir, photoFileName(it.id)) }
                    .filter { it.isFile && it.length() > 0L }
                if (saved.isEmpty()) {
                    incomingDir.deleteRecursively()
                    return@withContext 0
                }
                // Past this point the swap runs to the end even if the caller is cancelled, so the
                // folder is never left half old and half new.
                withContext(NonCancellable) { swapIn(saved) }
                saved.size
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) { incomingDir.deleteRecursively() }
            throw e
        } catch (e: Exception) {
            // Anything else (a full disk, a folder that would not move): the old set stays, the
            // half-finished new one goes, and the caller hears about it.
            withContext(NonCancellable + Dispatchers.IO) { incomingDir.deleteRecursively() }
            throw e
        }
    }

    /** Deletes every saved photo, for when the owner wants the slideshow gone. */
    suspend fun clear() {
        swapLock.withLock {
            withContext(Dispatchers.IO) {
                photoDir.deleteRecursively()
                oldDir.deleteRecursively()
                incomingDir.deleteRecursively()
                _photos.value = emptyList()
            }
        }
    }

    /** Fetches up to [PARALLEL_DOWNLOADS] photos at a time. A failed photo is skipped, not fatal. */
    private suspend fun downloadAll(
        photos: List<PickedPhoto>,
        download: suspend (baseUrl: String, dest: File) -> Result<Unit>,
        onProgress: (done: Int, total: Int) -> Unit
    ) {
        val total = photos.size
        val done = AtomicInteger(0)
        val slots = Semaphore(PARALLEL_DOWNLOADS)
        onProgress(0, total)
        coroutineScope {
            photos.map { photo ->
                async {
                    slots.acquire()
                    try {
                        val target = File(incomingDir, photoFileName(photo.id))
                        val existing = File(photoDir, target.name)
                        // A photo that is already saved needs no second download.
                        val reused = existing.isFile && existing.length() > 0L &&
                            runCatching { existing.copyTo(target, overwrite = true) }.isSuccess
                        if (!reused) download(photo.baseUrl, target).onFailure { target.delete() }
                    } finally {
                        slots.release()
                    }
                    onProgress(done.incrementAndGet(), total)
                }
            }.awaitAll()
        }
    }

    /**
     * Makes the incoming folder the saved set: the old folder is moved aside, the incoming one is
     * moved into its place, and only then is the old one deleted. If the second move fails the
     * old folder is put back, so there is always a whole set on disk. [photos] is refreshed from
     * disk however this ends.
     */
    private fun swapIn(newFiles: List<File>) {
        try {
            // Keep only the photos that arrived whole; the folder is moved as it stands.
            val keep = newFiles.map { it.name }.toSet()
            incomingDir.listFiles()?.filter { it.name !in keep }?.forEach { it.deleteRecursively() }

            oldDir.deleteRecursively()
            val hadOldSet = photoDir.exists()
            if (hadOldSet && !rename(photoDir, oldDir)) {
                throw IOException("Could not move the old photos aside")
            }
            if (!rename(incomingDir, photoDir)) {
                if (hadOldSet) rename(oldDir, photoDir)
                throw IOException("Could not put the new photos in place")
            }
            oldDir.deleteRecursively()
        } finally {
            _photos.value = listSavedPhotos()
        }
    }

    private fun listSavedPhotos(): List<File> =
        photoDir.listFiles { file -> file.isFile && file.name.endsWith(".jpg") && file.length() > 0L }
            ?.sortedBy { it.name }
            .orEmpty()

    companion object {
        const val PHOTO_DIR_NAME = "wall_photos"
        const val INCOMING_DIR_NAME = "wall_photos_incoming"
        const val OLD_DIR_NAME = "wall_photos_old"
        private const val PARALLEL_DOWNLOADS = 3
    }
}

/** The saved file name for a media item: a hash of its id, so odd characters never reach the disk. */
internal fun photoFileName(mediaItemId: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(mediaItemId.toByteArray(Charsets.UTF_8))
    return digest.take(12).joinToString("") { "%02x".format(it) } + ".jpg"
}
