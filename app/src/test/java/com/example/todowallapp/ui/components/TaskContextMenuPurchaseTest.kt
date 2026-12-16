package com.example.todowallapp.ui.components

import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TaskContextMenuPurchaseTest {

    @Test
    fun `an open purchase offers Mark ordered`() {
        val action = purchaseOrderedMenuAction(Task(id = "1", title = "Pads"))

        assertEquals(MENU_PURCHASE_ORDERED, action.id)
        assertEquals("Mark ordered", action.label)
    }

    @Test
    fun `an ordered purchase offers Not ordered yet`() {
        val action = purchaseOrderedMenuAction(
            Task(id = "1", title = "Pads", purchase = PurchaseInfo(ordered = true))
        )

        assertEquals(MENU_PURCHASE_NOT_ORDERED, action.id)
        assertEquals("Not ordered yet", action.label)
    }

    @Test
    fun `the row is a plain row the encoder can click, not a sub-menu or a delete`() {
        val action = purchaseOrderedMenuAction(Task(id = "1", title = "Pads"))

        assertNull(action.subActions)
        assertFalse(action.isDestructive)
    }
}
