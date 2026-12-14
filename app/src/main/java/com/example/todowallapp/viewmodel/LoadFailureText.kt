package com.example.todowallapp.viewmodel

import com.google.api.client.http.HttpResponseException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * A short, calm reason a load failed, for the wall. Never a class name or a raw message. Looks
 * through the cause chain, because the Google clients wrap network errors.
 */
internal fun plainLoadFailureReason(error: Throwable): String {
    val chain = generateSequence(error) { it.cause }.take(6).toList()
    val http = chain.firstNotNullOfOrNull { it as? HttpResponseException }
    if (http != null) {
        return when {
            http.statusCode == 429 -> "Google asked the wall to slow down."
            http.statusCode in 500..599 -> "Google Tasks isn't answering right now."
            http.statusCode == 403 -> "Google refused the request."
            else -> "Google Tasks sent back an error."
        }
    }
    return when {
        chain.any { it is UnknownHostException || it is ConnectException || it is NoRouteToHostException } ->
            "The wall can't reach the internet."
        chain.any { it is SocketTimeoutException } -> "Google took too long to answer."
        chain.any { it is IOException } -> "The connection dropped."
        else -> "Something went wrong."
    }
}
