package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PurchaseCaptureTest {

    private fun name(text: String) = detectPurchase(text)?.itemName
    private fun spoken(text: String) = detectPurchase(text)!!

    // Thursday 17 December 2026
    private val thursday = LocalDate.of(2026, 12, 17)
    private fun dated(text: String, today: LocalDate = thursday) = detectPurchase(text, today)!!

    @Test
    fun `a day on the end is the due date and leaves the name and sentence`() {
        val capture = dated("purchase a new base layer on Saturday")
        assertEquals("A new base layer", capture.itemName)
        assertEquals(LocalDate.of(2026, 12, 19), capture.dueDate)
        assertEquals("Purchase a new base layer", capture.sentence)
        val draft = buildPurchaseDraft(capture, emptyList(), "purchase a new base layer on Saturday")
        assertEquals(LocalDate.of(2026, 12, 19), draft.tasks.single().dueDate)
    }

    @Test
    fun `spoken days resolve the way the Claude prompt does`() {
        assertEquals(thursday, dated("buy milk today").dueDate)
        assertEquals(thursday, dated("pick up the cake tonight").dueDate)
        assertEquals(thursday.plusDays(1), dated("pick up my prescription tomorrow").dueDate)
        assertEquals(thursday.plusDays(1), dated("order filters by tomorrow.").dueDate)
        assertEquals(LocalDate.of(2026, 12, 18), dated("buy bread by Friday").dueDate)
        assertEquals(LocalDate.of(2026, 12, 21), dated("buy bread for Monday").dueDate)
        // A bare weekday that is today means next week's.
        assertEquals(LocalDate.of(2026, 12, 24), dated("buy bread Thursday").dueDate)
        assertEquals(LocalDate.of(2026, 12, 19), dated("buy bread this Saturday").dueDate)
        // "Next" skips what is left of this week, but not into the week after.
        assertEquals(LocalDate.of(2026, 12, 26), dated("buy bread next Saturday").dueDate)
        assertEquals(LocalDate.of(2026, 12, 21), dated("buy bread next Monday").dueDate)
        assertEquals(LocalDate.of(2026, 12, 19), dated("buy chains for the weekend").dueDate)
        assertEquals(LocalDate.of(2026, 12, 19), dated("buy chains this weekend").dueDate)
        val sunday = LocalDate.of(2026, 12, 20)
        assertEquals(sunday, dated("buy chains this weekend", sunday).dueDate)
        assertEquals(LocalDate.of(2026, 12, 21), dated("buy chains next Monday", sunday).dueDate)
    }

    @Test
    fun `a day keeps the quantity and the punctuation is tidied`() {
        val capture = dated("Buy 2 brake pads, on Saturday?")
        assertEquals(2, capture.quantity)
        assertEquals("Brake pads", capture.itemName)
        assertEquals("Buy 2 brake pads", capture.sentence)
        assertEquals(LocalDate.of(2026, 12, 19), capture.dueDate)
    }

    @Test
    fun `a day that is not on the end, or is not a day, stays in the name`() {
        val tickets = dated("buy Saturday night tickets")
        assertEquals("Saturday night tickets", tickets.itemName)
        assertNull(tickets.dueDate)
        assertEquals("Bread before Friday", dated("buy bread before Friday").itemName)
        assertEquals("Bread next tomorrow", dated("buy bread next tomorrow").itemName)
        val weekly = dated("buy milk every Saturday")
        assertEquals("Milk every Saturday", weekly.itemName)
        assertNull(weekly.dueDate)
        assertNull(dated("buy brake pads").dueDate)
        // Only a day after the verb is no item, so Claude gets it.
        assertNull(detectPurchase("buy on Saturday", thursday))
    }

    @Test
    fun `each verb starts a purchase`() {
        assertEquals("Brake pads", name("purchase brake pads"))
        assertEquals("Brake pads", name("buy brake pads"))
        assertEquals("Brake pads", name("pick up brake pads"))
        assertEquals("Brake pads", name("order brake pads"))
    }

    @Test
    fun `case and punctuation at either end are ignored`() {
        assertEquals("Brake pads", name("Buy brake pads."))
        assertEquals("Brake pads", name("  BUY brake pads!  "))
        assertEquals("Brake pads", name("\"Order brake pads,\""))
        assertEquals("Brake pads", name("...Pick Up brake pads?"))
    }

    @Test
    fun `leading filler before the verb is allowed`() {
        listOf(
            "I need to buy brake pads",
            "need to buy brake pads",
            "I have to buy brake pads",
            "have to buy brake pads",
            "gotta buy brake pads",
            "got to buy brake pads",
            "remember to buy brake pads",
            "please buy brake pads",
            "Please, buy brake pads",
            "I should buy brake pads",
            "we need to buy brake pads",
            "don't forget to buy brake pads",
            "Don\u2019t forget to buy brake pads",
            "please remember to buy brake pads"
        ).forEach { assertEquals(it, "Brake pads", name(it)) }
    }

    @Test
    fun `the full sentence is kept, tidied, for saving as an ordinary task`() {
        assertEquals("I need to buy brake pads", spoken("i need to buy brake pads.").sentence)
        assertEquals("Buy brake pads", spoken("  buy brake pads. ").sentence)
        assertEquals("Please order the pads", spoken("please order the pads").sentence)
    }

    @Test
    fun `the item name starts with a capital and loses trailing punctuation`() {
        assertEquals("Brake pads", name("buy brake pads."))
        assertEquals("Wd-40", name("buy wd-40!"))
        assertEquals("Milk and eggs", name("buy milk and eggs"))
    }

    @Test
    fun `a whole number at the start of the item is its quantity`() {
        val capture = spoken("buy 2 brake pads")
        assertEquals(2, capture.quantity)
        assertEquals("Brake pads", capture.itemName)
        assertEquals("Buy 2 brake pads", capture.sentence)
    }

    @Test
    fun `number words one to twelve are quantities`() {
        assertEquals(3, spoken("buy three light bulbs").quantity)
        assertEquals("Light bulbs", spoken("buy three light bulbs").itemName)
        assertEquals(12, spoken("pick up twelve bolts").quantity)
        assertEquals(1, spoken("order One filter").quantity)
    }

    @Test
    fun `a dozen, a size or an x in the first word stays in the name`() {
        assertEquals("A dozen eggs", name("buy a dozen eggs"))
        assertNull(spoken("buy a dozen eggs").quantity)
        assertEquals("2x4s", name("buy 2x4s"))
        assertNull(spoken("buy 2x4s").quantity)
        assertEquals("2x4s and screws", name("buy 2x4s and screws"))
        assertEquals("M8 bolts", name("buy M8 bolts"))
        assertNull(spoken("buy M8 bolts").quantity)
        assertEquals("Thirteen eggs", name("buy thirteen eggs"))
    }

    @Test
    fun `zero or a lone number is not a quantity`() {
        assertEquals("0 eggs", name("buy 0 eggs"))
        assertNull(spoken("buy 0 eggs").quantity)
        assertEquals("2", name("buy 2"))
        assertNull(spoken("buy 2").quantity)
    }

    @Test
    fun `one item per capture, nothing is split on and or commas`() {
        val capture = spoken("buy brake pads, rotors and a caliper")
        assertEquals("Brake pads, rotors and a caliper", capture.itemName)
    }

    @Test
    fun `sentences that do not start with the verb are not purchases`() {
        assertNull(detectPurchase("call the buyer"))
        assertNull(detectPurchase("border collie food"))
        assertNull(detectPurchase("buyer beware"))
        assertNull(detectPurchase("ordering supplies"))
        assertNull(detectPurchase("pickup truck needs oil"))
        assertNull(detectPurchase("tomorrow buy milk"))
        assertNull(detectPurchase("call Mom and buy milk"))
        assertNull(detectPurchase("pick the kids up from school"))
        assertNull(detectPurchase("change the oil"))
    }

    @Test
    fun `nothing after the verb is not a purchase`() {
        assertNull(detectPurchase("buy"))
        assertNull(detectPurchase("Buy."))
        assertNull(detectPurchase("pick up"))
        assertNull(detectPurchase("please order"))
        assertNull(detectPurchase("I need to buy ..."))
        assertNull(detectPurchase(""))
        assertNull(detectPurchase("   "))
        assertNull(detectPurchase("please"))
    }

    // ---- the draft ----

    private val purchases = ExistingListRef("p1", "Purchases")
    private val home = ExistingListRef("h1", "Home")

    @Test
    fun `the draft goes to an existing Purchases list, matched without regard to case`() {
        val draft = buildPurchaseDraft(spoken("buy 2 brake pads"), listOf(home, ExistingListRef("p1", " purchases ")), "buy 2 brake pads")
        assertEquals(VoiceIntent.ADD, draft.intent)
        val task = draft.tasks.single()
        assertEquals("Brake pads", task.title)
        assertEquals("p1", task.targetListId)
        assertNull(task.newListName)
        assertNull(task.dueDate)
        assertNull(task.startTime)
        assertEquals(2, task.purchase?.quantity)
        assertEquals("buy 2 brake pads", draft.rawTranscript)
    }

    @Test
    fun `with no Purchases list the draft asks for a new one by that name`() {
        val task = buildPurchaseDraft(spoken("buy milk"), listOf(home), "buy milk").tasks.single()
        assertNull(task.targetListId)
        assertEquals("Purchases", task.newListName)
        assertNotNull(task.purchase)
    }

    // ---- the one rule for on, off and a picked list ----

    private fun draft(enabled: Boolean = true, lists: List<ExistingListRef> = listOf(home, purchases)): ParsedVoiceResponse {
        val base = buildPurchaseDraft(spoken("I need to buy 2 brake pads."), lists, "I need to buy 2 brake pads.")
        return if (enabled) base else base.withPurchaseToggled()
    }

    @Test
    fun `on with no list picked stays a purchase`() {
        val applied = draft().withPurchasesApplied(overrideListId = null, purchasesListId = "p1")
        assertEquals(draft(), applied)
        assertEquals("Brake pads", applied.tasks.single().title)
        assertEquals("p1", applied.tasks.single().targetListId)
    }

    @Test
    fun `on with the Purchases list picked stays a purchase`() {
        val applied = draft().withPurchasesApplied(overrideListId = "p1", purchasesListId = "p1")
        assertNotNull(applied.tasks.single().purchase)
        assertEquals("Brake pads", applied.tasks.single().title)
    }

    @Test
    fun `off becomes an ordinary task with the full sentence and none of the Purchases routing`() {
        val task = draft(enabled = false).withPurchasesApplied(null, "p1").tasks.single()
        assertEquals("I need to buy 2 brake pads", task.title)
        assertNull(task.purchase)
        assertNull(task.targetListId)
        assertNull(task.newListName)
    }

    @Test
    fun `another list picked on the phone makes it an ordinary task even while on`() {
        val task = draft().withPurchasesApplied(overrideListId = "h1", purchasesListId = "p1").tasks.single()
        assertEquals("I need to buy 2 brake pads", task.title)
        assertNull(task.purchase)
        assertNull(task.targetListId)
    }

    @Test
    fun `a list picked while no Purchases list exists makes it an ordinary task`() {
        val withoutList = draft(lists = listOf(home))
        val task = withoutList.withPurchasesApplied(overrideListId = "h1", purchasesListId = null).tasks.single()
        assertNull(task.purchase)
        assertNull(task.newListName)
        assertEquals("I need to buy 2 brake pads", task.title)
    }

    @Test
    fun `a title typed over the item name survives going ordinary`() {
        val typed = draft().let { it.copy(tasks = it.tasks.map { t -> t.copy(title = "Front brake pads") }) }
        val task = typed.withPurchasesApplied(overrideListId = "h1", purchasesListId = "p1").tasks.single()
        assertEquals("Front brake pads", task.title)
    }

    @Test
    fun `drafts without a purchase are returned untouched`() {
        val plain = draft().copy(tasks = draft().tasks.map { it.copy(purchase = null) })
        assertSame(plain, plain.withPurchasesApplied("h1", "p1"))
    }

    @Test
    fun `the toggle flips the switch and does nothing without a purchase`() {
        val on = draft()
        assertTrue(on.visiblePurchase()!!.enabled)
        val off = on.withPurchaseToggled()
        assertFalse(off.visiblePurchase()!!.enabled)
        assertTrue(off.withPurchaseToggled().visiblePurchase()!!.enabled)
        val plain = on.copy(tasks = on.tasks.map { it.copy(purchase = null) })
        assertNull(plain.visiblePurchase())
        assertSame(plain, plain.withPurchaseToggled())
    }

    @Test
    fun `the card shows the sentence once switched off and the quantity only while on`() {
        val on = draft().tasks.single()
        assertEquals("Brake pads", on.purchaseDraftTitle())
        assertEquals("Quantity 2", on.purchaseQuantityNote())
        val off = draft(enabled = false).tasks.single()
        assertEquals("I need to buy 2 brake pads", off.purchaseDraftTitle())
        assertNull(off.purchaseQuantityNote())
    }

    @Test
    fun `focus key ignores the switch so toggling leaves focus on the row`() {
        assertEquals(draft().tasksIgnoringPurchaseSwitch(), draft(enabled = false).tasksIgnoringPurchaseSwitch())
    }
}
