package com.example.todowallapp.data.model

/** The title of the one Google Tasks list that holds every purchase. */
const val PURCHASES_LIST_TITLE = "Purchases"

/**
 * True when [title] names the Purchases list. Capital letters and spaces around the name do not
 * matter, so "purchases " from Google's own Tasks app still counts.
 */
fun isPurchasesListTitle(title: String?): Boolean =
    title != null && title.trim().equals(PURCHASES_LIST_TITLE, ignoreCase = true)

/** True when this list is the Purchases list (see [isPurchasesListTitle]). */
fun TaskList.isPurchasesList(): Boolean = isPurchasesListTitle(title)

/**
 * The title of the Google Tasks list where the nightly sorting job writes its log, one completed
 * task per night. The app never shows this list: only the phone's nightly sorting screen reads it.
 */
const val LEDGER_LOG_LIST_TITLE = "Ledger log"

/** True when [title] names the log list. Capital letters and spaces around the name do not matter. */
fun isLedgerLogListTitle(title: String?): Boolean =
    title != null && title.trim().equals(LEDGER_LOG_LIST_TITLE, ignoreCase = true)

/** True when this list is the nightly job's log list (see [isLedgerLogListTitle]). */
fun TaskList.isLedgerLogList(): Boolean = isLedgerLogListTitle(title)

/** These lists without the nightly job's log list, which no screen, picker or voice command may use. */
fun List<TaskList>.withoutLedgerLog(): List<TaskList> = filterNot { it.isLedgerLogList() }

/** Whether a purchase has to be bought or is only wanted. A purchase with no mark is a need. */
enum class PurchaseKind { NEED, WISH }

/**
 * What a purchase is bought for. The title is a readable name, shown in Google's own Tasks app and
 * used when the project has since gone missing. The ids are what the app trusts.
 */
sealed class PurchaseLink {
    abstract val listId: String
    abstract val title: String

    /** Bought for a whole project list, such as Car repair. */
    data class ToList(override val listId: String, override val title: String) : PurchaseLink()

    /** Bought for one task, such as Replace front pads. */
    data class ToTask(
        override val listId: String,
        val taskId: String,
        override val title: String
    ) : PurchaseLink()
}

/** Where a purchase stands. Bought is read from Google's completed status, not from a tag. */
enum class PurchaseState { NOT_BOUGHT, ORDERED, BOUGHT }

/**
 * The purchase fields that ride in a task's notes as ||KEY:value|| tags (see [TaskMetadata]).
 * [EMPTY] means the task carries no purchase tags at all.
 *
 * @property link the project list or task this is bought for, if any
 * @property category a broad free-text category such as "Hardware" or "Groceries/Health"
 * @property kind need or wish
 * @property ordered true while it is ordered and waiting to arrive
 * @property quantity how many to buy, when set
 * @property processed true once the nightly job has dealt with the item
 * @property manuallySet true once the user changed the category, link or list by hand, so the
 *   nightly job leaves the item alone
 */
data class PurchaseInfo(
    val link: PurchaseLink? = null,
    val category: String? = null,
    val kind: PurchaseKind = PurchaseKind.NEED,
    val ordered: Boolean = false,
    val quantity: Int? = null,
    val processed: Boolean = false,
    val manuallySet: Boolean = false
) {
    companion object {
        val EMPTY = PurchaseInfo()
    }
}
