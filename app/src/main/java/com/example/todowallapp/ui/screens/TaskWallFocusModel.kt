package com.example.todowallapp.ui.screens

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.sortTasksForDisplay
import com.example.todowallapp.data.model.TaskListWithTasks
import java.time.LocalTime

internal val CONFIRM_KEYS = setOf(Key.Enter, Key.NumPadEnter)
internal val ViewSwitcherFocusShape = RoundedCornerShape(999.dp)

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
        FolderSectionModel(listWithTasks.taskList, buildPendingTaskGroups(pendingTasks, subtaskProgressByParentId), subtaskProgressByParentId, completedTasks.take(5), completedTasks.size)
    }
}

internal fun buildPendingTaskGroups(tasks: List<Task>, subtaskProgressByParentId: Map<String, SubtaskProgress>): List<PendingTaskGroup> {
    val parents = sortTasksForDisplay(tasks.filter { it.parentId == null })
    val childrenByParent = tasks.filter { it.parentId != null }.groupBy { it.parentId }
    val groups = mutableListOf<PendingTaskGroup>()
    val addedTaskIds = mutableSetOf<String>()
    parents.forEach { parent ->
        val children = childrenByParent[parent.id]?.sortedBy { it.position }.orEmpty()
        groups += PendingTaskGroup(parent, children, subtaskProgressByParentId[parent.id] ?: SubtaskProgress(total = children.size, completed = 0))
        addedTaskIds += parent.id
        children.forEach { addedTaskIds += it.id }
    }
    tasks.filter { it.id !in addedTaskIds }.let(::sortTasksForDisplay).forEach { orphan ->
        groups += PendingTaskGroup(orphan, emptyList(), subtaskProgressByParentId[orphan.id] ?: SubtaskProgress())
    }
    return groups
}

internal fun buildFocusOrder(models: List<FolderSectionModel>, expandedFolderId: String?): List<FocusNode> {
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
                model.shownCompletedTasks.forEach { task ->
                    focusOrder += FocusNode(key = taskFocusKey(folderId, task.id), folderId = folderId, type = FocusNodeType.COMPLETED_TASK, task = task)
                }
            }
        }
    }
    return focusOrder
}
