package com.example.todowallapp.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL

/** Photo downloads follow redirects by hand, and the bearer token never leaves the first host. */
class PhotosRedirectTest {

    private val start = URL("https://lh3.googleusercontent.com/abc=w1280-h800")

    @Test
    fun `a redirect to another https address is followed`() {
        assertEquals(
            URL("https://other.example/photo.jpg"),
            resolveRedirect(start, "https://other.example/photo.jpg")
        )
    }

    @Test
    fun `a relative redirect stays on the same host`() {
        assertEquals(
            URL("https://lh3.googleusercontent.com/next"),
            resolveRedirect(start, "/next")
        )
    }

    @Test
    fun `a redirect to plain http, or with no usable address, is not followed`() {
        assertNull(resolveRedirect(start, "http://lh3.googleusercontent.com/abc"))
        assertNull(resolveRedirect(start, null))
        assertNull(resolveRedirect(start, ""))
        assertNull(resolveRedirect(start, "ftp://example.test/x"))
    }

    @Test
    fun `the token goes only to the same host over https`() {
        assertTrue(sendsTokenTo(start, URL("https://LH3.googleusercontent.com/other")))
        assertFalse(sendsTokenTo(start, URL("https://evil.example/abc")))
        assertFalse(sendsTokenTo(start, URL("https://lh3.googleusercontent.com.evil.example/abc")))
        assertFalse(sendsTokenTo(start, URL("https://lh3.googleusercontent.com:8443/abc")))
        assertFalse(sendsTokenTo(start, URL("http://lh3.googleusercontent.com/abc")))
    }
}
