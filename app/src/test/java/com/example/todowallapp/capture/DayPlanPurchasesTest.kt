package com.example.todowallapp.capture

import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the day planner is told about the things to buy. */
class DayPlanPurchasesTest {

    private fun item(
        id: String,
        category: String? = null,
        ordered: Boolean = false,
        kind: PurchaseKind = PurchaseKind.NEED,
        done: Boolean = false
    ) = Task(
        id = id,
        title = "Item $id",
        isCompleted = done,
        purchase = PurchaseInfo(category = category, ordered = ordered, kind = kind)
    )

    private fun purchases(vararg items: Task) =
        listOf(TaskListWithTasks(TaskList("purchases", "Purchases"), items.toList()))

    @Test
    fun `no purchases at all gives no block`() {
        assertNull(dayPlanPurchaseContext(emptyList()))
        assertNull(dayPlanPurchaseContext(purchases()))
    }

    @Test
    fun `only wishes and bought items give no block`() {
        val lists = purchases(
            item("a", "Hardware", kind = PurchaseKind.WISH),
            item("b", "Hardware", done = true),
            item("c", "Hardware", ordered = true, kind = PurchaseKind.WISH)
        )
        assertNull(dayPlanPurchaseContext(lists))
    }

    @Test
    fun `an item in some other list is not a purchase`() {
        val lists = listOf(TaskListWithTasks(TaskList("home", "Home"), listOf(item("a", "Hardware"))))
        assertNull(dayPlanPurchaseContext(lists))
    }

    @Test
    fun `needs are counted per category, most first, and unsorted last`() {
        val lists = purchases(
            item("a", "Groceries/Health"),
            item("b", "Hardware"),
            item("c", "Hardware"),
            item("d", null),
            item("e", "  "),
            item("f", "Hardware"),
            item("g", "Groceries/Health"),
            item("h", "Hardware"),
            item("i", null)
        )
        assertEquals(
            "Things to buy: Hardware 4, Groceries/Health 2, Unsorted 3.",
            dayPlanPurchaseContext(lists)
        )
    }

    @Test
    fun `categories are compared ignoring case and spaces and shown as first spelled`() {
        val lists = purchases(
            item("a", "Groceries / Health"),
            item("b", "groceries/health"),
            item("c", "GROCERIES/HEALTH")
        )
        assertEquals("Things to buy: Groceries / Health 3.", dayPlanPurchaseContext(lists))
    }

    @Test
    fun `equal counts fall back to the category name`() {
        val lists = purchases(item("a", "Hardware"), item("b", "garden"), item("c", "Auto"))
        assertEquals("Things to buy: Auto 1, garden 1, Hardware 1.", dayPlanPurchaseContext(lists))
    }

    @Test
    fun `ordered needs are a separate line and are not counted under things to buy`() {
        val lists = purchases(
            item("a", "Hardware"),
            item("b", "Hardware", ordered = true),
            item("c", null, ordered = true)
        )
        assertEquals("Things to buy: Hardware 1.\nOn order: 2.", dayPlanPurchaseContext(lists))
    }

    @Test
    fun `only ordered needs give just the on order line`() {
        val lists = purchases(item("a", "Hardware", ordered = true), item("b", null, ordered = true))
        assertEquals("On order: 2.", dayPlanPurchaseContext(lists))
    }
}
