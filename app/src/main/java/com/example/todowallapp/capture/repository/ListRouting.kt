package com.example.todowallapp.capture.repository

import com.example.todowallapp.capture.model.ListTarget
import com.example.todowallapp.capture.model.ParsedCapture
import com.example.todowallapp.capture.model.ParsedListDraft

private val NON_ALPHANUMERIC = Regex("[^a-z0-9\\s]")
private val WHITESPACE_RUN = Regex("\\s+")

/**
 * Lowercases, turns punctuation into spaces and collapses whitespace, so list names and
 * task titles from Claude compare equal despite case and punctuation differences.
 * Shared by [ListRoutingResolver] and [ClaudeJsonParser].
 */
internal fun normalizeForMatching(raw: String): String = raw
    .lowercase()
    .replace(NON_ALPHANUMERIC, " ")
    .replace(WHITESPACE_RUN, " ")
    .trim()

data class ExistingListRef(
    val id: String,
    val title: String
)

/**
 * Maps the list names Claude proposed onto the user's real Google Tasks lists:
 * by id first, then exact normalized name, then a fuzzy prefix/contains match,
 * and otherwise as a new list.
 */
class ListRoutingResolver {

    fun resolve(parsedCapture: ParsedCapture, existingLists: List<ExistingListRef>): ParsedCapture {
        val mappedLists = parsedCapture.lists.map { listDraft ->
            resolveListDraft(listDraft, existingLists)
        }
        return parsedCapture.copy(lists = mappedLists)
    }

    private fun resolveListDraft(
        listDraft: ParsedListDraft,
        existingLists: List<ExistingListRef>
    ): ParsedListDraft {
        if (listDraft.target != ListTarget.EXISTING) {
            return listDraft
        }

        val directMatch = listDraft.existingListId
            ?.let { expectedId -> existingLists.firstOrNull { it.id == expectedId } }
        if (directMatch != null) {
            return listDraft.copy(existingListId = directMatch.id, name = directMatch.title)
        }

        val normalizedName = normalizeName(listDraft.name)
        if (normalizedName.isEmpty()) {
            return listDraft.copy(target = ListTarget.NEW_LIST, existingListId = null)
        }

        val match = findExistingList(listDraft.name, existingLists)
        return if (match != null) {
            listDraft.copy(
                target = ListTarget.EXISTING,
                existingListId = match.id,
                name = match.title
            )
        } else {
            listDraft.copy(target = ListTarget.NEW_LIST, existingListId = null)
        }
    }

    /**
     * The existing list a spoken or proposed list name means: an equal normalized name first,
     * then the first list whose normalized name starts with, contains, or is contained in it.
     * Null when nothing matches or the name is blank.
     */
    fun findExistingList(name: String, existingLists: List<ExistingListRef>): ExistingListRef? {
        val normalizedName = normalizeName(name)
        if (normalizedName.isEmpty()) return null

        existingLists.firstOrNull { normalizeName(it.title) == normalizedName }?.let { return it }

        return existingLists.firstOrNull { existing ->
            val normalizedExisting = normalizeName(existing.title)
            normalizedExisting.startsWith(normalizedName) ||
                normalizedName.startsWith(normalizedExisting) ||
                normalizedExisting.contains(normalizedName) ||
                normalizedName.contains(normalizedExisting)
        }
    }

    fun normalizeName(rawName: String): String = normalizeForMatching(rawName)
}
