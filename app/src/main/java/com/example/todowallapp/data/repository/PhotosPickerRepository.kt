package com.example.todowallapp.data.repository

import android.util.Log
import com.example.todowallapp.auth.AuthManager
import com.example.todowallapp.auth.PhotosAccessException
import com.example.todowallapp.capture.repository.runBlockingCancellable
import com.example.todowallapp.util.suspendRunCatching
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Why a Google Photos Picker call failed, in words the wall screen can show as they are.
 * Every failed [Result] from [PhotosPickerRepository] carries one of these.
 */
sealed class PhotosPickerError(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** Google says the signed-in account has no Google Photos library. */
    class NoPhotosAccount : PhotosPickerError(
        "This Google account doesn't have Google Photos set up. " +
            "Open Google Photos on your phone once, then try again."
    )

    /** Not signed in, or the Photos permission was never granted (or was taken back). */
    class PermissionMissing : PhotosPickerError(
        "Ledger doesn't have permission to see the photos you pick. Allow it, then try again."
    )

    /** The Photos Picker API is switched off for this app's project in Google Cloud. */
    class ApiNotEnabled : PhotosPickerError(
        "The Google Photos Picker API isn't turned on for this app in Google Cloud. " +
            "Turn it on in the Google Cloud Console, then try again."
    )

    class Network(cause: Throwable? = null) : PhotosPickerError(
        "Couldn't reach Google Photos. Check the Wi-Fi connection, then try again.",
        cause
    )

    class Other(message: String, cause: Throwable? = null) : PhotosPickerError(message, cause)
}

/** A non-2xx reply from Google. Internal: [toPhotosError] turns it into a [PhotosPickerError]. */
internal class PhotosHttpFailure(val code: Int, val body: String) : Exception("HTTP $code")

/**
 * Turns an HTTP failure into a [PhotosPickerError]. [whileCreatingSession] matters because Google
 * uses the same FAILED_PRECONDITION status for two different things: no Photos account when
 * making a session, and "picking isn't finished yet" when listing items.
 */
internal fun mapPhotosHttpError(code: Int, body: String, whileCreatingSession: Boolean): PhotosPickerError {
    val error = runCatching {
        JsonParser.parseString(body).asJsonObject.getAsJsonObject("error")
    }.getOrNull()
    val status = error?.get("status")?.takeIf { it.isJsonPrimitive }?.asString
    val message = error?.get("message")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

    val apiSwitchedOff = body.contains("SERVICE_DISABLED") ||
        message.contains("has not been used in project", ignoreCase = true) ||
        message.contains("API has not been enabled", ignoreCase = true)

    return when {
        code == 401 -> PhotosPickerError.PermissionMissing()
        code == 403 && apiSwitchedOff -> PhotosPickerError.ApiNotEnabled()
        code == 403 -> PhotosPickerError.PermissionMissing()
        status == "FAILED_PRECONDITION" && whileCreatingSession -> PhotosPickerError.NoPhotosAccount()
        status == "FAILED_PRECONDITION" -> PhotosPickerError.Other(
            "Google Photos says the picking isn't finished yet. Finish picking on your phone, then try again."
        )
        code == 429 || status == "RESOURCE_EXHAUSTED" -> PhotosPickerError.Other(
            "Google Photos has too many picking links open for this account. Wait a few minutes, then try again."
        )
        code == 404 -> PhotosPickerError.Other(
            "That picking link has expired. Start again to get a new code."
        )
        code >= 500 -> PhotosPickerError.Other(
            "Google Photos had a problem on its side ($code). Try again in a moment."
        )
        else -> PhotosPickerError.Other("Google Photos turned the request down ($code).")
    }
}

/** Maps anything a Photos call can throw to the error the screen shows. */
internal fun Throwable.toPhotosError(whileCreatingSession: Boolean = false): PhotosPickerError {
    // One line per failure, so a failed pick on the wall can be read back over adb. The HTTP body
    // is Google's error JSON and never holds the token; it is cut short in case it is large.
    when (this) {
        is PhotosPickerError -> Unit
        is PhotosHttpFailure -> Log.w(PHOTOS_LOG_TAG, "Photos call failed: HTTP $code ${body.take(500)}")
        else -> Log.w(PHOTOS_LOG_TAG, "Photos call failed: ${javaClass.name}: $message", this)
    }
    return when (this) {
        is PhotosPickerError -> this
        is PhotosHttpFailure -> mapPhotosHttpError(code, body, whileCreatingSession)
        is PhotosAccessException -> PhotosPickerError.PermissionMissing()
        is IOException -> PhotosPickerError.Network(this)
        else -> PhotosPickerError.Other("Something went wrong talking to Google Photos.", this)
    }
}

/** Logcat tag for failed Google Photos calls and picking runs. */
internal const val PHOTOS_LOG_TAG = "WallPhotos"

/**
 * Where a redirect with this `Location` header leads, or null when it should not be followed:
 * no header, a link that does not parse, or anything that is not https.
 */
internal fun resolveRedirect(current: URL, location: String?): URL? {
    if (location.isNullOrBlank()) return null
    val target = runCatching { URL(current, location) }.getOrNull() ?: return null
    return target.takeIf { it.protocol.equals("https", ignoreCase = true) }
}

/** The bearer token may go to [next] only when it is https and on the same host and port as [from]. */
internal fun sendsTokenTo(from: URL, next: URL): Boolean =
    next.protocol.equals("https", ignoreCase = true) &&
        from.host.equals(next.host, ignoreCase = true) &&
        effectivePort(from) == effectivePort(next)

private fun effectivePort(url: URL): Int = if (url.port != -1) url.port else url.defaultPort

/**
 * Gets a token, runs [block] with it, and if Google answers 401 throws that token away, gets a
 * new one and runs [block] once more. Any other failure, or a second 401, is thrown as it is.
 */
internal suspend fun <T> withPhotosToken(
    getToken: suspend () -> Result<String>,
    invalidate: suspend (String) -> Unit,
    block: suspend (token: String) -> T
): T {
    val first = getToken().getOrThrow()
    return try {
        block(first)
    } catch (e: PhotosHttpFailure) {
        if (e.code != 401) throw e
        invalidate(first)
        block(getToken().getOrThrow())
    }
}

/**
 * The Google Photos Picker calls the wall needs. Every function returns a [Result] whose failure
 * is a [PhotosPickerError], and none of them blocks the caller's thread.
 */
interface PhotosPickerRepository {

    /** Opens a picking session. Show [PickingSession.pickerUri] to the owner as a QR code. */
    suspend fun createSession(): Result<PickingSession>

    /** Reads the session again. [PickingSession.mediaItemsSet] turns true once the owner is done. */
    suspend fun getSession(id: String): Result<PickingSession>

    /** Every photo the owner picked, across all pages. Videos are left out. */
    suspend fun listMediaItems(sessionId: String): Result<List<PickedPhoto>>

    /** Downloads one photo at screen size into [dest]. A failed download leaves no file behind. */
    suspend fun downloadPhoto(baseUrl: String, dest: File): Result<Unit>

    /** Closes the session. Call it when finished with the picked items. */
    suspend fun deleteSession(id: String): Result<Unit>
}

/**
 * [PhotosPickerRepository] over plain `HttpURLConnection`, like the Claude client. Every call
 * carries the owner's access token in the Authorization header and nowhere else; the token is
 * never logged. A 401 drops the token and tries once more with a fresh one.
 */
class HttpPhotosPickerRepository(
    private val authManager: AuthManager
) : PhotosPickerRepository {

    override suspend fun createSession(): Result<PickingSession> =
        call(whileCreatingSession = true) { token ->
            parsePickingSession(requestText("POST", "$BASE_URL/sessions", token, CREATE_SESSION_BODY)).also {
                // A new session is no use without the link the owner scans.
                requireNotNull(it.pickerUri) { "New picking session has no pickerUri" }
            }
        }

    override suspend fun getSession(id: String): Result<PickingSession> = call { token ->
        parsePickingSession(requestText("GET", "$BASE_URL/sessions/${id.urlEncoded()}", token))
    }

    override suspend fun listMediaItems(sessionId: String): Result<List<PickedPhoto>> = call { token ->
        val photos = mutableListOf<PickedPhoto>()
        var pageToken: String? = null
        var pages = 0
        do {
            val url = buildString {
                append("$BASE_URL/mediaItems?sessionId=${sessionId.urlEncoded()}&pageSize=$PAGE_SIZE")
                pageToken?.let { append("&pageToken=${it.urlEncoded()}") }
            }
            val page = parseMediaItemsPage(requestText("GET", url, token))
            photos += page.photos
            pageToken = page.nextPageToken
            pages++
        } while (pageToken != null && pages < MAX_PAGES)
        photos
    }

    override suspend fun downloadPhoto(baseUrl: String, dest: File): Result<Unit> = call { token ->
        require(baseUrl.startsWith("https://")) { "Photo link is not https" }
        download(photoDownloadUrl(baseUrl), token, dest)
    }

    override suspend fun deleteSession(id: String): Result<Unit> = call { token ->
        requestText("DELETE", "$BASE_URL/sessions/${id.urlEncoded()}", token)
    }.map { }

    private suspend fun <T> call(
        whileCreatingSession: Boolean = false,
        block: suspend (token: String) -> T
    ): Result<T> {
        val result = suspendRunCatching {
            withPhotosToken(
                getToken = authManager::getPhotosAccessToken,
                invalidate = authManager::invalidatePhotosToken,
                block = block
            )
        }
        return result.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(it.toPhotosError(whileCreatingSession)) }
        )
    }

    private suspend fun requestText(method: String, url: String, token: String, body: String? = null): String {
        val payload = body?.toByteArray(Charsets.UTF_8)
        val connection = openConnection(method, url, token, API_READ_TIMEOUT_MS).apply {
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            if (payload != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setFixedLengthStreamingMode(payload.size)
            }
        }
        return runBlockingCancellable(onCancel = { connection.disconnect() }) {
            try {
                if (payload != null) connection.outputStream.use { it.write(payload) }
                val code = connection.responseCode
                if (code in 200..299) {
                    connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } else {
                    val errorText = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    throw PhotosHttpFailure(code, errorText.orEmpty())
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    /**
     * Saves the download to a .part file next to [dest] and renames it once it is complete.
     * Redirects are followed by hand, a few at most: the bearer token goes only to the host the
     * link started at, over https, and is dropped for good once a redirect leaves that host.
     */
    private suspend fun download(url: String, token: String, dest: File) {
        val partial = File(dest.parentFile, dest.name + ".part")
        var connection: HttpURLConnection? = null
        try {
            runBlockingCancellable(onCancel = { connection?.disconnect() }) {
                var target = URL(url)
                var sendToken = true
                var redirects = 0
                while (true) {
                    val open = openConnection("GET", target.toString(), token.takeIf { sendToken }, DOWNLOAD_READ_TIMEOUT_MS)
                    open.instanceFollowRedirects = false
                    connection = open
                    try {
                        val code = open.responseCode
                        if (code in REDIRECT_CODES) {
                            val next = resolveRedirect(target, open.getHeaderField("Location"))
                                ?: throw IOException("The photo link redirected somewhere that isn't safe to follow")
                            if (++redirects > MAX_REDIRECTS) throw IOException("The photo link redirected too many times")
                            sendToken = sendToken && sendsTokenTo(target, next)
                            target = next
                            continue
                        }
                        if (code !in 200..299) {
                            val errorText = open.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                            throw PhotosHttpFailure(code, errorText.orEmpty())
                        }
                        open.inputStream.use { input ->
                            partial.outputStream().use { output -> input.copyTo(output) }
                        }
                        break
                    } finally {
                        open.disconnect()
                    }
                }
            }
            if (partial.length() == 0L) throw IOException("Downloaded photo was empty")
            if (dest.exists()) dest.delete()
            if (!partial.renameTo(dest)) throw IOException("Could not save the downloaded photo")
        } finally {
            if (partial.exists()) partial.delete()
        }
    }

    private fun openConnection(method: String, url: String, token: String?, readTimeoutMs: Int): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = readTimeoutMs
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
        }

    private fun String.urlEncoded(): String = URLEncoder.encode(this, "UTF-8")

    private companion object {
        const val BASE_URL = "https://photospicker.googleapis.com/v1"

        /** Asks for up to 500 photos (the API allows 2000); int64 values travel as strings. */
        const val CREATE_SESSION_BODY = """{"pickingConfig":{"maxItemCount":"500"}}"""
        const val PAGE_SIZE = 100

        /** The API caps a session at 2000 items, which is 20 pages; the cap only stops a runaway loop. */
        const val MAX_PAGES = 50
        const val CONNECT_TIMEOUT_MS = 15_000
        const val API_READ_TIMEOUT_MS = 20_000
        const val DOWNLOAD_READ_TIMEOUT_MS = 40_000
        const val MAX_REDIRECTS = 3
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
