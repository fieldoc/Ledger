package com.example.todowallapp.ui.screens

import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.Task
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneListsScreenTest {

    private fun purchase(id: String, wish: Boolean = false, parentId: String? = null) = Task(
        id = id,
        title = id,
        parentId = parentId,
        purchase = PurchaseInfo(kind = if (wish) PurchaseKind.WISH else PurchaseKind.NEED)
    )

    @Test
    fun `needs and wishes are split in the order they arrive`() {
        val open = buildTaskTree(listOf(purchase("n1"), purchase("n2"), purchase("w1", wish = true), purchase("w2", wish = true))).first

        val (needs, wishes) = splitPurchaseRows(open)

        assertEquals(listOf("n1", "n2"), needs.map { it.task.id })
        assertEquals(listOf("w1", "w2"), wishes.map { it.task.id })
    }

    @Test
    fun `a subtask goes with its parent`() {
        val open = buildTaskTree(
            listOf(purchase("w1", wish = true), purchase("kid", parentId = "w1"), purchase("n1"))
        ).first

        val (needs, wishes) = splitPurchaseRows(open)

        assertEquals(listOf("n1"), needs.map { it.task.id })
        assertEquals(listOf("w1", "kid"), wishes.map { it.task.id })
    }

    @Test
    fun `with no wishes everything stays in the needs`() {
        val open = buildTaskTree(listOf(purchase("n1"), purchase("n2"))).first

        val (needs, wishes) = splitPurchaseRows(open)

        assertEquals(2, needs.size)
        assertEquals(0, wishes.size)
    }
}
