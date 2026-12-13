package com.example.todowallapp.voice

/**
 * Builds one transcript out of everything a listening session hears.
 *
 * Google's recognizer (Samsung S741W, December 2026) keeps one recognition session open
 * across pauses and cuts the speech into segments itself. Each finished segment arrives as
 * a partial result holding only that segment, and the next partial starts again from the
 * first word of the next one. Treating every partial as a replacement for the last kept
 * only the final segment: ten spoken tasks reached Claude as one fragment.
 *
 * So a partial is either a revision of the segment being spoken or the start of a new one.
 * The recognizer's own signals decide where it gives them ([onSpeechStart], the
 * `segmentFinal` flag); where it does not, [isNewSegment] judges from the words. When in
 * doubt the words are kept: a repeated phrase costs Claude nothing, a dropped one is a
 * lost task.
 *
 * Pure Kotlin, no Android types, so it can be unit tested.
 */
internal class TranscriptAccumulator {
    /** Text from recognizer sessions that have already ended. */
    private val earlier = StringBuilder()

    /** Finished segments of the recognizer session that is running now. */
    private val segments = mutableListOf<String>()

    /** The segment being spoken: heard, but not yet confirmed. */
    private var current: String? = null

    fun clear() {
        earlier.clear()
        segments.clear()
        current = null
    }

    /** The recognizer heard speech begin. Whatever came before is a finished segment. */
    fun onSpeechStart() {
        commitCurrent()
    }

    /**
     * A partial result. [segmentFinal] is true when the recognizer marked it as the last
     * word on its segment.
     */
    fun onPartial(text: String, segmentFinal: Boolean = false) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val previous = current
        val lastSegment = segments.lastOrNull()
        when {
            previous != null -> {
                if (isNewSegment(previous, trimmed)) commitCurrent()
                current = trimmed
            }
            // A late, fuller copy of the segment that was just closed replaces it.
            lastSegment != null && words(trimmed).startsWith(words(lastSegment)) -> {
                segments.removeAt(segments.lastIndex)
                current = trimmed
            }
            else -> current = trimmed
        }
        if (segmentFinal) commitCurrent()
    }

    /**
     * The recognizer session ended with its final result ([text] is null when it sent an
     * empty one). Engines differ on what the final holds: the whole session, or only its
     * last segment.
     */
    fun onFinal(text: String?) {
        val trimmed = text?.trim().orEmpty()
        val previous = current
        if (trimmed.isNotEmpty()) {
            val finalWords = words(trimmed)
            val segmentWords = segments.flatMap { words(it) }
            val heardWords = segmentWords + previous?.let { words(it) }.orEmpty()
            when {
                // The final is the whole session: it replaces the pieces.
                segmentWords.isNotEmpty() && finalWords.startsWith(segmentWords) -> {
                    segments.clear()
                    current = trimmed
                }
                // The final repeats words that are already kept. Where it is the segment
                // being spoken, its wording (capitals, punctuation) is the better one.
                heardWords.endsWith(finalWords) ->
                    if (previous != null && words(previous) == finalWords) current = trimmed
                previous != null && isNewSegment(previous, trimmed) -> {
                    commitCurrent()
                    current = trimmed
                }
                // The final is the confirmed wording of the segment being spoken.
                else -> current = trimmed
            }
        }
        endRecognizerSession()
    }

    /**
     * The recognizer session ended without a final result (an error, a timeout, a stop that
     * never answered). The unconfirmed words are all there is, so they are kept.
     */
    fun endRecognizerSession() {
        commitCurrent()
        for (segment in segments) {
            if (earlier.isNotEmpty()) earlier.append(' ')
            earlier.append(segment)
        }
        segments.clear()
    }

    /** Everything heard so far, confirmed or not. */
    fun heardSoFar(): String =
        (listOf(earlier.toString()) + segments + listOfNotNull(current))
            .filter { it.isNotBlank() }
            .joinToString(" ")

    /** Ends the listening session: returns the whole transcript and empties the buffer. */
    fun finish(): String {
        endRecognizerSession()
        val result = earlier.toString().trim()
        clear()
        return result
    }

    private fun commitCurrent() {
        val text = current
        current = null
        if (!text.isNullOrBlank()) segments.add(text)
    }

    internal companion object {
        /** Lower-case words with punctuation removed, for comparing two hearings. */
        fun words(text: String): List<String> =
            text.lowercase()
                .split(Regex("\\s+"))
                .map { word -> word.filter { it.isLetterOrDigit() } }
                .filter { it.isNotEmpty() }

        /**
         * True when [next] starts a new segment and is not a revision of [previous].
         *
         * A revision keeps most of its words and grows or changes a little. A new segment
         * either drops to a fraction of the length (it starts again from one or two words)
         * or shares almost no words with what came before.
         */
        fun isNewSegment(previous: String, next: String): Boolean {
            val before = words(previous)
            val after = words(next)
            if (before.isEmpty() || after.isEmpty()) return false
            if (before.size >= 3 && after.size <= before.size / 2) return true
            val shared = after.count { it in before }
            return shared * 2 < minOf(before.size, after.size)
        }

        private fun List<String>.startsWith(prefix: List<String>): Boolean =
            prefix.isNotEmpty() && size >= prefix.size && subList(0, prefix.size) == prefix

        private fun List<String>.endsWith(suffix: List<String>): Boolean =
            suffix.isNotEmpty() && size >= suffix.size && subList(size - suffix.size, size) == suffix
    }
}
