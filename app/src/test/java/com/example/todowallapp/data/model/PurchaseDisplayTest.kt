package com.example.todowallapp.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PurchaseDisplayTest {

    private fun item(
        purchase: PurchaseInfo = PurchaseInfo(),
        notes: String? = null,
        done: Boolean = false
    ) = Task(id = "t", title = "Brake pads", isCompleted = done, cleanNotes = notes, purchase = purchase)

    @Test
    fun `a quantity above one follows the title`() {
        assertEquals("Brake pads × 2", purchaseTitleText("Brake pads", 2))
    }

    @Test
    fun `no quantity and a quantity of one add nothing`() {
        assertEquals("Brake pads", purchaseTitleText("Brake pads", null))
        assertEquals("Brake pads", purchaseTitleText("Brake pads", 1))
    }

    @Test
    fun `an item not yet sorted shows nothing extra`() {
        assertNull(purchaseSupportingText(item()))
        assertNull(purchaseSupportingText(item(PurchaseInfo(processed = false, category = "  "))))
    }

    @Test
    fun `the category shows as the quiet line`() {
        assertEquals("Hardware", purchaseSupportingText(item(PurchaseInfo(category = "Hardware", processed = true))))
    }

    @Test
    fun `an ordered item says Ordered after its category and before its spec`() {
        val task = item(PurchaseInfo(category = "Hardware", ordered = true), notes = "M8 x 1.25, 30 mm")
        assertEquals("Hardware · Ordered · M8 x 1.25, 30 mm", purchaseSupportingText(task))
    }

    @Test
    fun `an ordered item with no category just says Ordered`() {
        assertEquals("Ordered", purchaseSupportingText(item(PurchaseInfo(ordered = true))))
    }

    @Test
    fun `a bought item keeps its category but not Ordered or its spec`() {
        val task = item(PurchaseInfo(category = "Hardware", ordered = true), notes = "M8", done = true)
        assertEquals("Hardware", purchaseSupportingText(task))
    }

    @Test
    fun `marking ordered writes the tag and keeps every other tag and the notes`() {
        val link = PurchaseLink.ToTask("car", "pads", "Replace front pads")
        val task = Task(
            id = "t",
            title = "Brake cleaner",
            priority = TaskPriority.HIGH,
            preferredTime = "morning",
            cleanNotes = "the spray kind",
            purchase = PurchaseInfo(
                link = link,
                category = "Hardware",
                kind = PurchaseKind.WISH,
                quantity = 3,
                processed = true,
                manuallySet = false
            )
        )

        val decoded = TaskMetadata.decode(notesWithPurchaseOrdered(task, ordered = true))

        assertTrue(decoded.purchase.ordered)
        assertEquals(task.purchase.copy(ordered = true), decoded.purchase)
        assertEquals(TaskPriority.HIGH, decoded.priority)
        assertEquals("morning", decoded.preferredTime)
        assertEquals("the spray kind", decoded.cleanNotes)
    }

    @Test
    fun `marking ordered does not set the manually set flag and unmarking clears the tag`() {
        val task = item(PurchaseInfo(ordered = true, processed = true))

        val decoded = TaskMetadata.decode(notesWithPurchaseOrdered(task, ordered = false))

        assertFalse(decoded.purchase.ordered)
        assertFalse(decoded.purchase.manuallySet)
        assertTrue(decoded.purchase.processed)
    }
}
