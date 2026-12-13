package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ExistingTaskRef
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.ParsedVoiceTaskItem
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceParentLookupTest {

    private fun open(id: String, title: String, listId: String) = ExistingTaskRef(id, title, listId)

    private fun list(id: String, vararg tasks: Task) =
        TaskListWithTasks(TaskList(id = id, title = id), tasks.toList())

    private fun item(title: String, parentTaskId: String? = null, sharedParentName: String? = null) =
        ParsedVoiceTaskItem(
            title = title, dueDate = null, preferredTime = null, targetListId = null,
            newListName = null, parentTaskId = parentTaskId, confidence = 1f, duplicateOf = null,
            sharedParentName = sharedParentName
        )

    @Test
    fun `an exact match in the chosen list beats the same title in another list`() {
        val tasks = listOf(open("a", "Packing", "home"), open("b", "Packing", "work"))
        assertEquals(VoiceParent("b", "work"), findVoiceParent(null, "packing", "work", tasks))
        assertEquals(VoiceParent("a", "home"), findVoiceParent(null, "Packing", "home", tasks))
    }

    @Test
    fun `an exact match in another list is used when the chosen list has none`() {
        val tasks = listOf(open("a", "Packing", "home"))
        assertEquals(VoiceParent("a", "home"), findVoiceParent(null, "Packing", "work", tasks))
    }

    @Test
    fun `a contains match works in either direction`() {
        val tasks = listOf(open("a", "Plan the cabin trip", "home"))
        assertEquals(VoiceParent("a", "home"), findVoiceParent(null, "cabin trip", "work", tasks))
        assertEquals(
            VoiceParent("a", "home"),
            findVoiceParent(null, "Plan the cabin trip with the Smiths", "work", tasks)
        )
    }

    @Test
    fun `an ambiguous contains match finds nothing`() {
        val tasks = listOf(open("a", "Packing for cabin", "home"), open("b", "Packing for move", "work"))
        assertNull(findVoiceParent(null, "Packing", "work", tasks))
    }

    @Test
    fun `a name shorter than four characters never matches by containing`() {
        val tasks = listOf(open("a", "Buy gas for the car", "home"))
        assertNull(findVoiceParent(null, "gas", "home", tasks))
        assertNull(findVoiceParent(null, "  ", "home", tasks))
    }

    @Test
    fun `the id from Claude wins over the name and brings its list`() {
        val tasks = listOf(open("a", "Packing", "home"), open("b", "Packing", "work"))
        assertEquals(VoiceParent("a", "home"), findVoiceParent("a", "Packing", "work", tasks))
    }

    @Test
    fun `an id that is not in the open tasks stays in the chosen list`() {
        // A retry of a child whose parent was created a moment ago.
        assertEquals(VoiceParent("new", "work"), findVoiceParent("new", null, "work", emptyList()))
    }

    @Test
    fun `the default list is the one on screen, else the first list`() {
        val lists = listOf(list("a"), list("b"))
        assertEquals("b", buildVoiceAddOptions(lists, "b", null, false).defaultListId)
        assertEquals("a", buildVoiceAddOptions(lists, null, null, false).defaultListId)
        assertEquals("a", buildVoiceAddOptions(lists, "gone", null, false).defaultListId)
    }

    @Test
    fun `wall and phone send Claude the same open top-level tasks, capped`() {
        val many = (1..MAX_VOICE_TASK_REFS + 20).map { Task(id = "t$it", title = "Task $it") }
        val lists = listOf(
            list("a", Task(id = "done", title = "Done", isCompleted = true), Task(id = "kid", title = "Kid", parentId = "t1")),
            list("b", *many.toTypedArray()),
        )

        val refs = openVoiceTaskRefs(lists)

        assertEquals(MAX_VOICE_TASK_REFS, refs.size)
        assertEquals(ExistingTaskRef("t1", "Task 1", "b"), refs.first())
        // The parent lookup sees all of them, not just the ones Claude was shown.
        assertEquals(many.size, buildVoiceAddOptions(lists, null, null, false).openTasks.size)
    }

    @Test
    fun `only an ADD draft shows subtasks indented`() {
        val tasks = listOf(item("Go to store"), item("Buy milk", sharedParentName = "Go to store"), item("Buy eggs", parentTaskId = "p"))
        assertEquals(
            listOf(false, true, true),
            ParsedVoiceResponse(VoiceIntent.ADD, tasks, null, "").subtaskFlags()
        )
        assertEquals(
            listOf(false, false, false),
            ParsedVoiceResponse(VoiceIntent.COMPLETE, tasks, null, "").subtaskFlags()
        )
    }
}
