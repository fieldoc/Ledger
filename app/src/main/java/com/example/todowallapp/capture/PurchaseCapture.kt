package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.ParsedVoiceTaskItem
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.data.model.PURCHASES_LIST_TITLE
import com.example.todowallapp.data.model.isPurchasesListTitle

/*
 * Purchase capture, in plain code with no Claude call. Words that start with "buy", "pick up" or
 * "order" (after any leading filler) are a purchase: the draft is made at once and goes to the
 * Purchases list, unsorted. It works with no network and no API key. Shared by the wall and the
 * phone. The design is in docs/claude/purchase-list.md.
 */

/**
 * A spoken purchase, as found by [detectPurchase].
 *
 * @property itemName the words after the verb, tidied: "Brake pads"
 * @property quantity a whole number or number word (one to twelve) that began the item, or null
 * @property sentence the whole spoken sentence, tidied. It is the title when the item is saved
 *   as an ordinary task instead.
 * @property enabled true while the draft goes to the Purchases list; switched off, it is saved
 *   as an ordinary task (see [withPurchasesApplied])
 */
data class PurchaseCapture(
    val itemName: String,
    val quantity: Int?,
    val sentence: String,
    val enabled: Boolean = true
)

/** Leading words that may come before the verb, such as "I need to buy ...". */
private val PURCHASE_FILLERS = listOf(
    "don't forget to",
    "remember to",
    "i need to",
    "we need to",
    "i have to",
    "i should",
    "need to",
    "have to",
    "got to",
    "gotta",
    "please"
)

private val PURCHASE_VERBS = listOf("buy", "pick up", "order")

private val NUMBER_WORDS = mapOf(
    "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
    "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12
)

private val EDGE_PUNCTUATION = Regex("^[\\p{Punct}\\s‘’“”]+|[\\p{Punct}\\s‘’“”]+$")
private val WHOLE_NUMBER = Regex("^\\d{1,4}$")

/** Drops punctuation and spaces from both ends. */
private fun String.trimEdges(): String = replace(EDGE_PUNCTUATION, "")

/** Removes [prefix] from the start of the lower-cased [text] when it is a whole word or phrase there. */
private fun wordPrefixLength(text: String, prefix: String): Int? {
    if (!text.startsWith(prefix)) return null
    val next = text.getOrNull(prefix.length)
    return if (next == null || !next.isLetterOrDigit()) prefix.length else null
}

/**
 * Reads the whole transcript and says whether it is a purchase. It is one when, after optional
 * leading filler ("I need to", "please", "don't forget to" and so on), the words start with "buy",
 * "pick up" or "order", in any case and ignoring punctuation at either end. Nothing after the
 * verb is not a purchase. One item per capture: "and" and commas are not split on. Anything else
 * returns null and goes to Claude as before.
 *
 * A whole number or a number word from one to twelve at the start of the item is its quantity
 * ("buy 2 brake pads" is 2 and "Brake pads"). "2x4s" is not a number and stays in the name.
 */
fun detectPurchase(transcript: String): PurchaseCapture? {
    val spoken = transcript.replace('’', '\'').replace('‘', '\'').trimEdges()
    if (spoken.isEmpty()) return null

    var rest = spoken
    // Fillers can stack ("please remember to buy ..."), so strip until none matches.
    var strippedFiller = true
    while (strippedFiller) {
        strippedFiller = false
        val lower = rest.lowercase()
        for (filler in PURCHASE_FILLERS) {
            val length = wordPrefixLength(lower, filler) ?: continue
            rest = rest.substring(length).trimStart { !it.isLetterOrDigit() }
            strippedFiller = true
            break
        }
    }

    val lower = rest.lowercase()
    val verbLength = PURCHASE_VERBS.firstNotNullOfOrNull { wordPrefixLength(lower, it) } ?: return null
    val afterVerb = rest.substring(verbLength).trimEdges()
    if (afterVerb.isEmpty()) return null

    var name = afterVerb
    var quantity: Int? = null
    val tokens = afterVerb.split(Regex("\\s+"), limit = 2)
    if (tokens.size == 2) {
        val first = tokens[0]
        val value = if (WHOLE_NUMBER.matches(first)) first.toInt() else NUMBER_WORDS[first.lowercase()]
        if (value != null && value >= 1) {
            quantity = value
            name = tokens[1].trimEdges()
        }
    }
    if (name.isEmpty()) return null

    val sentence = transcript.trim().trimStart { !it.isLetterOrDigit() }
        .trimEnd { it == '.' || it == ',' || it == ';' || it == ':' || it == '!' || it.isWhitespace() }
        .capitalised()
    return PurchaseCapture(
        itemName = name.capitalised(),
        quantity = quantity,
        sentence = sentence.ifEmpty { spoken.capitalised() }
    )
}

private fun String.capitalised(): String = replaceFirstChar { it.uppercaseChar() }

/**
 * The draft shown straight after a purchase is heard: an add of one task, titled with the item
 * name, with no date. It goes to the Purchases list in [lists] (matched by title), or, when
 * there is none yet, carries [PURCHASES_LIST_TITLE] as `newListName` so the save makes the list
 * once.
 */
fun buildPurchaseDraft(
    purchase: PurchaseCapture,
    lists: List<ExistingListRef>,
    rawTranscript: String
): ParsedVoiceResponse {
    val existing = lists.firstOrNull { isPurchasesListTitle(it.title) }
    val task = ParsedVoiceTaskItem(
        title = purchase.itemName,
        dueDate = null,
        preferredTime = null,
        targetListId = existing?.id,
        newListName = if (existing == null) PURCHASES_LIST_TITLE else null,
        parentTaskId = null,
        confidence = 1f,
        duplicateOf = null,
        purchase = purchase
    )
    return ParsedVoiceResponse(
        intent = VoiceIntent.ADD,
        tasks = listOf(task),
        clarification = null,
        rawTranscript = rawTranscript
    )
}

/**
 * The purchase this draft is offering, or null. Only an add has one, and the draft holds one
 * item, so the first task that carries a purchase is the one.
 */
fun ParsedVoiceResponse.visiblePurchase(): PurchaseCapture? {
    if (intent != VoiceIntent.ADD) return null
    return tasks.firstNotNullOfOrNull { it.purchase }
}

/** The same draft with its purchase switched on or off; unchanged when there is none. */
fun ParsedVoiceResponse.withPurchaseToggled(): ParsedVoiceResponse {
    if (visiblePurchase() == null) return this
    return copy(tasks = tasks.map { task ->
        task.purchase?.let { task.copy(purchase = it.copy(enabled = !it.enabled)) } ?: task
    })
}

/**
 * The title the wall's draft card shows for an item: for a purchase, the item name while it goes
 * to the Purchases list and the full spoken sentence once it is switched off. A title the user
 * typed over is kept as typed.
 */
fun ParsedVoiceTaskItem.purchaseDraftTitle(): String {
    val purchase = purchase ?: return title
    return if (!purchase.enabled && title == purchase.itemName) purchase.sentence else title
}

/**
 * The one rule for where a purchase draft goes, used by the executor and by [draftDestinations]
 * so they cannot disagree. A purchase item is saved as a purchase (item name as the title,
 * purchase tags in its notes, in the Purchases list) only when
 *
 * 1. its switch is on, and
 * 2. no list was picked on the phone sheet ([overrideListId] null), or the list picked is the
 *    Purchases list ([purchasesListId]).
 *
 * Otherwise it is an ordinary task: the full sentence as its title, no purchase tags, and none
 * of the Purchases list choices the draft carried, so it falls to the picked list or the
 * default list.
 */
fun ParsedVoiceResponse.withPurchasesApplied(
    overrideListId: String?,
    purchasesListId: String?
): ParsedVoiceResponse {
    if (intent != VoiceIntent.ADD || tasks.none { it.purchase != null }) return this
    val pickedElsewhere = overrideListId != null && overrideListId != purchasesListId
    return copy(tasks = tasks.map { task ->
        val purchase = task.purchase ?: return@map task
        if (purchase.enabled && !pickedElsewhere) {
            task
        } else {
            task.copy(
                // The full sentence, unless the user typed over the item name.
                title = if (task.title == purchase.itemName) purchase.sentence else task.title,
                targetListId = null,
                newListName = null,
                purchase = null
            )
        }
    })
}

/** "Quantity 2" for a purchase that is going to the Purchases list with a spoken quantity, else null. */
fun ParsedVoiceTaskItem.purchaseQuantityNote(): String? =
    purchase?.takeIf { it.enabled }?.quantity?.let { "Quantity $it" }

/**
 * The draft's tasks with the purchase switch ignored. The wall keys its "reset focus to Confirm"
 * effect on this, so switching the purchase row leaves focus on that row, as the "New list" row
 * does.
 */
fun ParsedVoiceResponse.tasksIgnoringPurchaseSwitch(): List<ParsedVoiceTaskItem> = tasks.map { task ->
    task.purchase?.let { task.copy(purchase = it.copy(enabled = true)) } ?: task
}
