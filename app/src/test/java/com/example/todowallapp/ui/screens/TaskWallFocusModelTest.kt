package com.example.todowallapp.ui.screens

import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskWallFocusModelTest {

    private fun task(id: String, parentId: String? = null, position: String = id, done: Boolean = false) =
        Task(id = id, title = "Task $id", parentId = parentId, position = position, isCompleted = done)

    private fun list(id: String, vararg tasks: Task) =
        TaskListWithTasks(TaskList(id = id, title = "List $id"), tasks.toList())

    @Test
    fun focusOrder_startsWithVoiceSearchSettingsThenFolderHeaders() {
        val models = buildFolderSectionModels(listOf(list("a"), list("b")))

        val keys = buildFocusOrder(models, expandedFolderId = null).map { it.key }

        assertEquals(
            listOf(VoiceButtonKey, SearchButtonKey, SettingsButtonKey, "folder-a", "folder-b"),
            keys
        )
    }

    @Test
    fun collapsedPreview_isTheFirstPendingTaskTitle() {
        val models = buildFolderSectionModels(
            listOf(list("a", task("1", position = "01", done = true), task("2", position = "02"), task("3", position = "03")))
        )

        assertEquals("Task 2", models.single().collapsedPreview)
    }

    @Test
    fun collapsedPreview_isNullWhenNothingIsPending() {
        val models = buildFolderSectionModels(listOf(list("a"), list("b", task("1", done = true))))

        assertTrue(models.all { it.collapsedPreview == null })
    }

    @Test
    fun collapsedFolder_givesNoTaskNodes() {
        val models = buildFolderSectionModels(listOf(list("a", task("1"), task("2"))))

        val nodes = buildFocusOrder(models, expandedFolderId = null)

        assertTrue(nodes.none { it.task != null })
    }

    @Test
    fun expandedFolder_listsSubtasksRightAfterTheirParent() {
        val models = buildFolderSectionModels(
            listOf(
                list(
                    "a",
                    task("p1", position = "01"),
                    task("c1", parentId = "p1", position = "02"),
                    task("c2", parentId = "p1", position = "01"),
                    task("p2", position = "03")
                )
            )
        )

        val keys = buildFocusOrder(models, expandedFolderId = "a").map { it.key }

        assertEquals(
            listOf(
                VoiceButtonKey, SearchButtonKey, SettingsButtonKey, "folder-a",
                "task-a-p1", "task-a-c2", "task-a-c1", "task-a-p2"
            ),
            keys
        )
    }

    @Test
    fun foldedCompleted_hasTheCompletedHeaderButNoCompletedTasks() {
        val models = buildFolderSectionModels(listOf(list("a", task("1"), task("2", done = true), task("3", done = true))))

        val nodes = buildFocusOrder(models, expandedFolderId = "a")

        assertEquals(
            listOf(FocusNodeType.FOLDER_HEADER, FocusNodeType.PENDING_PARENT, FocusNodeType.COMPLETED_HEADER),
            nodes.drop(3).map { it.type }
        )
        assertEquals("completed-a", nodes.last().key)
    }

    @Test
    fun unfoldedCompleted_addsTheHeaderThenTheCompletedTasksLast() {
        val models = buildFolderSectionModels(listOf(list("a", task("1"), task("2", done = true))))

        val nodes = buildFocusOrder(models, expandedFolderId = "a", completedOpenFolderId = "a")

        assertEquals(
            listOf(FocusNodeType.FOLDER_HEADER, FocusNodeType.PENDING_PARENT, FocusNodeType.COMPLETED_HEADER, FocusNodeType.COMPLETED_TASK),
            nodes.drop(3).map { it.type }
        )
    }

    @Test
    fun completedUnfoldedForAnotherFolder_leavesThisOneFolded() {
        val models = buildFolderSectionModels(listOf(list("a", task("1"), task("2", done = true)), list("b")))

        val nodes = buildFocusOrder(models, expandedFolderId = "a", completedOpenFolderId = "b")

        assertTrue(nodes.none { it.type == FocusNodeType.COMPLETED_TASK })
        assertTrue(nodes.any { it.type == FocusNodeType.COMPLETED_HEADER })
    }

    @Test
    fun noCompletedTasks_meansNoCompletedHeader() {
        val models = buildFolderSectionModels(listOf(list("a", task("1"), task("2"))))

        val folded = buildFocusOrder(models, expandedFolderId = "a")
        val unfolded = buildFocusOrder(models, expandedFolderId = "a", completedOpenFolderId = "a")

        assertTrue(folded.none { it.type == FocusNodeType.COMPLETED_HEADER })
        assertTrue(unfolded.none { it.type == FocusNodeType.COMPLETED_HEADER })
    }

    @Test
    fun aCollapsedFolder_hasNoCompletedHeader() {
        val models = buildFolderSectionModels(listOf(list("a", task("1", done = true))))

        val nodes = buildFocusOrder(models, expandedFolderId = null, completedOpenFolderId = "a")

        assertTrue(nodes.none { it.type == FocusNodeType.COMPLETED_HEADER || it.type == FocusNodeType.COMPLETED_TASK })
    }

    @Test
    fun onlyTheExpandedFolderContributesTaskNodes() {
        val models = buildFolderSectionModels(listOf(list("a", task("1")), list("b", task("2"))))

        val keys = buildFocusOrder(models, expandedFolderId = "b").map { it.key }

        assertEquals(listOf("folder-a", "folder-b", "task-b-2"), keys.drop(3))
    }

    @Test
    fun pendingTaskGroups_keepChildrenInPositionOrder() {
        val tasks = listOf(
            task("p"),
            task("c3", parentId = "p", position = "03"),
            task("c1", parentId = "p", position = "01"),
            task("c2", parentId = "p", position = "02")
        )

        val groups = buildPendingTaskGroups(tasks, emptyMap())

        assertEquals(1, groups.size)
        assertEquals(listOf("c1", "c2", "c3"), groups[0].children.map { it.id })
        assertEquals(SubtaskProgress(total = 3, completed = 0), groups[0].subtaskProgress)
    }

    @Test
    fun pendingTaskGroups_treatOrphanedChildAsItsOwnGroup() {
        val groups = buildPendingTaskGroups(listOf(task("c", parentId = "gone")), emptyMap())

        assertEquals(listOf("c"), groups.map { it.parent.id })
        assertTrue(groups[0].children.isEmpty())
    }

    @Test
    fun purchasesFolder_keepsPurchaseOrderAndEveryOpenItemIsAFocusStop() {
        fun item(id: String, kind: PurchaseKind = PurchaseKind.NEED, ordered: Boolean = false) =
            Task(id = id, title = "Item $id", position = id, purchase = PurchaseInfo(kind = kind, ordered = ordered))
        val purchases = TaskListWithTasks(
            TaskList(id = "purchases", title = "Purchases"),
            listOf(item("w1", kind = PurchaseKind.WISH), item("o1", ordered = true), item("n1"), item("n2"))
        )

        val models = buildFolderSectionModels(listOf(purchases))
        val order = buildFocusOrder(models, expandedFolderId = "purchases")

        assertEquals(listOf("n1", "n2", "o1", "w1"), models[0].pendingGroups.map { it.parent.id })
        assertEquals(
            listOf("task-purchases-n1", "task-purchases-n2", "task-purchases-o1", "task-purchases-w1"),
            order.drop(4).map { it.key }
        )
    }

    @Test
    fun sleepSchedule_overnightRangeWrapsPastMidnight() {
        assertFalse(isInSleepSchedule(23, 7, currentHour = 22))
        assertTrue(isInSleepSchedule(23, 7, currentHour = 23))
        assertTrue(isInSleepSchedule(23, 7, currentHour = 6))
        assertFalse(isInSleepSchedule(23, 7, currentHour = 7))
    }

    @Test
    fun sleepSchedule_sameDayRangeIncludesStartAndExcludesEnd() {
        assertFalse(isInSleepSchedule(1, 5, currentHour = 0))
        assertTrue(isInSleepSchedule(1, 5, currentHour = 1))
        assertTrue(isInSleepSchedule(1, 5, currentHour = 4))
        assertFalse(isInSleepSchedule(1, 5, currentHour = 5))
    }

    private fun order(vararg tasks: Task) =
        buildFocusOrder(buildFolderSectionModels(listOf(list("a", *tasks))), expandedFolderId = "a")

    @Test
    fun completingTheFocusedTask_keepsFocusOnTheTaskThatTookItsPlace() {
        val before = order(task("1", position = "01"), task("2", position = "02"), task("3", position = "03"))
        val after = order(task("1", position = "01", done = true), task("2", position = "02"), task("3", position = "03"))

        assertEquals("task-a-2", focusKeyAfterCompletion(before, after, "task-a-1"))
    }

    @Test
    fun completingTheLastOpenTask_movesFocusUpToTheOneAboveIt() {
        val before = order(task("1", position = "01"), task("2", position = "02"))
        val after = order(task("1", position = "01"), task("2", position = "02", done = true))

        assertEquals("task-a-1", focusKeyAfterCompletion(before, after, "task-a-2"))
    }

    @Test
    fun completingTheOnlyOpenTask_movesFocusToTheFolderHeader() {
        val before = order(task("1"))
        val after = order(task("1", done = true))

        assertEquals("folder-a", focusKeyAfterCompletion(before, after, "task-a-1"))
    }

    @Test
    fun completingATaskIntoAnUnfoldedSection_stillPicksTheNextOpenTask() {
        fun unfolded(vararg tasks: Task) = buildFocusOrder(
            buildFolderSectionModels(listOf(list("a", *tasks))),
            expandedFolderId = "a",
            completedOpenFolderId = "a"
        )
        val before = unfolded(task("1", position = "01"), task("2", position = "02"), task("9", done = true))
        val after = unfolded(task("1", position = "01", done = true), task("2", position = "02"), task("9", done = true))

        assertTrue(after.any { it.key == "task-a-1" && it.type == FocusNodeType.COMPLETED_TASK })
        assertEquals("task-a-2", focusKeyAfterCompletion(before, after, "task-a-1"))
    }

    @Test
    fun completingATaskIntoAFoldedSection_picksTheNextOpenTask() {
        // Folded: the completed task has no stop, so it simply vanishes from the order.
        val before = order(task("1", position = "01"), task("2", position = "02"), task("9", done = true))
        val after = order(task("1", position = "01", done = true), task("2", position = "02"), task("9", done = true))

        assertTrue(after.none { it.key == "task-a-1" })
        assertEquals("task-a-2", focusKeyAfterCompletion(before, after, "task-a-1"))
    }

    @Test
    fun completingTheLastOpenTaskIntoAFoldedSection_picksTheOneAboveIt() {
        val before = order(task("1", position = "01"), task("2", position = "02"), task("9", done = true))
        val after = order(task("1", position = "01"), task("2", position = "02", done = true), task("9", done = true))

        assertEquals("task-a-1", focusKeyAfterCompletion(before, after, "task-a-2"))
    }

    @Test
    fun completingTheOnlyOpenTaskIntoAFoldedSection_picksTheFolderHeader() {
        val before = order(task("1"))
        val after = order(task("1", done = true))

        assertEquals("folder-a", focusKeyAfterCompletion(before, after, "task-a-1"))
    }

    @Test
    fun completingASubtaskIntoAFoldedSection_picksTheNextOpenTask() {
        val before = order(task("p", position = "01"), task("c1", parentId = "p", position = "01"), task("c2", parentId = "p", position = "02"))
        val after = order(task("p", position = "01"), task("c1", parentId = "p", position = "01", done = true), task("c2", parentId = "p", position = "02"))

        assertEquals("task-a-c2", focusKeyAfterCompletion(before, after, "task-a-c1"))
    }

    @Test
    fun aTaskThatVanishesWhenItsFolderIsNoLongerExpanded_isNotACompletion() {
        val models = buildFolderSectionModels(listOf(list("a", task("1"), task("2", done = true)), list("b", task("3"))))
        val before = buildFocusOrder(models, expandedFolderId = "a")
        val after = buildFocusOrder(models, expandedFolderId = "b")

        assertNull(focusKeyAfterCompletion(before, after, "task-a-1"))
    }

    @Test
    fun aTaskThatVanishesFromAFolderWithNoCompletedTasks_isNotACompletion() {
        // Deleted (or moved) rather than completed: no Completed row exists to have received it.
        val before = order(task("1"), task("2"))
        val after = order(task("2"))

        assertNull(focusKeyAfterCompletion(before, after, "task-a-1"))
    }

    @Test
    fun focusDoesNotMoveWhenTheTaskIsStillOpenOrWasAlreadyCompleted() {
        val open = order(task("1"), task("2"))
        val done = order(task("1", done = true), task("2"))

        assertNull(focusKeyAfterCompletion(open, open, "task-a-1"))
        assertNull(focusKeyAfterCompletion(done, done, "task-a-1"))
        // Un-completing a task: it goes from Completed to open, and focus stays with it.
        assertNull(focusKeyAfterCompletion(done, open, "task-a-1"))
    }

    @Test
    fun focusOnAButtonOrHeaderIsLeftAlone() {
        val before = order(task("1"))
        val after = order(task("1", done = true))

        assertNull(focusKeyAfterCompletion(before, after, SettingsButtonKey))
        assertNull(focusKeyAfterCompletion(before, after, "folder-a"))
    }

    @Test
    fun deferredClick_actsOnTheTaskThatWasFocusedAtTheClick() {
        val order = buildFocusOrder(buildFolderSectionModels(listOf(list("a", task("1"), task("2")))), "a")

        val acted = taskForDeferredClick(taskFocusKey("a", "2"), taskFocusKey("a", "2"), order)

        assertEquals("2", acted?.id)
    }

    @Test
    fun deferredClick_doesNothingWhenASyncRemovedTheFocusedTask() {
        // Task 1 was clicked. A sync removed it, and focus fell back to the first task, now 2.
        val after = buildFocusOrder(buildFolderSectionModels(listOf(list("a", task("2"), task("3")))), "a")

        val acted = taskForDeferredClick(taskFocusKey("a", "1"), taskFocusKey("a", "2"), after)

        assertNull(acted)
    }

    @Test
    fun deferredClick_doesNothingWhenFocusMovedOnEvenIfTheTaskSurvives() {
        val order = buildFocusOrder(buildFolderSectionModels(listOf(list("a", task("1"), task("2")))), "a")

        assertNull(taskForDeferredClick(taskFocusKey("a", "1"), taskFocusKey("a", "2"), order))
        assertNull(taskForDeferredClick(taskFocusKey("a", "1"), null, order))
    }
}
