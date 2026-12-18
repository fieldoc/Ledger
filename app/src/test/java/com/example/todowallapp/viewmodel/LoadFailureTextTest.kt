package com.example.todowallapp.viewmodel

import com.google.api.client.http.HttpHeaders
import com.google.api.client.http.HttpResponseException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class LoadFailureTextTest {

    private fun http(status: Int) =
        HttpResponseException.Builder(status, "raw message", HttpHeaders()).build()

    @Test
    fun `no network is said in plain words`() {
        assertEquals("The wall can't reach the internet.", plainLoadFailureReason(UnknownHostException("tasks.googleapis.com")))
    }

    @Test
    fun `a wrapped network error is still recognised`() {
        val wrapped = RuntimeException("wrapper", UnknownHostException("x"))
        assertEquals("The wall can't reach the internet.", plainLoadFailureReason(wrapped))
    }

    @Test
    fun `a timeout and a dropped connection read differently`() {
        assertEquals("Google took too long to answer.", plainLoadFailureReason(SocketTimeoutException("timed out")))
        assertEquals("The connection dropped.", plainLoadFailureReason(IOException("reset")))
    }

    @Test
    fun `http statuses map to short sentences`() {
        assertEquals("Google asked the wall to slow down.", plainLoadFailureReason(http(429)))
        assertEquals("Google Tasks isn't answering right now.", plainLoadFailureReason(http(503)))
        assertEquals("Google refused the request.", plainLoadFailureReason(http(403)))
    }

    @Test
    fun `unknown errors never show a class name or raw message`() {
        val text = plainLoadFailureReason(IllegalStateException("kaboom internal detail"))
        assertEquals("Something went wrong.", text)
        assertFalse(text.contains("IllegalState"))
    }
}
