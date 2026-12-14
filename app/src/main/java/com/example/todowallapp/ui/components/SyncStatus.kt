package com.example.todowallapp.ui.components

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Data older than this, in minutes, counts as stale in the dimmed tier. */
internal const val STALE_AFTER_MINUTES = 15

/**
 * How old data may be before the dimmed wall says so. Fifteen minutes, or twice the sync
 * interval when that is longer, so a wall set to sync every 30 minutes is not "stale" all day.
 */
internal fun staleAfterMinutes(syncIntervalMinutes: Int): Int =
    maxOf(STALE_AFTER_MINUTES, syncIntervalMinutes * 2)

private fun ago(minutes: Long): String = when {
    minutes < 1 -> "just now"
    minutes < 60 -> "${minutes}m ago"
    else -> "${minutes / 60}h ago"
}

/**
 * The header's sync line when the wall is awake. [minutesSinceSync] is the age of the last good
 * sync, or null if there has been none. A failed sync is said plainly, with the age of the last
 * good one, instead of the usual "Synced" line.
 */
internal fun syncStatusText(minutesSinceSync: Long?, lastSyncSuccess: Boolean?): String? {
    if (lastSyncSuccess == false) {
        return if (minutesSinceSync == null) {
            "Couldn't sync"
        } else {
            "Sync failed. Last good ${ago(minutesSinceSync)}"
        }
    }
    return minutesSinceSync?.let { mins ->
        when {
            mins < 1 -> "Synced just now"
            mins < 30 -> "Synced ${mins}m ago"
            mins < 60 -> "Stale: last sync ${mins}m ago"
            else -> "Stale: last sync ${mins / 60}h ago"
        }
    }
}

// Same 24-hour "HH:mm" as the clock in the header (ClockHeader.kt), so the two read alike.
private val QuietTimeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val QuietDayTimeFormat = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH)

/**
 * The one muted line the dimmed wall shows when its data may be old, such as "Last updated
 * 06:40". Null when the last sync worked and is recent, or when nothing has loaded yet (the
 * screen says that itself).
 */
internal fun quietStaleLine(
    lastSyncTime: LocalDateTime?,
    lastSyncSuccess: Boolean?,
    now: LocalDateTime,
    staleAfterMinutes: Int
): String? {
    if (lastSyncTime == null) return null
    val stale = lastSyncSuccess == false ||
        ChronoUnit.MINUTES.between(lastSyncTime, now) > staleAfterMinutes
    if (!stale) return null
    val format = if (lastSyncTime.toLocalDate() == now.toLocalDate()) QuietTimeFormat else QuietDayTimeFormat
    val text = lastSyncTime.format(format)
    return "Last updated $text"
}
