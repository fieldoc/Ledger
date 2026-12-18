package com.example.todowallapp.data.repository

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/*
 * Pure helpers for the Google Photos Picker API: reading its JSON, its durations and its times.
 * Nothing here touches the network or Android, so all of it is covered by plain unit tests.
 */

/**
 * One picking session. [pollInterval] and [timeoutIn] are only sent while [mediaItemsSet] is
 * false, so both are null once the owner has finished picking. [pickerUri] stops working once the
 * owner taps Done and may be left out of later replies, so only a new session must have it.
 */
data class PickingSession(
    val id: String,
    val pickerUri: String?,
    val pollInterval: Duration?,
    val timeoutIn: Duration?,
    val expireTime: Instant?,
    val mediaItemsSet: Boolean
)

/** A picked photo. [baseUrl] stops working after about 60 minutes, so it is only for downloading. */
data class PickedPhoto(
    val id: String,
    val baseUrl: String,
    val mimeType: String?,
    val filename: String?,
    val width: Int?,
    val height: Int?
)

/** One page of picked items, already cut down to photos. A null [nextPageToken] is the last page. */
data class PickedPhotosPage(
    val photos: List<PickedPhoto>,
    val nextPageToken: String?
)

/** The size asked of Google for each download: fits inside a 1280 px box and keeps the aspect. */
internal const val PHOTO_SIZE_SUFFIX = "=w1280-h1280"

internal fun photoDownloadUrl(baseUrl: String): String = baseUrl + PHOTO_SIZE_SUFFIX

private val DURATION_PATTERN = Regex("""^(\d+)(?:\.(\d{1,9}))?s$""")

/**
 * Reads a protobuf JSON duration such as "3.5s", "3s" or "0.25s". Returns null for anything else,
 * including a negative or blank value, so the caller falls back to its own default.
 */
internal fun parsePhotosDuration(raw: String?): Duration? {
    val match = DURATION_PATTERN.matchEntire(raw?.trim().orEmpty()) ?: return null
    val seconds = match.groupValues[1].toLongOrNull() ?: return null
    val nanos = match.groupValues[2].padEnd(9, '0').toInt()
    return Duration.ofSeconds(seconds, nanos.toLong())
}

/** Reads an RFC 3339 time, with "Z" or an offset. Returns null when it cannot be read. */
internal fun parsePhotosTime(raw: String?): Instant? {
    if (raw.isNullOrBlank()) return null
    return try {
        OffsetDateTime.parse(raw.trim()).toInstant()
    } catch (e: DateTimeParseException) {
        null
    }
}

/**
 * Reads a PickingSession reply. Throws if the reply is not JSON or lacks an id. The picker link is
 * optional here: a session the owner has finished with may come back without it.
 */
internal fun parsePickingSession(json: String): PickingSession {
    val obj = JsonParser.parseString(json).asJsonObject
    val id = obj.string("id") ?: throw IllegalArgumentException("Picking session has no id")
    val pickerUri = obj.string("pickerUri")?.takeIf { it.isNotBlank() }
    val polling = obj.getAsJsonObjectOrNull("pollingConfig")
    return PickingSession(
        id = id,
        pickerUri = pickerUri,
        pollInterval = parsePhotosDuration(polling?.string("pollInterval")),
        timeoutIn = parsePhotosDuration(polling?.string("timeoutIn")),
        expireTime = parsePhotosTime(obj.string("expireTime")),
        mediaItemsSet = obj.get("mediaItemsSet")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
    )
}

/**
 * Whether a picked item is a photo we can show. Videos are skipped. When Google does not say what
 * an item is, a mime type of image/something is enough.
 */
internal fun isPhotoItem(type: String?, mimeType: String?): Boolean = when (type) {
    "PHOTO" -> true
    "VIDEO" -> false
    else -> mimeType?.startsWith("image/", ignoreCase = true) == true
}

/** Reads one page of picked items and keeps only the photos that have a download link. */
internal fun parseMediaItemsPage(json: String): PickedPhotosPage {
    val obj = JsonParser.parseString(json).asJsonObject
    val items = obj.get("mediaItems")?.takeIf { it.isJsonArray }?.asJsonArray
    val photos = items?.mapNotNull { element ->
        val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val id = item.string("id") ?: return@mapNotNull null
        val file = item.getAsJsonObjectOrNull("mediaFile") ?: return@mapNotNull null
        val baseUrl = file.string("baseUrl") ?: return@mapNotNull null
        val mimeType = file.string("mimeType")
        if (!isPhotoItem(item.string("type"), mimeType)) return@mapNotNull null
        val meta = file.getAsJsonObjectOrNull("mediaFileMetadata")
        PickedPhoto(
            id = id,
            baseUrl = baseUrl,
            mimeType = mimeType,
            filename = file.string("filename"),
            width = meta?.int("width"),
            height = meta?.int("height")
        )
    } ?: emptyList()
    return PickedPhotosPage(photos, obj.string("nextPageToken")?.ifEmpty { null })
}

private fun JsonObject.string(name: String): String? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asString

private fun JsonObject.int(name: String): Int? =
    get(name)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() }

private fun JsonObject.getAsJsonObjectOrNull(name: String): JsonObject? =
    get(name)?.takeIf { it.isJsonObject }?.asJsonObject
