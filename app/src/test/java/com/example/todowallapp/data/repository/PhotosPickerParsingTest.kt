package com.example.todowallapp.data.repository

import com.example.todowallapp.auth.PhotosAccessException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.time.Duration
import java.time.Instant

class PhotosPickerParsingTest {

    // --- Durations and times -------------------------------------------------------------

    @Test
    fun `durations with and without a fraction are read`() {
        assertEquals(Duration.ofMillis(3500), parsePhotosDuration("3.5s"))
        assertEquals(Duration.ofSeconds(900), parsePhotosDuration("900s"))
        assertEquals(Duration.ofMillis(250), parsePhotosDuration("0.25s"))
        assertEquals(Duration.ofNanos(1), parsePhotosDuration("0.000000001s"))
    }

    @Test
    fun `durations that cannot be read give null`() {
        assertNull(parsePhotosDuration(null))
        assertNull(parsePhotosDuration(""))
        assertNull(parsePhotosDuration("3.5"))
        assertNull(parsePhotosDuration("-1s"))
        assertNull(parsePhotosDuration("abc"))
        assertNull(parsePhotosDuration("1.2345678901s"))
    }

    @Test
    fun `times are read with Z and with an offset`() {
        val expected = Instant.parse("2026-12-14T18:30:00Z")
        assertEquals(expected, parsePhotosTime("2026-12-14T18:30:00Z"))
        assertEquals(expected, parsePhotosTime("2026-12-14T10:30:00-08:00"))
        assertEquals(Instant.parse("2026-12-14T18:30:00.123456Z"), parsePhotosTime("2026-12-14T18:30:00.123456Z"))
        assertNull(parsePhotosTime("tomorrow"))
        assertNull(parsePhotosTime(null))
    }

    // --- Sessions ------------------------------------------------------------------------

    @Test
    fun `a session that is still waiting carries its polling settings`() {
        val session = parsePickingSession(
            """
            {"id":"abc123","pickerUri":"https://photos.google.com/picker/abc123",
             "pollingConfig":{"pollInterval":"3.5s","timeoutIn":"900s"},
             "expireTime":"2026-12-14T19:00:00Z","mediaItemsSet":false}
            """.trimIndent()
        )

        assertEquals("abc123", session.id)
        assertEquals("https://photos.google.com/picker/abc123", session.pickerUri)
        assertEquals(Duration.ofMillis(3500), session.pollInterval)
        assertEquals(Duration.ofSeconds(900), session.timeoutIn)
        assertEquals(Instant.parse("2026-12-14T19:00:00Z"), session.expireTime)
        assertFalse(session.mediaItemsSet)
    }

    @Test
    fun `a finished session has no polling settings`() {
        val session = parsePickingSession(
            """{"id":"abc123","pickerUri":"https://x/y","mediaItemsSet":true}"""
        )

        assertTrue(session.mediaItemsSet)
        assertNull(session.pollInterval)
        assertNull(session.timeoutIn)
        assertNull(session.expireTime)
    }

    @Test
    fun `a finished session without a picker link is still read`() {
        // Google may leave the link out once the owner has tapped Done; the wall must not fail then.
        val session = parsePickingSession("""{"id":"abc","mediaItemsSet":true}""")

        assertEquals("abc", session.id)
        assertNull(session.pickerUri)
        assertTrue(session.mediaItemsSet)
    }

    @Test
    fun `a session without an id is rejected`() {
        try {
            parsePickingSession("""{"pickerUri":"https://x/y"}""")
            fail("expected an exception")
        } catch (expected: IllegalArgumentException) {
        }
    }

    // --- Picked items --------------------------------------------------------------------

    @Test
    fun `a page keeps photos and drops videos and items with no link`() {
        val page = parseMediaItemsPage(
            """
            {"mediaItems":[
              {"id":"p1","createTime":"2026-01-01T00:00:00Z","type":"PHOTO",
               "mediaFile":{"baseUrl":"https://lh3.example/p1","mimeType":"image/jpeg","filename":"a.jpg",
                            "mediaFileMetadata":{"width":4000,"height":3000}}},
              {"id":"v1","type":"VIDEO",
               "mediaFile":{"baseUrl":"https://lh3.example/v1","mimeType":"video/mp4","filename":"b.mp4"}},
              {"id":"u1","type":"TYPE_UNSPECIFIED",
               "mediaFile":{"baseUrl":"https://lh3.example/u1","mimeType":"image/png"}},
              {"id":"u2","type":"TYPE_UNSPECIFIED",
               "mediaFile":{"baseUrl":"https://lh3.example/u2","mimeType":"application/pdf"}},
              {"id":"nolink","type":"PHOTO","mediaFile":{"mimeType":"image/jpeg"}}
            ],"nextPageToken":"page2"}
            """.trimIndent()
        )

        assertEquals(listOf("p1", "u1"), page.photos.map { it.id })
        assertEquals("page2", page.nextPageToken)
        val first = page.photos.first()
        assertEquals("https://lh3.example/p1", first.baseUrl)
        assertEquals("a.jpg", first.filename)
        assertEquals(4000, first.width)
        assertEquals(3000, first.height)
        assertNull(page.photos[1].width)
    }

    @Test
    fun `a last page has no next token and an empty reply has no photos`() {
        val last = parseMediaItemsPage(
            """{"mediaItems":[{"id":"p1","type":"PHOTO","mediaFile":{"baseUrl":"https://x/1"}}]}"""
        )
        assertNull(last.nextPageToken)
        assertEquals(1, last.photos.size)

        val empty = parseMediaItemsPage("{}")
        assertTrue(empty.photos.isEmpty())
        assertNull(empty.nextPageToken)
    }

    @Test
    fun `downloads ask for a 1280 pixel box`() {
        assertEquals("https://lh3.example/p1=w1280-h1280", photoDownloadUrl("https://lh3.example/p1"))
    }

    // --- Error mapping -------------------------------------------------------------------

    @Test
    fun `a missing Photos account is told apart from picking not finished`() {
        val body = """{"error":{"code":400,"status":"FAILED_PRECONDITION","message":"nope"}}"""

        assertTrue(mapPhotosHttpError(400, body, whileCreatingSession = true) is PhotosPickerError.NoPhotosAccount)
        val listing = mapPhotosHttpError(400, body, whileCreatingSession = false)
        assertTrue(listing is PhotosPickerError.Other)
        assertTrue(listing.message!!.contains("isn't finished"))
    }

    @Test
    fun `a switched off API is told apart from a missing permission`() {
        val disabled = """
            {"error":{"code":403,"status":"PERMISSION_DENIED",
             "message":"Google Photos Picker API has not been used in project 123 before or it is disabled.",
             "details":[{"reason":"SERVICE_DISABLED"}]}}
        """.trimIndent()
        val scope = """{"error":{"code":403,"status":"PERMISSION_DENIED","message":"Request had insufficient authentication scopes."}}"""

        assertTrue(mapPhotosHttpError(403, disabled, false) is PhotosPickerError.ApiNotEnabled)
        assertTrue(mapPhotosHttpError(403, scope, false) is PhotosPickerError.PermissionMissing)
        assertTrue(mapPhotosHttpError(401, "", false) is PhotosPickerError.PermissionMissing)
    }

    @Test
    fun `too many sessions, expired sessions and server trouble give plain messages`() {
        val exhausted = mapPhotosHttpError(429, """{"error":{"status":"RESOURCE_EXHAUSTED"}}""", true)
        assertTrue(exhausted.message!!.contains("too many"))
        assertTrue(mapPhotosHttpError(404, "", false).message!!.contains("expired"))
        assertTrue(mapPhotosHttpError(503, "<html>", false).message!!.contains("503"))
        assertTrue(mapPhotosHttpError(418, "not json", false) is PhotosPickerError.Other)
    }

    @Test
    fun `thrown failures map to the screen's errors`() {
        assertTrue(IOException("x").toPhotosError() is PhotosPickerError.Network)
        assertTrue(PhotosAccessException("x").toPhotosError() is PhotosPickerError.PermissionMissing)
        assertTrue(IllegalStateException("x").toPhotosError() is PhotosPickerError.Other)
        assertTrue(PhotosHttpFailure(401, "").toPhotosError() is PhotosPickerError.PermissionMissing)
    }

    // --- Token retry ---------------------------------------------------------------------

    @Test
    fun `a 401 drops the token and retries once with a new one`() = runBlocking {
        val tokens = ArrayDeque(listOf("old", "new"))
        val invalidated = mutableListOf<String>()
        val used = mutableListOf<String>()

        val result = withPhotosToken(
            getToken = { Result.success(tokens.removeFirst()) },
            invalidate = { invalidated += it },
            block = { token ->
                used += token
                if (token == "old") throw PhotosHttpFailure(401, "")
                "ok"
            }
        )

        assertEquals("ok", result)
        assertEquals(listOf("old", "new"), used)
        assertEquals(listOf("old"), invalidated)
    }

    @Test
    fun `a second 401 is not retried again`() = runBlocking {
        var calls = 0
        try {
            withPhotosToken(
                getToken = { Result.success("t${calls}") },
                invalidate = {},
                block = { calls++; throw PhotosHttpFailure(401, "") }
            )
            fail("expected a failure")
        } catch (e: PhotosHttpFailure) {
            assertEquals(401, e.code)
        }
        assertEquals(2, calls)
    }

    @Test
    fun `other failures are not retried`() = runBlocking {
        var calls = 0
        try {
            withPhotosToken(
                getToken = { Result.success("t") },
                invalidate = { fail("should not invalidate") },
                block = { calls++; throw PhotosHttpFailure(503, "") }
            )
            fail("expected a failure")
        } catch (e: PhotosHttpFailure) {
            assertEquals(503, e.code)
        }
        assertEquals(1, calls)
    }

    @Test
    fun `a token that cannot be had fails the call`() = runBlocking {
        try {
            withPhotosToken(
                getToken = { Result.failure(PhotosAccessException("not signed in")) },
                invalidate = {},
                block = { "never" }
            )
            fail("expected a failure")
        } catch (e: PhotosAccessException) {
            assertEquals("not signed in", e.message)
        }
    }
}
