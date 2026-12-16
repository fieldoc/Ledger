package com.example.todowallapp.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class PurchaseLinksTest {

    private val noon = LocalDateTime.of(2026, 12, 16, 12, 0)
    private val today = LocalDate.of(2026, 12, 16)

    private fun purchase(
        id: String,
        link: PurchaseLink? = null,
        ordered: Boolean = false,
        kind: PurchaseKind = PurchaseKind.NEED,
        done: Boolean = false,
        position: String = id,
        parentId: String? = null
    ) = Task(
        id = id,
        title = "Item $id",
        isCompleted = done,
        position = position,
        parentId = parentId,
        updatedAt = noon,
        purchase = PurchaseInfo(link = link, ordered = ordered, kind = kind)
    )

    private fun purchasesList(vararg tasks: Task) =
        TaskListWithTasks(TaskList(id = "purchases", title = "Purchases"), tasks.toList())

    private fun otherList(id: String, vararg tasks: Task) =
        TaskListWithTasks(TaskList(id = id, title = "List $id"), tasks.toList())

    private fun toTask(taskId: String) = PurchaseLink.ToTask("car", taskId, "Replace front pads")
    private fun toList(listId: String) = PurchaseLink.ToList(listId, "Car repair")

    // ── counts per task ──────────────────────────────────────────────────────

    @Test
    fun `counts per task split not bought from ordered`() {
        val lists = listOf(
            purchasesList(
                purchase("a", toTask("pads")),
                purchase("b", toTask("pads")),
                purchase("c", toTask("pads"), ordered = true),
                purchase("d", toTask("oil"))
            )
        )

        val counts = purchaseCountsByTask(lists)

        assertEquals(PurchaseCount(toBuy = 2, ordered = 1), counts["pads"])
        assertEquals(PurchaseCount(toBuy = 1, ordered = 0), counts["oil"])
        assertEquals(2, counts.size)
    }

    @Test
    fun `counts ignore bought items`() {
        val lists = listOf(
            purchasesList(
                purchase("a", toTask("pads"), done = true),
                purchase("b", toTask("pads"), ordered = true, done = true)
            )
        )

        assertEquals(emptyMap<String, PurchaseCount>(), purchaseCountsByTask(lists))
    }

    @Test
    fun `counts ignore items outside the Purchases list`() {
        val lists = listOf(
            otherList("inbox", purchase("a", toTask("pads"))),
            purchasesList(purchase("b", toTask("pads")))
        )

        assertEquals(PurchaseCount(1, 0), purchaseCountsByTask(lists)["pads"])
    }

    @Test
    fun `counts per task ignore list links and unlinked items`() {
        val lists = listOf(
            purchasesList(
                purchase("a", toList("car")),
                purchase("b", link = null)
            )
        )

        assertEquals(emptyMap<String, PurchaseCount>(), purchaseCountsByTask(lists))
    }

    @Test
    fun `a wish linked to a task gives no entry`() {
        val lists = listOf(purchasesList(purchase("a", toTask("pads"), kind = PurchaseKind.WISH)))

        assertEquals(emptyMap<String, PurchaseCount>(), purchaseCountsByTask(lists))
    }

    @Test
    fun `a need and a wish on the same task count only the need`() {
        val lists = listOf(
            purchasesList(
                purchase("a", toTask("pads")),
                purchase("b", toTask("pads"), kind = PurchaseKind.WISH),
                purchase("c", toTask("pads"), ordered = true, kind = PurchaseKind.WISH)
            )
        )

        assertEquals(PurchaseCount(toBuy = 1, ordered = 0), purchaseCountsByTask(lists)["pads"])
    }

    @Test
    fun `wishes linked to a list are not counted`() {
        val lists = listOf(
            purchasesList(
                purchase("a", toList("car")),
                purchase("b", toList("car"), kind = PurchaseKind.WISH),
                purchase("c", toList("house"), kind = PurchaseKind.WISH)
            )
        )

        val counts = purchaseCountsByList(lists)

        assertEquals(PurchaseCount(toBuy = 1, ordered = 0), counts["car"])
        assertEquals(1, counts.size)
    }

    // ── counts per list ──────────────────────────────────────────────────────

    @Test
    fun `counts per list read only list links, keyed by list id`() {
        val lists = listOf(
            purchasesList(
                purchase("a", toList("car")),
                purchase("b", toList("car"), ordered = true),
                purchase("c", toTask("pads")),
                purchase("d", toList("car"), done = true),
                purchase("e", toList("house"))
            )
        )

        val counts = purchaseCountsByList(lists)

        assertEquals(PurchaseCount(toBuy = 1, ordered = 1), counts["car"])
        assertEquals(PurchaseCount(toBuy = 1, ordered = 0), counts["house"])
        assertEquals(2, counts.size)
    }

    @Test
    fun `counts per list ignore items outside the Purchases list`() {
        val lists = listOf(otherList("inbox", purchase("a", toList("car"))))

        assertEquals(emptyMap<String, PurchaseCount>(), purchaseCountsByList(lists))
    }

    @Test
    fun `a count adds toBuy and ordered into a total`() {
        assertEquals(3, PurchaseCount(toBuy = 2, ordered = 1).total)
        assertEquals(0, PurchaseCount(0, 0).total)
    }

    // ── label ────────────────────────────────────────────────────────────────

    @Test
    fun `label says one thing or many things to buy`() {
        assertEquals("1 thing to buy", purchaseLabel(PurchaseCount(1, 0)))
        assertEquals("3 things to buy", purchaseLabel(PurchaseCount(3, 0)))
    }

    @Test
    fun `label says how many are ordered`() {
        assertEquals("2 ordered", purchaseLabel(PurchaseCount(0, 2)))
    }

    @Test
    fun `label gives both when both are waiting`() {
        assertEquals("1 to buy, 1 ordered", purchaseLabel(PurchaseCount(1, 1)))
        assertEquals("4 to buy, 2 ordered", purchaseLabel(PurchaseCount(4, 2)))
    }

    @Test
    fun `label is null when nothing is waiting`() {
        assertNull(purchaseLabel(PurchaseCount(0, 0)))
    }

    // ── display order ────────────────────────────────────────────────────────

    @Test
    fun `needs come first, then wishes, then bought`() {
        val ordered = orderPurchasesForDisplay(
            listOf(
                purchase("bought", done = true, position = "01"),
                purchase("wish", kind = PurchaseKind.WISH, position = "02"),
                purchase("need", position = "03")
            ),
            today
        )

        assertEquals(listOf("need", "wish", "bought"), ordered.map { it.id })
    }

    @Test
    fun `not bought comes before ordered, in the normal order within each`() {
        val ordered = orderPurchasesForDisplay(
            listOf(
                purchase("ordered1", ordered = true, position = "01"),
                purchase("open2", position = "03"),
                purchase("open1", position = "02"),
                purchase("ordered2", ordered = true, position = "04")
            ),
            today
        )

        assertEquals(listOf("open1", "open2", "ordered1", "ordered2"), ordered.map { it.id })
    }

    @Test
    fun `an ordered need still comes before an unordered wish`() {
        val ordered = orderPurchasesForDisplay(
            listOf(
                purchase("wish", kind = PurchaseKind.WISH, position = "01"),
                purchase("needOrdered", ordered = true, position = "02")
            ),
            today
        )

        assertEquals(listOf("needOrdered", "wish"), ordered.map { it.id })
    }

    @Test
    fun `bought items keep the normal order whatever their old tags say`() {
        val ordered = orderPurchasesForDisplay(
            listOf(
                purchase("b2", done = true, ordered = true, kind = PurchaseKind.WISH, position = "02"),
                purchase("b1", done = true, position = "01")
            ),
            today
        )

        assertEquals(listOf("b1", "b2"), ordered.map { it.id })
    }

    @Test
    fun `a subtask keeps its parent id`() {
        val ordered = orderPurchasesForDisplay(
            listOf(purchase("child", parentId = "parent", position = "02"), purchase("parent", position = "01")),
            today
        )

        assertEquals("parent", ordered.first { it.id == "child" }.parentId)
    }
}
