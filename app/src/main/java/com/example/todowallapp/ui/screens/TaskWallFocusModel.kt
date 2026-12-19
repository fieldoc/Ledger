package com.example.todowallapp.ui.screens

import androidx.compose.foundation.layout.size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.isPurchasesList
import com.example.todowallapp.data.model.orderPurchasesForDisplay
import com.example.todowallapp.data.model.sortTasksForDisplay
import com.example.todowallapp.data.model.TaskListWithTasks
import java.time.LocalTime

internal val CONFIRM_KEYS = setOf(Key.Enter, Key.NumPadEnter)

internal data class PendingTaskGroup(
    val parent: Task,
    val children: List<Task>,
    val subtaskProgress: SubtaskProgress = SubtaskProgress()
)

data class SubtaskProgress(
    val total: Int = 0,
    val completed: Int = 0
) {
    val fraction: Float
        get() = if (total == 0) 0f else completed.toFloat() / total.toFloat()

    val hasSubtasks: Boolean
        get() = total > 0
}

internal data class FolderSectionModel(
    val taskList: TaskList,
    val pendingGroups: List<PendingTaskGroup>,
    val subtaskProgressMap: Map<String, SubtaskProgress>,
    val shownCompletedTasks: List<Task>,
    val completedCount: Int
) {
    val pendingCount: Int = pendingGroups.sumOf { group -> 1 + group.children.size }

    /** The first pending task's title, shown faded under a collapsed folder's name (decision 4). */
    val collapsedPreview: String? =
        pendingGroups.firstOrNull()?.parent?.title?.trim()?.takeIf { it.isNotEmpty() }
}

internal enum class FocusNodeType {
    VOICE_BUTTON,
    SEARCH_BUTTON,
    SETTINGS_BUTTON,
    FOLDER_HEADER,
    PENDING_PARENT,
    PENDING_CHILD,
    COMPLETED_HEADER,
    COMPLETED_TASK
}

internal data class FocusNode(
    val key: String,
    val folderId: String,
    val type: FocusNodeType,
    val task: Task? = null
)

internal fun folderHeaderKey(folderId: String): String = "folder-$folderId"
internal fun taskFocusKey(folderId: String, taskId: String): String = "task-$folderId-$taskId"
internal fun completedHeaderKey(folderId: String): String = "completed-$folderId"
internal const val VoiceButtonKey = "voice-button"
internal const val SearchButtonKey = "search-button"
internal const val SettingsButtonKey = "settings-button"

/** Double-click detection window in ms. Tune this after testing on physical encoder hardware. */
internal const val DOUBLE_CLICK_WINDOW_MS = 350L

/**
 * Reads encoder clicks on a focused task as a single click (complete the task, once the window
 * has passed) or a double click (open the context menu). A wrong reading changes the owner's real
 * data, so this is a small explicit state machine with no Compose or clock dependency: callers
 * pass event times, and tests drive it with fake ones.
 *
 * Two pieces of state:
 * - armed: a first click is waiting for the window to pass. A second task click inside the
 *   window turns it into a double click; [onWindowElapsed] turns it into a single click.
 * - guard: the tail of a click that was already used for something else (it woke the wall, ran
 *   an overlay row, closed an overlay, undid, acted on a non-task row, or opened the menu). Any
 *   click inside the window after that is the same gesture and is swallowed, and each swallowed
 *   click extends the guard. This is what stops the second half of a double-click from landing
 *   on the list as a fresh single click.
 */
internal class EncoderClickDetector(private val windowMs: Long = DOUBLE_CLICK_WINDOW_MS) {

    enum class Decision {
        /** First click of a possible pair. Wait for [onWindowElapsed] before acting. */
        ARM,
        /** Second click inside the window: open the context menu. Never complete. */
        DOUBLE,
        /** Tail of an earlier gesture: do nothing. */
        SWALLOW
    }

    private var armedAtMs: Long? = null
    private var guardUntilMs: Long = Long.MIN_VALUE

    /** The time of the waiting first click, or null when nothing is armed. */
    val armedClickAtMs: Long? get() = armedAtMs

    fun isGuarded(nowMs: Long): Boolean = nowMs < guardUntilMs

    /** A click while a task has focus and no overlay owns the encoder. */
    fun onTaskClick(nowMs: Long): Decision {
        if (isGuarded(nowMs)) {
            armedAtMs = null
            guardUntilMs = nowMs + windowMs
            return Decision.SWALLOW
        }
        val first = armedAtMs
        return if (first != null && nowMs - first < windowMs) {
            armedAtMs = null
            guardUntilMs = nowMs + windowMs
            Decision.DOUBLE
        } else {
            armedAtMs = nowMs
            Decision.ARM
        }
    }

    /**
     * A click that something other than the task list used. Cancels any armed click and starts
     * the guard. Returns true when the click was itself the tail of an earlier gesture, so the
     * caller should ignore it rather than act.
     */
    fun onClickConsumed(nowMs: Long): Boolean {
        val wasGuarded = isGuarded(nowMs)
        armedAtMs = null
        guardUntilMs = nowMs + windowMs
        return wasGuarded
    }

    /**
     * The deferred single click for the click armed at [clickAtMs] is due. True exactly once, and
     * only if that click is still the armed one (a second click, a turn, a wake or an overlay
     * click since then cancels it).
     */
    fun onWindowElapsed(clickAtMs: Long): Boolean {
        if (armedAtMs != clickAtMs) return false
        armedAtMs = null
        return true
    }

    /** A turn of the encoder: a new gesture, so a waiting first click is dropped, not completed. */
    fun cancelArmed() {
        armedAtMs = null
    }
}

/**
 * The task a delayed single click should complete, or null when it should do nothing.
 *
 * The click is read 350 ms after it arrives, and a sync can land in between. So it acts on the
 * task that had focus at the moment of the click ([clickedKey]), and only if that task is still
 * the focused one and still in the latest focus order. If a sync removed it (focus has moved
 * on), the click does nothing rather than completing whichever task took its place.
 */
internal fun taskForDeferredClick(
    clickedKey: String,
    selectedKey: String?,
    latestOrder: List<FocusNode>
): Task? {
    if (selectedKey != clickedKey) return null
    return latestOrder.firstOrNull { it.key == clickedKey }?.task
}

/** True for the two keys a counter-clockwise turn of the encoder arrives as. */
internal fun isCounterClockwiseKey(key: Key): Boolean = key == Key.DirectionUp || key == Key.DirectionLeft

/** The four keys a turn of the encoder arrives as. */
internal val ROTATION_KEYS = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)

internal fun taskUndoStopId(serial: Long): String = "task-undo-$serial"
internal fun planUndoStopId(serial: Long): String = "plan-undo-$serial"

/**
 * The undo toast as a focus stop of its own (decision R1). A click while a task has focus always
 * acts on that task; Undo is never taken from a click aimed at something else.
 *
 * While a toast is showing it sits one counter-clockwise detent before whatever had focus when it
 * appeared (the anchor). Turning counter-clockwise from the anchor puts the focus glow on the
 * toast and a click there undoes. Turning clockwise from the toast goes back to the anchor. When
 * the toast times out, or is replaced, focus is back on the anchor. With both a plan toast and a
 * task toast showing, the stops run plan, task, then the anchor (the order they stack on screen).
 *
 * [anchor] is learned at the first turn after a toast appears, which is after the screen has
 * moved focus on by itself, so after a completion the anchor is the next open task. No clock and
 * no Compose: callers pass the ids of the toasts showing ([taskUndoStopId], [planUndoStopId]),
 * top of the stack first, and a key naming what has focus.
 */
internal data class UndoFocus(
    val anchor: String? = null,
    val focused: String? = null,
    val seen: List<String> = emptyList()
) {
    /** The toast that holds focus among those showing, or null (focus is on the anchor's side). */
    fun focusedAmong(toasts: List<String>): String? = focused?.takeIf { it in toasts }
}

internal enum class UndoTurn {
    /**
     * Not ours: the turn moves focus as it always does. This includes counter-clockwise on the top
     * toast, which releases it (focus returns to the anchor) and lets the turn move one item up.
     */
    NOT_HANDLED,
    /** Focus moved onto a toast (or up from one toast to the one above). */
    TO_TOAST,
    /** Clockwise from the last toast: focus is back where it was. */
    BACK_TO_ANCHOR
}

internal data class UndoTurnResult(val state: UndoFocus, val turn: UndoTurn)

/**
 * A turn of the encoder. [focusKey] names what has focus now (the view switcher, a header button,
 * a task, a calendar date), so the toast stop is only reachable from the anchor.
 */
internal fun undoFocusTurn(
    state: UndoFocus,
    toasts: List<String>,
    focusKey: String,
    counterClockwise: Boolean
): UndoTurnResult {
    val focused = state.focusedAmong(toasts)
    // A toast that was not showing at the last turn is new, so the anchor is learned afresh.
    val anchor = if (toasts.isEmpty() || (focused == null && toasts.any { it !in state.seen })) null else state.anchor
    val base = UndoFocus(anchor = anchor, focused = focused, seen = toasts)
    if (toasts.isEmpty()) return UndoTurnResult(base, UndoTurn.NOT_HANDLED)

    if (focused != null) {
        val at = toasts.indexOf(focused)
        return if (counterClockwise) {
            if (at > 0) UndoTurnResult(base.copy(focused = toasts[at - 1]), UndoTurn.TO_TOAST)
            else UndoTurnResult(base.copy(focused = null), UndoTurn.NOT_HANDLED)
        } else {
            if (at < toasts.lastIndex) UndoTurnResult(base.copy(focused = toasts[at + 1]), UndoTurn.TO_TOAST)
            else UndoTurnResult(base.copy(focused = null), UndoTurn.BACK_TO_ANCHOR)
        }
    }

    val here = anchor ?: focusKey
    val learned = base.copy(anchor = here)
    return if (counterClockwise && focusKey == here) {
        UndoTurnResult(learned.copy(focused = toasts.last()), UndoTurn.TO_TOAST)
    } else {
        UndoTurnResult(learned, UndoTurn.NOT_HANDLED)
    }
}

/** The toast a click should undo: the one with focus, or null when a click acts on whatever else has focus. */
internal fun undoFocusClick(state: UndoFocus, toasts: List<String>): String? = state.focusedAmong(toasts)

/**
 * Lets one click through and swallows a second press that follows within [windowMs]. For
 * one-shot saving or destructive rows that are not task clicks (the schedule sheet's Confirm,
 * Settings' sign out), where a double press must not run the action twice. Each swallowed press
 * extends the window, so the tail of a fast burst is all dropped. No Compose, no clock: callers
 * pass the time.
 */
internal class OneShotClickGuard(private val windowMs: Long = DOUBLE_CLICK_WINDOW_MS) {
    private var lastPressMs: Long = Long.MIN_VALUE

    /** True when this press should act; false when it is the second half of a double press. */
    fun accept(nowMs: Long): Boolean {
        val tooSoon = lastPressMs != Long.MIN_VALUE && nowMs - lastPressMs < windowMs
        lastPressMs = nowMs
        return !tooSoon
    }
}

/** [currentHour] is a parameter so tests can pin the clock; production callers use the default. */
internal fun isInSleepSchedule(startHour: Int, endHour: Int, currentHour: Int = LocalTime.now().hour): Boolean {
    return if (startHour > endHour) {
        currentHour >= startHour || currentHour < endHour
    } else {
        currentHour in startHour until endHour
    }
}

internal fun buildFolderSectionModels(taskLists: List<TaskListWithTasks>): List<FolderSectionModel> {
    return taskLists.map { listWithTasks ->
        val pendingTasks = listWithTasks.tasks.filter { !it.isCompleted }
        val subtaskProgressByParentId = listWithTasks.tasks.filter { it.parentId != null }.groupBy { it.parentId!! }.mapValues { (_, subtasks) ->
            SubtaskProgress(total = subtasks.size, completed = subtasks.count { it.isCompleted })
        }
        val completedTasks = listWithTasks.tasks.filter { it.isCompleted }.sortedByDescending { it.completedAt }
        FolderSectionModel(listWithTasks.taskList, buildPendingTaskGroups(pendingTasks, subtaskProgressByParentId, isPurchasesList = listWithTasks.taskList.isPurchasesList()), subtaskProgressByParentId, completedTasks.take(5), completedTasks.size)
    }
}

/**
 * Groups open tasks under their parents. [isPurchasesList] keeps the Purchases order (needs, then
 * wishes, ordered after not ordered) instead of the normal task order.
 */
internal fun buildPendingTaskGroups(
    tasks: List<Task>,
    subtaskProgressByParentId: Map<String, SubtaskProgress>,
    isPurchasesList: Boolean = false
): List<PendingTaskGroup> {
    fun order(list: List<Task>): List<Task> =
        if (isPurchasesList) orderPurchasesForDisplay(list) else sortTasksForDisplay(list)
    val parents = order(tasks.filter { it.parentId == null })
    val childrenByParent = tasks.filter { it.parentId != null }.groupBy { it.parentId }
    val groups = mutableListOf<PendingTaskGroup>()
    val addedTaskIds = mutableSetOf<String>()
    parents.forEach { parent ->
        val children = childrenByParent[parent.id]?.sortedBy { it.position }.orEmpty()
        groups += PendingTaskGroup(parent, children, subtaskProgressByParentId[parent.id] ?: SubtaskProgress(total = children.size, completed = 0))
        addedTaskIds += parent.id
        children.forEach { addedTaskIds += it.id }
    }
    order(tasks.filter { it.id !in addedTaskIds }).forEach { orphan ->
        groups += PendingTaskGroup(orphan, emptyList(), subtaskProgressByParentId[orphan.id] ?: SubtaskProgress())
    }
    return groups
}

/**
 * Where encoder focus goes when the focused open task has just been completed, or null when it
 * has not been ([selectedKey] still names an open task, or is not a task in [previous]).
 *
 * A completed task moves to the Completed section, and focus used to ride down with it, nine
 * detents away from the open list. Instead focus stays where it was in the open list: on the
 * task that took its place, or the one above it when it was last, or the folder header when
 * nothing open is left. [previous] and [current] are the focus orders before and after.
 *
 * While the Completed row is folded the task has no stop of its own afterwards, so it simply
 * vanishes from [current]. That counts as a completion only while that folder is still showing
 * its Completed row, so a task that vanished because its folder closed does not move focus.
 */
internal fun focusKeyAfterCompletion(
    previous: List<FocusNode>,
    current: List<FocusNode>,
    selectedKey: String
): String? {
    val before = previous.firstOrNull { it.key == selectedKey } ?: return null
    if (before.type != FocusNodeType.PENDING_PARENT && before.type != FocusNodeType.PENDING_CHILD) return null
    val after = current.firstOrNull { it.key == selectedKey }
    if (after != null) {
        if (after.type != FocusNodeType.COMPLETED_TASK) return null
    } else {
        val completedHeader = completedHeaderKey(before.folderId)
        if (current.none { it.key == completedHeader }) return null
    }

    val stillOpen = current
        .filter { it.type == FocusNodeType.PENDING_PARENT || it.type == FocusNodeType.PENDING_CHILD }
        .map { it.key }
        .toSet()
    val openBefore = previous.filter {
        it.folderId == before.folderId &&
            (it.type == FocusNodeType.PENDING_PARENT || it.type == FocusNodeType.PENDING_CHILD)
    }
    val at = openBefore.indexOfFirst { it.key == selectedKey }
    val next = openBefore.drop(at + 1).firstOrNull { it.key in stillOpen }
    val above = openBefore.take(at).lastOrNull { it.key in stillOpen }
    return (next ?: above)?.key ?: folderHeaderKey(before.folderId)
}

/**
 * The encoder's stops, in order. An open folder with completed tasks always has one Completed
 * row after its open tasks. Its completed tasks are stops of their own only while that folder is
 * [completedOpenFolderId] (the user clicked the Completed row open).
 */
internal fun buildFocusOrder(
    models: List<FolderSectionModel>,
    expandedFolderId: String?,
    completedOpenFolderId: String? = null
): List<FocusNode> {
    val focusOrder = mutableListOf<FocusNode>()
    focusOrder += FocusNode(key = VoiceButtonKey, folderId = "", type = FocusNodeType.VOICE_BUTTON)
    focusOrder += FocusNode(key = SearchButtonKey, folderId = "", type = FocusNodeType.SEARCH_BUTTON)
    focusOrder += FocusNode(key = SettingsButtonKey, folderId = "", type = FocusNodeType.SETTINGS_BUTTON)
    models.forEach { model ->
        val folderId = model.taskList.id
        focusOrder += FocusNode(key = folderHeaderKey(folderId), folderId = folderId, type = FocusNodeType.FOLDER_HEADER)
        if (folderId == expandedFolderId) {
            model.pendingGroups.forEach { group ->
                focusOrder += FocusNode(key = taskFocusKey(folderId, group.parent.id), folderId = folderId, type = FocusNodeType.PENDING_PARENT, task = group.parent)
                group.children.forEach { child ->
                    focusOrder += FocusNode(key = taskFocusKey(folderId, child.id), folderId = folderId, type = FocusNodeType.PENDING_CHILD, task = child)
                }
            }
            if (model.shownCompletedTasks.isNotEmpty()) {
                focusOrder += FocusNode(key = completedHeaderKey(folderId), folderId = folderId, type = FocusNodeType.COMPLETED_HEADER)
                if (folderId == completedOpenFolderId) {
                    model.shownCompletedTasks.forEach { task ->
                        focusOrder += FocusNode(key = taskFocusKey(folderId, task.id), folderId = folderId, type = FocusNodeType.COMPLETED_TASK, task = task)
                    }
                }
            }
        }
    }
    return focusOrder
}
