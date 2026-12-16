package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.data.model.PurchaseLink
import com.example.todowallapp.data.model.RecurrenceFrequency
import com.example.todowallapp.data.model.RecurrenceRule
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskMetadata
import com.example.todowallapp.data.model.TaskPriority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PurchaseEditTest {

    private val car = PurchaseLink.ToList("car", "Car repair")
    private val pads = PurchaseLink.ToTask("car", "t1", "Replace front pads")

    private fun info(
        category: String? = "Hardware",
        link: PurchaseLink? = null,
        kind: PurchaseKind = PurchaseKind.NEED,
        quantity: Int? = null,
        manuallySet: Boolean = false,
        ordered: Boolean = false,
        processed: Boolean = false
    ) = PurchaseInfo(
        link = link,
        category = category,
        kind = kind,
        ordered = ordered,
        quantity = quantity,
        processed = processed,
        manuallySet = manuallySet
    )

    // ---- the manually-set rule

    @Test
    fun `a different category sets the flag`() {
        val result = purchaseAfterEdit(info("Hardware"), info("Plumbing"))
        assertTrue(result.manuallySet)
        assertEquals("Plumbing", result.category)
    }

    @Test
    fun `the same category in another case or with other spaces does not set the flag`() {
        assertFalse(purchaseAfterEdit(info("Groceries / Health"), info("groceries/health")).manuallySet)
        assertFalse(purchaseAfterEdit(info("Hardware"), info(" HARDWARE ")).manuallySet)
    }

    @Test
    fun `clearing the category sets the flag and adding one to an item with none does too`() {
        assertTrue(purchaseAfterEdit(info("Hardware"), info(null)).manuallySet)
        assertTrue(purchaseAfterEdit(info(null), info("Hardware")).manuallySet)
    }

    @Test
    fun `no category before and a blank one after is no change`() {
        assertFalse(purchaseAfterEdit(info(null), info("  ")).manuallySet)
    }

    @Test
    fun `adding a link sets the flag`() {
        assertTrue(purchaseAfterEdit(info(link = null), info(link = car)).manuallySet)
    }

    @Test
    fun `removing a link sets the flag`() {
        assertTrue(purchaseAfterEdit(info(link = car), info(link = null)).manuallySet)
    }

    @Test
    fun `a different task in the same list sets the flag`() {
        val other = PurchaseLink.ToTask("car", "t2", "Bleed brakes")
        assertTrue(purchaseAfterEdit(info(link = pads), info(link = other)).manuallySet)
    }

    @Test
    fun `a whole list changed to one of its tasks, or the reverse, sets the flag`() {
        assertTrue(purchaseAfterEdit(info(link = car), info(link = pads)).manuallySet)
        assertTrue(purchaseAfterEdit(info(link = pads), info(link = car)).manuallySet)
    }

    @Test
    fun `a different list sets the flag`() {
        val shed = PurchaseLink.ToList("shed", "Shed")
        assertTrue(purchaseAfterEdit(info(link = car), info(link = shed)).manuallySet)
    }

    @Test
    fun `the same link with a renamed title does not set the flag`() {
        val renamedList = PurchaseLink.ToList("car", "Car work")
        assertFalse(purchaseAfterEdit(info(link = car), info(link = renamedList)).manuallySet)
        val renamedTask = PurchaseLink.ToTask("car", "t1", "Fit new pads")
        assertFalse(purchaseAfterEdit(info(link = pads), info(link = renamedTask)).manuallySet)
    }

    @Test
    fun `changing only need or wish does not set the flag`() {
        val result = purchaseAfterEdit(info(link = car), info(link = car, kind = PurchaseKind.WISH))
        assertFalse(result.manuallySet)
        assertEquals(PurchaseKind.WISH, result.kind)
    }

    @Test
    fun `changing only the quantity does not set the flag`() {
        val result = purchaseAfterEdit(info(link = car, quantity = 2), info(link = car, quantity = 5))
        assertFalse(result.manuallySet)
        assertEquals(5, result.quantity)
    }

    @Test
    fun `a flag that was already set stays set whatever the edit`() {
        val before = info(link = car, manuallySet = true)
        assertTrue(purchaseAfterEdit(before, before).manuallySet)
        assertTrue(purchaseAfterEdit(before, before.copy(quantity = 3)).manuallySet)
        assertTrue(purchaseAfterEdit(before, before.copy(category = "Plumbing", link = null)).manuallySet)
        // Even if the edit comes in with the flag off, as the sheet's own copy would.
        assertTrue(purchaseAfterEdit(before, before.copy(manuallySet = false)).manuallySet)
    }

    @Test
    fun `an edit cannot turn the flag on by itself`() {
        assertFalse(purchaseAfterEdit(info(), info(manuallySet = true)).manuallySet)
    }

    @Test
    fun `ordered and processed stay as they were`() {
        val before = info(ordered = true, processed = true)
        val result = purchaseAfterEdit(before, info(category = "Plumbing", ordered = false, processed = false))
        assertTrue(result.ordered)
        assertTrue(result.processed)
    }

    @Test
    fun `a quantity of 1 is saved as no quantity`() {
        assertNull(purchaseAfterEdit(info(quantity = 4), info(quantity = 1)).quantity)
        assertEquals(2, purchaseAfterEdit(info(), info(quantity = 2)).quantity)
    }

    @Test
    fun `the category is trimmed when saved`() {
        assertEquals("Plumbing", purchaseAfterEdit(info(), info(" Plumbing ")).category)
    }

    // ---- the notes written for a save

    private fun task(purchase: PurchaseInfo, notes: String? = "M8 x 1.25, 30 mm") = Task(
        id = "p1",
        title = "Brake pads",
        cleanNotes = notes,
        recurrenceRule = RecurrenceRule(RecurrenceFrequency.WEEKLY, 2, null),
        priority = TaskPriority.HIGH,
        preferredTime = "morning",
        purchase = purchase
    )

    @Test
    fun `saved notes read back as the edited purchase with every other tag kept`() {
        val before = task(info(category = "Hardware", link = car, ordered = true, processed = true, quantity = 2))
        val edited = info(category = "Plumbing", link = pads, kind = PurchaseKind.WISH, quantity = 4)

        val decoded = TaskMetadata.decode(notesWithPurchaseDetails(before, edited))

        assertEquals(
            PurchaseInfo(
                link = pads,
                category = "Plumbing",
                kind = PurchaseKind.WISH,
                ordered = true,
                quantity = 4,
                processed = true,
                manuallySet = true
            ),
            decoded.purchase
        )
        assertEquals("M8 x 1.25, 30 mm", decoded.cleanNotes)
        assertEquals(before.recurrenceRule, decoded.recurrenceRule)
        assertEquals(TaskPriority.HIGH, decoded.priority)
        assertEquals("morning", decoded.preferredTime)
    }

    @Test
    fun `a quantity of 1 and no category write no tags for them`() {
        val before = task(info(category = "Hardware", quantity = 3))
        val raw = notesWithPurchaseDetails(before, info(category = null, quantity = 1))

        assertFalse(raw.contains("QTY"))
        assertFalse(raw.contains("CAT"))
        val decoded = TaskMetadata.decode(raw).purchase
        assertNull(decoded.quantity)
        assertNull(decoded.category)
        // Dropping the category is a change by hand.
        assertTrue(decoded.manuallySet)
    }

    @Test
    fun `an edit of only the quantity writes no manual flag`() {
        val before = task(info(category = "Hardware", link = car))
        val raw = notesWithPurchaseDetails(before, info(category = "Hardware", link = car, quantity = 3))

        assertFalse(raw.contains("MANUAL"))
        assertEquals(3, TaskMetadata.decode(raw).purchase.quantity)
    }

    @Test
    fun `a flag already in the notes is written back`() {
        val before = task(info(manuallySet = true))
        val raw = notesWithPurchaseDetails(before, info(quantity = 2))
        assertTrue(TaskMetadata.decode(raw).purchase.manuallySet)
    }

    @Test
    fun `an item with no notes of its own round trips`() {
        val before = task(info(), notes = null)
        val decoded = TaskMetadata.decode(notesWithPurchaseDetails(before, info(category = "Plumbing")))
        assertNull(decoded.cleanNotes)
        assertEquals("Plumbing", decoded.purchase.category)
    }

    // ---- the category chips

    private fun item(id: String, category: String?, done: Boolean = false, kind: PurchaseKind = PurchaseKind.NEED) =
        Task(id = id, title = id, isCompleted = done, purchase = info(category = category, kind = kind))

    @Test
    fun `category choices are distinct, as first spelled, and sorted`() {
        val tasks = listOf(
            item("1", "plumbing"),
            item("2", "Hardware"),
            item("3", "Plumbing"),
            item("4", "hardware "),
            item("5", "Groceries / Health"),
            item("6", "groceries/health"),
            item("7", "Auto")
        )
        assertEquals(listOf("Auto", "Groceries / Health", "Hardware", "plumbing"), purchaseCategoryChoices(tasks))
    }

    @Test
    fun `category choices include bought, wish and ordered items and skip blanks`() {
        val tasks = listOf(
            item("1", "Garden", done = true),
            item("2", "Electrical", kind = PurchaseKind.WISH),
            Task(id = "3", title = "x", purchase = info(category = "Paint", ordered = true)),
            item("4", null),
            item("5", "   ")
        )
        assertEquals(listOf("Electrical", "Garden", "Paint"), purchaseCategoryChoices(tasks))
    }

    @Test
    fun `no items give no choices`() {
        assertEquals(emptyList<String>(), purchaseCategoryChoices(emptyList()))
    }

    // ---- typed category and the link line

    @Test
    fun `a typed category matching a choice takes its spelling and a new one is trimmed`() {
        val choices = listOf("Groceries / Health", "Hardware")
        assertEquals("Hardware", categoryFromTypedText(" hardware ", choices))
        assertEquals("Groceries / Health", categoryFromTypedText("groceries/health", choices))
        assertEquals("Paint", categoryFromTypedText(" Paint ", choices))
        assertNull(categoryFromTypedText("   ", choices))
    }

    @Test
    fun `the link line reads None, For a list, or For a task with its list`() {
        assertEquals("None", purchaseLinkSummary(null, null, null))
        assertEquals("For Car repair", purchaseLinkSummary(car, "Car repair", null))
        assertEquals("For Replace front pads (Car repair)", purchaseLinkSummary(pads, "Car repair", "Replace front pads"))
    }

    @Test
    fun `the link line falls back to the saved title when the project is gone`() {
        assertEquals("For Car repair", purchaseLinkSummary(car, null, null))
        assertEquals("For Replace front pads", purchaseLinkSummary(pads, null, null))
        assertEquals("For Replace front pads (Car repair)", purchaseLinkSummary(pads, "Car repair", null))
    }
}
