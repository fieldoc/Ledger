package com.example.todowallapp.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PurchaseTest {

    // ── purchase state ──────────────────────────────────────────────────────

    @Test
    fun `an open task without the ordered mark is not bought`() {
        val task = Task(id = "1", title = "Brake cleaner")
        assertEquals(PurchaseState.NOT_BOUGHT, task.purchaseState())
    }

    @Test
    fun `an open task with the ordered mark is ordered`() {
        val task = Task(id = "1", title = "Brake cleaner", purchase = PurchaseInfo(ordered = true))
        assertEquals(PurchaseState.ORDERED, task.purchaseState())
    }

    @Test
    fun `a completed task is bought, ordered mark or not`() {
        assertEquals(
            PurchaseState.BOUGHT,
            Task(id = "1", title = "x", isCompleted = true).purchaseState()
        )
        assertEquals(
            PurchaseState.BOUGHT,
            Task(id = "1", title = "x", isCompleted = true, purchase = PurchaseInfo(ordered = true))
                .purchaseState()
        )
    }

    // ── Purchases list name ─────────────────────────────────────────────────

    @Test
    fun `the Purchases list name matches ignoring case and surrounding spaces`() {
        assertTrue(isPurchasesListTitle("Purchases"))
        assertTrue(isPurchasesListTitle("purchases"))
        assertTrue(isPurchasesListTitle("PURCHASES"))
        assertTrue(isPurchasesListTitle("  Purchases \n"))
        assertTrue(TaskList(id = "a", title = " purchases ").isPurchasesList())
    }

    @Test
    fun `other names do not match the Purchases list`() {
        assertFalse(isPurchasesListTitle(null))
        assertFalse(isPurchasesListTitle(""))
        assertFalse(isPurchasesListTitle("Purchase"))
        assertFalse(isPurchasesListTitle("My Purchases"))
        assertFalse(isPurchasesListTitle("Pur chases"))
        assertFalse(TaskList(id = "a", title = "Shopping").isPurchasesList())
    }

    @Test
    fun `the list name constant is Purchases`() {
        assertEquals("Purchases", PURCHASES_LIST_TITLE)
    }

    @Test
    fun `a new PurchaseInfo is a need that is not ordered`() {
        val info = PurchaseInfo()
        assertEquals(PurchaseKind.NEED, info.kind)
        assertFalse(info.ordered)
        assertEquals(PurchaseInfo.EMPTY, info)
    }

    // ── Ledger log list name ────────────────────────────────────────────────

    @Test
    fun `the Ledger log list name matches ignoring case and surrounding spaces`() {
        assertTrue(isLedgerLogListTitle("Ledger log"))
        assertTrue(isLedgerLogListTitle("ledger LOG "))
        assertTrue(isLedgerLogListTitle("  LEDGER LOG\n"))
        assertTrue(TaskList(id = "a", title = " ledger log ").isLedgerLogList())
        assertEquals("Ledger log", LEDGER_LOG_LIST_TITLE)
    }

    @Test
    fun `other names do not match the Ledger log list`() {
        assertFalse(isLedgerLogListTitle(null))
        assertFalse(isLedgerLogListTitle(""))
        assertFalse(isLedgerLogListTitle("Ledger"))
        assertFalse(isLedgerLogListTitle("Ledger logs"))
        assertFalse(isLedgerLogListTitle("My Ledger log"))
        assertFalse(isLedgerLogListTitle("Ledgerlog"))
        assertFalse(TaskList(id = "a", title = "Purchases").isLedgerLogList())
    }

    @Test
    fun `the list filter drops a list called ledger LOG with a trailing space and keeps the rest`() {
        val lists = listOf(
            TaskList("home", "Home"),
            TaskList("log", "ledger LOG "),
            TaskList("purchases", "Purchases"),
            TaskList("ledger", "Ledger")
        )

        assertEquals(listOf("home", "purchases", "ledger"), lists.withoutLedgerLog().map { it.id })
        assertEquals(emptyList<TaskList>(), emptyList<TaskList>().withoutLedgerLog())
    }
}
