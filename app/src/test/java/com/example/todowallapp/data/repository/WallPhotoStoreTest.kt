package com.example.todowallapp.data.repository

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WallPhotoStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun photo(id: String) = PickedPhoto(id, "https://lh3.example/$id", "image/jpeg", "$id.jpg", 100, 100)

    /** Writes the photo id as its content, or fails for the ids in [failing]. */
    private fun fakeDownload(failing: Set<String> = emptySet(), seen: MutableList<String>? = null):
        suspend (String, File) -> Result<Unit> = { baseUrl, dest ->
        val id = baseUrl.substringAfterLast('/')
        seen?.add(id)
        if (id in failing) {
            Result.failure(java.io.IOException("no"))
        } else {
            dest.writeText(id)
            Result.success(Unit)
        }
    }

    @Test
    fun `file names are a stable hash of the id`() {
        assertEquals(photoFileName("abc"), photoFileName("abc"))
        assertTrue(photoFileName("abc") != photoFileName("abd"))
        assertTrue(Regex("[0-9a-f]{24}\\.jpg").matches(photoFileName("a/b+c=")))
    }

    @Test
    fun `a new store with no folder has no photos`() {
        assertTrue(WallPhotoStore(folder.root).photos.value.isEmpty())
    }

    @Test
    fun `a first import saves every photo and reports progress`() = runBlocking {
        val store = WallPhotoStore(folder.root)
        val progress = mutableListOf<Pair<Int, Int>>()

        val saved = store.replaceWith(
            photos = listOf(photo("a"), photo("b"), photo("c")),
            download = fakeDownload(),
            onProgress = { done, total -> synchronized(progress) { progress += done to total } }
        )

        assertEquals(3, saved)
        assertEquals(3, store.photos.value.size)
        assertEquals(setOf("a", "b", "c"), store.photos.value.map { it.readText() }.toSet())
        assertEquals(0 to 3, progress.first())
        assertEquals(3 to 3, progress.last())
        assertFalse(File(folder.root, WallPhotoStore.INCOMING_DIR_NAME).exists())
    }

    @Test
    fun `a new set replaces the old one and deletes its files`() = runBlocking {
        val store = WallPhotoStore(folder.root)
        store.replaceWith(listOf(photo("a"), photo("b")), fakeDownload())
        val oldFiles = store.photos.value

        store.replaceWith(listOf(photo("c")), fakeDownload())

        assertEquals(listOf("c"), store.photos.value.map { it.readText() })
        assertTrue(oldFiles.none { it.exists() })
        assertEquals(1, File(folder.root, WallPhotoStore.PHOTO_DIR_NAME).listFiles()!!.size)
    }

    @Test
    fun `a photo that is already saved is not downloaded again`() = runBlocking {
        val store = WallPhotoStore(folder.root)
        store.replaceWith(listOf(photo("a")), fakeDownload())
        val seen = mutableListOf<String>()

        val saved = store.replaceWith(listOf(photo("a"), photo("b")), fakeDownload(seen = seen))

        assertEquals(2, saved)
        assertEquals(listOf("b"), seen)
    }

    @Test
    fun `if nothing downloads the old set is kept`() = runBlocking {
        val store = WallPhotoStore(folder.root)
        store.replaceWith(listOf(photo("a")), fakeDownload())
        val before = store.photos.value

        val saved = store.replaceWith(listOf(photo("x"), photo("y")), fakeDownload(failing = setOf("x", "y")))

        assertEquals(0, saved)
        assertEquals(before, store.photos.value)
        assertTrue(before.all { it.exists() })
        assertFalse(File(folder.root, WallPhotoStore.INCOMING_DIR_NAME).exists())
    }

    @Test
    fun `a failed photo is skipped and the rest are kept`() = runBlocking {
        val store = WallPhotoStore(folder.root)

        val saved = store.replaceWith(listOf(photo("a"), photo("b"), photo("c")), fakeDownload(failing = setOf("b")))

        assertEquals(2, saved)
        assertEquals(setOf("a", "c"), store.photos.value.map { it.readText() }.toSet())
    }

    @Test
    fun `the same photo picked twice is saved once`() = runBlocking {
        val store = WallPhotoStore(folder.root)

        assertEquals(1, store.replaceWith(listOf(photo("a"), photo("a")), fakeDownload()))
        assertEquals(1, store.photos.value.size)
    }

    @Test
    fun `saved photos are read from disk by load`() = runBlocking {
        WallPhotoStore(folder.root).replaceWith(listOf(photo("a"), photo("b")), fakeDownload())

        val fresh = WallPhotoStore(folder.root)
        // The constructor does no disk work; the list fills when load runs.
        assertTrue(fresh.photos.value.isEmpty())
        fresh.load()
        assertEquals(2, fresh.photos.value.size)
    }

    private fun dir(name: String) = File(folder.root, name).also { it.mkdirs() }

    @Test
    fun `load puts the old set back when a swap was cut short`() = runBlocking {
        // The old set was moved aside and the app died before the new one took its place.
        File(dir(WallPhotoStore.OLD_DIR_NAME), "a.jpg").writeText("a")
        File(dir(WallPhotoStore.INCOMING_DIR_NAME), "b.jpg").writeText("half")
        val store = WallPhotoStore(folder.root)

        store.load()

        assertEquals(listOf("a"), store.photos.value.map { it.readText() })
        assertFalse(File(folder.root, WallPhotoStore.OLD_DIR_NAME).exists())
        assertFalse(File(folder.root, WallPhotoStore.INCOMING_DIR_NAME).exists())
    }

    @Test
    fun `load deletes an old set left behind after a finished swap`() = runBlocking {
        File(dir(WallPhotoStore.PHOTO_DIR_NAME), "new.jpg").writeText("new")
        File(dir(WallPhotoStore.OLD_DIR_NAME), "old.jpg").writeText("old")
        val store = WallPhotoStore(folder.root)

        store.load()

        assertEquals(listOf("new"), store.photos.value.map { it.readText() })
        assertFalse(File(folder.root, WallPhotoStore.OLD_DIR_NAME).exists())
    }

    @Test
    fun `a swap that cannot move the new set in puts the old one back`() = runBlocking {
        var failIncomingMove = false
        val store = WallPhotoStore(folder.root) { from, to ->
            if (failIncomingMove && from.name == WallPhotoStore.INCOMING_DIR_NAME) false else from.renameTo(to)
        }
        store.replaceWith(listOf(photo("a")), fakeDownload())
        failIncomingMove = true

        val failure = runCatching { store.replaceWith(listOf(photo("b")), fakeDownload()) }.exceptionOrNull()

        assertTrue(failure is java.io.IOException)
        assertEquals(listOf("a"), store.photos.value.map { it.readText() })
        assertTrue(store.photos.value.all { it.exists() })
        assertFalse(File(folder.root, WallPhotoStore.INCOMING_DIR_NAME).exists())
        assertFalse(File(folder.root, WallPhotoStore.OLD_DIR_NAME).exists())
    }

    @Test
    fun `a swap that cannot move the old set aside leaves it alone`() = runBlocking {
        var failOldMove = false
        val store = WallPhotoStore(folder.root) { from, to ->
            if (failOldMove && from.name == WallPhotoStore.PHOTO_DIR_NAME) false else from.renameTo(to)
        }
        store.replaceWith(listOf(photo("a")), fakeDownload())
        failOldMove = true

        val failure = runCatching { store.replaceWith(listOf(photo("b")), fakeDownload()) }.exceptionOrNull()

        assertTrue(failure is java.io.IOException)
        assertEquals(listOf("a"), store.photos.value.map { it.readText() })
        assertFalse(File(folder.root, WallPhotoStore.INCOMING_DIR_NAME).exists())
    }

    @Test
    fun `an unexpected error while saving cleans up and keeps the old set`() = runBlocking {
        val store = WallPhotoStore(folder.root)
        store.replaceWith(listOf(photo("a")), fakeDownload())

        val failure = runCatching {
            store.replaceWith(listOf(photo("b")), { _, _ -> throw IllegalStateException("disk full") })
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals(listOf("a"), store.photos.value.map { it.readText() })
        assertFalse(File(folder.root, WallPhotoStore.INCOMING_DIR_NAME).exists())
    }

    @Test
    fun `clear removes every saved photo`() = runBlocking {
        val store = WallPhotoStore(folder.root)
        store.replaceWith(listOf(photo("a")), fakeDownload())

        store.clear()

        assertTrue(store.photos.value.isEmpty())
        assertEquals(0, File(folder.root, WallPhotoStore.PHOTO_DIR_NAME).listFiles()?.size ?: 0)
    }

    @Test
    fun `clear also removes leftovers of a cut-short swap`() = runBlocking {
        File(dir(WallPhotoStore.OLD_DIR_NAME), "a.jpg").writeText("a")
        val store = WallPhotoStore(folder.root)

        store.clear()
        store.load()

        assertTrue(store.photos.value.isEmpty())
        assertFalse(File(folder.root, WallPhotoStore.OLD_DIR_NAME).exists())
    }
}
