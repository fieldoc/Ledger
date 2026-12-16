package com.example.todowallapp.data.repository

import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.PurchaseLink
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.TaskMetadata
import com.example.todowallapp.data.model.TaskPriority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PurchasesCacheTest {

    private val storage = InMemoryTextStorage()
    private val cache = PurchasesCache(storage)

    private fun purchaseTask(
        id: String,
        title: String,
        info: PurchaseInfo,
        userNotes: String? = null,
        completed: Boolean = false,
        parentId: String? = null,
        position: String = "0001"
    ): Task {
        val raw = TaskMetadata.encode(userNotes, null, TaskPriority.NORMAL, null, info)
        return Task(id = id, title = title, notes = raw, isCompleted = completed, position = position, parentId = parentId)
    }

    @Test
    fun `the saved list comes back with its purchase fields read from the raw notes`() {
        val info = PurchaseInfo(
            link = PurchaseLink.ToList("car", "Car repair"),
            category = "Hardware",
            kind = PurchaseKind.NEED,
            ordered = true,
            quantity = 2,
            processed = true,
            manuallySet = true
        )
        val list = TaskListWithTasks(
            TaskList("p1", "Purchases"),
            listOf(
                purchaseTask("a", "Brake pads", info, userNotes = "M8 x 30", position = "0002"),
                purchaseTask("b", "Zip ties", PurchaseInfo(kind = PurchaseKind.WISH), completed = true, parentId = "a")
            )
        )

        cache.write(cachedPurchasesOf(list, savedAtMillis = 123_456L))
        val saved = cache.read()!!
        val back = saved.toTaskList()

        assertEquals(123_456L, saved.savedAtMillis)
        assertEquals("p1", back.taskList.id)
        assertEquals("Purchases", back.taskList.title)
        val a = back.tasks.first { it.id == "a" }
        assertEquals("Brake pads", a.title)
        assertEquals(info, a.purchase)
        assertEquals("M8 x 30", a.cleanNotes)
        assertEquals("0002", a.position)
        assertFalse(a.isCompleted)
        val b = back.tasks.first { it.id == "b" }
        assertTrue(b.isCompleted)
        assertEquals("a", b.parentId)
        assertEquals(PurchaseKind.WISH, b.purchase.kind)
    }

    @Test
    fun `the saved text holds raw notes, not the decoded fields`() {
        val info = PurchaseInfo(category = "Hardware", quantity = 3)
        val list = TaskListWithTasks(TaskList("p1", "Purchases"), listOf(purchaseTask("a", "Bolts", info)))

        cache.write(cachedPurchasesOf(list, 1L))

        assertTrue(storage.text!!.contains("||CAT:Hardware||"))
        assertTrue(storage.text!!.contains("||QTY:3||"))
    }

    @Test
    fun `nothing saved, or text that cannot be read, gives null`() {
        assertNull(cache.read())
        storage.text = "garbage"
        assertNull(cache.read())
    }

    @Test
    fun `an empty saved list comes back empty, not missing`() {
        cache.write(cachedPurchasesOf(TaskListWithTasks(TaskList("p1", "Purchases"), emptyList()), 1L))

        assertTrue(cache.read()!!.toTaskList().tasks.isEmpty())
    }
}
