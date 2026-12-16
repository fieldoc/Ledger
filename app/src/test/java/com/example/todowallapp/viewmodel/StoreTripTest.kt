package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.PurchaseLink
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreTripTest {

    private val car = PurchaseLink.ToList("car", "Car repair")
    private val shed = PurchaseLink.ToList("shed", "Shed")

    private fun item(
        id: String,
        title: String,
        category: String? = "Hardware",
        link: PurchaseLink? = null,
        quantity: Int? = null,
        processed: Boolean = true,
        ordered: Boolean = false,
        kind: PurchaseKind = PurchaseKind.NEED,
        done: Boolean = false,
        notes: String? = null
    ) = Task(
        id = id,
        title = title,
        isCompleted = done,
        cleanNotes = notes,
        purchase = PurchaseInfo(
            link = link,
            category = category,
            kind = kind,
            ordered = ordered,
            quantity = quantity,
            processed = processed
        )
    )

    private fun hardware() = TripScope.Category(normalizeCategoryKey("Hardware"))

    // ---- the category choice

    @Test
    fun `categories list only those with open needs, with counts`() {
        val tasks = listOf(
            item("1", "Bolts", "Hardware"),
            item("2", "Nuts", "Hardware"),
            item("3", "Milk", "Groceries"),
            item("4", "Gold taps", "Plumbing", kind = PurchaseKind.WISH),
            item("5", "Hose", "Garden", ordered = true),
            item("6", "Rake", "Garden", done = true),
            item("7", "Mystery", category = null)
        )

        val categories = tripCategories(tasks)

        assertEquals(listOf("Groceries", "Hardware"), categories.map { it.label })
        assertEquals(listOf(1, 2), categories.map { it.openCount })
        assertEquals(4, openNeedCount(tasks))
    }

    @Test
    fun `categories are compared ignoring case and spaces and shown as first spelled`() {
        val tasks = listOf(
            item("1", "Bolts", "Hardware"),
            item("2", "Nuts", "hardware"),
            item("3", "Washers", " HARD ware ")
        )

        val categories = tripCategories(tasks)

        assertEquals(1, categories.size)
        assertEquals("Hardware", categories.single().label)
        assertEquals(3, categories.single().openCount)
        assertEquals("groceries/health", normalizeCategoryKey("Groceries / Health"))
    }

    @Test
    fun `the open need count is what Everything covers`() {
        val tasks = listOf(
            item("1", "A"),
            item("2", "B", category = null),
            item("3", "C", kind = PurchaseKind.WISH),
            item("4", "D", ordered = true),
            item("5", "E", done = true)
        )

        assertEquals(2, openNeedCount(tasks))
    }

    // ---- the trip

    @Test
    fun `unsorted items show at the top of every category's trip`() {
        val tasks = listOf(
            item("a", "Bolts", "Hardware"),
            item("b", "Milk", "Groceries"),
            item("u1", "Mystery thing", category = null, processed = false),
            item("u2", "Tape", category = "Hardware", processed = false)
        )

        val hardwareTrip = buildStoreTrip(tasks, hardware()).needs
        val groceriesTrip = buildStoreTrip(tasks, TripScope.Category(normalizeCategoryKey("Groceries"))).needs

        assertEquals(listOf("Mystery thing", "Tape"), hardwareTrip.unsorted.map { it.title })
        assertEquals(listOf("Bolts"), hardwareTrip.groups.flatMap { g -> g.rows.map { it.title } })
        assertEquals(listOf("Mystery thing", "Tape"), groceriesTrip.unsorted.map { it.title })
        assertEquals(listOf("Milk"), groceriesTrip.groups.flatMap { g -> g.rows.map { it.title } })
    }

    @Test
    fun `an unsorted item is listed once, not again under its category`() {
        val tasks = listOf(item("u", "Tape", category = "Hardware", processed = false))

        val trip = buildStoreTrip(tasks, hardware()).needs

        assertEquals(1, trip.rowCount)
        assertTrue(trip.groups.isEmpty())
    }

    @Test
    fun `items are grouped by project with the link's title, and No project comes last`() {
        val tasks = listOf(
            item("1", "Bolts"),
            item("2", "Brake pads", link = car),
            item("3", "Fence posts", link = shed),
            item("4", "Brake fluid", link = car),
            item("5", "Zip ties")
        )

        val groups = buildStoreTrip(tasks, hardware()).needs.groups

        assertEquals(listOf("For Car repair", "For Shed", "No project"), groups.map { it.title })
        assertEquals(listOf("Brake pads", "Brake fluid"), groups[0].rows.map { it.title })
        assertEquals(listOf("Bolts", "Zip ties"), groups[2].rows.map { it.title })
    }

    @Test
    fun `a project group uses the project's current name when it can be found`() {
        val lists = listOf(TaskListWithTasks(TaskList("car", "Truck repair"), emptyList()))
        val tasks = listOf(item("2", "Brake pads", link = car))

        val groups = buildStoreTrip(tasks, hardware(), projectTitle = projectTitleResolver(lists)).needs.groups

        assertEquals("For Truck repair", groups.single().title)
    }

    @Test
    fun `a link to a task is named after that task`() {
        val lists = listOf(
            TaskListWithTasks(TaskList("car", "Car repair"), listOf(Task(id = "pads-task", title = "Replace front pads")))
        )
        val link = PurchaseLink.ToTask("car", "pads-task", "old name")

        assertEquals("Replace front pads", projectTitleResolver(lists)(link))
        assertEquals("old name", projectTitleResolver(emptyList())(link))
    }

    @Test
    fun `identical items merge into one row with the quantities added`() {
        val tasks = listOf(
            item("1", "M8 bolts", quantity = 4, link = car),
            item("2", "m8  bolts!", quantity = 6, link = car),
            item("3", "M8 bolts", link = car),
            item("4", "M8 nuts", quantity = 2, link = car)
        )

        val rows = buildStoreTrip(tasks, hardware()).needs.groups.single().rows

        assertEquals(2, rows.size)
        val bolts = rows.first()
        assertEquals("M8 bolts", bolts.title)
        // 4 + 6 + a missing quantity counted as 1
        assertEquals(11, bolts.quantity)
        assertEquals(listOf("1", "2", "3"), bolts.tasks.map { it.id })
        assertEquals(2, rows[1].quantity)
    }

    @Test
    fun `items in different categories or groups are not merged`() {
        val tasks = listOf(
            item("1", "Tape", category = "Hardware", link = car),
            item("2", "Tape", category = "Hardware", link = shed),
            item("3", "Tape", category = "Garden", link = car)
        )

        val everything = buildStoreTrip(tasks, TripScope.Everything).needs

        assertEquals(3, everything.rowCount)
    }

    @Test
    fun `the specs of merged items stay visible`() {
        val tasks = listOf(
            item("1", "Bolts", notes = "M8 x 30"),
            item("2", "Bolts", notes = "M8 x 40"),
            item("3", "Bolts", notes = "M8 x 30")
        )

        val row = buildStoreTrip(tasks, hardware()).needs.groups.single().rows.single()

        assertEquals(listOf("M8 x 30", "M8 x 40"), row.specs)
    }

    @Test
    fun `ordered items are not in the trip`() {
        val tasks = listOf(item("1", "Bolts"), item("2", "Pads", ordered = true))

        val trip = buildStoreTrip(tasks, TripScope.Everything)

        assertEquals(listOf("Bolts"), trip.needs.groups.flatMap { g -> g.rows.map { it.title } })
        assertTrue(trip.wishes.isEmpty)
    }

    @Test
    fun `wishes are in their own section, grouped the same way`() {
        val tasks = listOf(
            item("1", "Bolts"),
            item("w1", "Router", kind = PurchaseKind.WISH, link = shed),
            item("w2", "Router", kind = PurchaseKind.WISH, link = shed, quantity = 2),
            item("w3", "Sander", kind = PurchaseKind.WISH),
            item("w4", "Odd gadget", category = null, kind = PurchaseKind.WISH, processed = false),
            item("w5", "Ordered wish", kind = PurchaseKind.WISH, ordered = true)
        )

        val trip = buildStoreTrip(tasks, hardware())

        assertEquals(listOf("Bolts"), trip.needs.groups.flatMap { g -> g.rows.map { it.title } })
        assertEquals(listOf("Odd gadget"), trip.wishes.unsorted.map { it.title })
        assertEquals(listOf("For Shed", "No project"), trip.wishes.groups.map { it.title })
        assertEquals(3, trip.wishes.groups.first().rows.single().quantity)
    }

    @Test
    fun `Everything covers every category`() {
        val tasks = listOf(
            item("1", "Bolts", "Hardware"),
            item("2", "Milk", "Groceries"),
            item("3", "Mystery", category = null, processed = false)
        )

        val trip = buildStoreTrip(tasks, TripScope.Everything).needs

        assertEquals(listOf("Mystery"), trip.unsorted.map { it.title })
        assertEquals(listOf("Bolts", "Milk"), trip.groups.single().rows.map { it.title })
    }

    @Test
    fun `a category with nothing open gives an empty trip`() {
        val tasks = listOf(item("1", "Milk", "Groceries"))

        assertTrue(buildStoreTrip(tasks, hardware()).needs.isEmpty)
    }

    // ---- ticking

    @Test
    fun `a merged row shows bought only when every item in it is bought`() {
        val tasks = listOf(
            item("1", "Bolts", done = true),
            item("2", "Bolts"),
            item("3", "Nuts", done = true),
            item("4", "Nuts", done = true)
        )

        val rows = buildStoreTrip(tasks, hardware(), tickedIds = setOf("1", "3", "4")).needs.groups.single().rows

        assertFalse(rows.first { it.title == "Bolts" }.bought)
        assertTrue(rows.first { it.title == "Nuts" }.bought)
    }

    @Test
    fun `an item ticked during the trip stays in place, struck as bought`() {
        val before = listOf(item("1", "Bolts"), item("2", "Nuts"), item("3", "Tape"))
        val order = buildStoreTrip(before, hardware()).needs.groups.single().rows.map { it.title }

        val after = listOf(item("1", "Bolts"), item("2", "Nuts", done = true), item("3", "Tape"))
        val rows = buildStoreTrip(after, hardware(), tickedIds = setOf("2")).needs.groups.single().rows

        assertEquals(order, rows.map { it.title })
        assertEquals(listOf(false, true, false), rows.map { it.bought })
    }

    @Test
    fun `an item bought before the trip is not in it`() {
        val tasks = listOf(item("1", "Bolts", done = true), item("2", "Nuts"))

        val rows = buildStoreTrip(tasks, hardware()).needs.groups.single().rows

        assertEquals(listOf("Nuts"), rows.map { it.title })
    }

    @Test
    fun `a wish ticked inside the opened Wishes section stays too`() {
        val tasks = listOf(item("w", "Router", kind = PurchaseKind.WISH, done = true))

        assertEquals(1, buildStoreTrip(tasks, hardware(), tickedIds = setOf("w")).wishes.rowCount)
        assertEquals(0, buildStoreTrip(tasks, hardware()).wishes.rowCount)
    }

    // ---- the quiet lines

    @Test
    fun `the waiting ticks line counts them`() {
        assertNull(queuedTicksLine(0))
        assertEquals("1 tick waiting to send", queuedTicksLine(1))
        assertEquals("3 ticks waiting to send", queuedTicksLine(3))
    }

    @Test
    fun `the saved list line says offline only when the phone is offline`() {
        assertEquals("Offline. Showing the list from 14:05.", cachedListLine("14:05", offline = true))
        assertEquals("Couldn't update. Showing the list from 14:05.", cachedListLine("14:05", offline = false))
        assertEquals("Offline. Showing the list from 2:05 p.m.", cachedListLine("2:05 p.m.", offline = true))
    }
}
