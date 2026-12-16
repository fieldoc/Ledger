package com.example.todowallapp.util

import com.example.todowallapp.BuildConfig
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val BUILD_TIME_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)

/**
 * The line Settings shows so the owner can tell which build a device runs, for example
 * "Build 16 Dec 2026, 09:29 · 3648b1a". The time is when the commit was made, shown in [zone].
 * " · changed" is added when the build was made from files that differ from that commit.
 * [commitTimeEpochSeconds] of 0 or less and a [commit] of "unknown" mean git was not available.
 */
fun formatBuildLabel(
    commit: String,
    commitTimeEpochSeconds: Long,
    dirty: Boolean,
    zone: ZoneId = ZoneId.systemDefault()
): String {
    val parts = mutableListOf<String>()
    if (commitTimeEpochSeconds > 0) {
        parts += Instant.ofEpochSecond(commitTimeEpochSeconds).atZone(zone).format(BUILD_TIME_FORMAT)
    }
    if (commit.isNotBlank() && commit != "unknown") parts += commit
    if (parts.isEmpty()) return "Build unknown"
    if (dirty) parts += "changed"
    return "Build " + parts.joinToString(" · ")
}

/** The label for the running build, from the values the Gradle build recorded. */
fun currentBuildLabel(): String =
    formatBuildLabel(BuildConfig.GIT_COMMIT, BuildConfig.GIT_COMMIT_TIME, BuildConfig.GIT_DIRTY)
