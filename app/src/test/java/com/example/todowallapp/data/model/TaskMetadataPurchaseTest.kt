package com.example.todowallapp.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskMetadataPurchaseTest {

    private fun roundTrip(purchase: PurchaseInfo, notes: String? = null): DecodedMetadata {
        val encoded = TaskMetadata.encode(notes, null, TaskPriority.NORMAL, purchase = purchase)
        return TaskMetadata.decode(encoded)
    }

    // ── encode format ───────────────────────────────────────────────────────

    @Test
    fun `encode writes each purchase tag in the documented form`() {
        assertEquals(
            "||FOR:list:L1:Car repair||",
            TaskMetadata.encode(null, null, TaskPriority.NORMAL,
                purchase = PurchaseInfo(link = PurchaseLink.ToList("L1", "Car repair")))
        )
        assertEquals(
            "||FOR:task:L1:T9:Replace front pads||",
            TaskMetadata.encode(null, null, TaskPriority.NORMAL,
                purchase = PurchaseInfo(link = PurchaseLink.ToTask("L1", "T9", "Replace front pads")))
        )
        assertEquals("||CAT:Groceries/Health||",
            TaskMetadata.encode(null, null, TaskPriority.NORMAL,
                purchase = PurchaseInfo(category = "Groceries/Health")))
        assertEquals("||KIND:wish||",
            TaskMetadata.encode(null, null, TaskPriority.NORMAL,
                purchase = PurchaseInfo(kind = PurchaseKind.WISH)))
        assertEquals("||STATE:ordered||",
            TaskMetadata.encode(null, null, TaskPriority.NORMAL,
                purchase = PurchaseInfo(ordered = true)))
        assertEquals("||QTY:1||",
            TaskMetadata.encode(null, null, TaskPriority.NORMAL,
                purchase = PurchaseInfo(quantity = 1)))
        assertEquals("||QTY:4||",
            TaskMetadata.encode(null, null, TaskPriority.NORMAL,
                purchase = PurchaseInfo(quantity = 4)))
        assertEquals("||PROCESSED:1||",
            TaskMetadata.encode(null, null, TaskPriority.NORMAL,
                purchase = PurchaseInfo(processed = true)))
        assertEquals("||MANUAL:1||",
            TaskMetadata.encode(null, null, TaskPriority.NORMAL,
                purchase = PurchaseInfo(manuallySet = true)))
    }

    @Test
    fun `encode writes nothing for need, not ordered and a quantity below one`() {
        val purchase = PurchaseInfo(kind = PurchaseKind.NEED, ordered = false, quantity = 0)
        assertEquals("notes", TaskMetadata.encode("notes", null, TaskPriority.NORMAL, purchase = purchase))
    }

    @Test
    fun `encode with null or EMPTY purchase writes exactly what it wrote before`() {
        val rule = RecurrenceRule(RecurrenceFrequency.WEEKLY, 1, "SUNDAY")
        val before = "||RECUR:weekly:1:SUNDAY||||PRIORITY:high||||PREFERRED:morning||my notes"
        assertEquals(before, TaskMetadata.encode("my notes", rule, TaskPriority.HIGH, "morning"))
        assertEquals(before, TaskMetadata.encode("my notes", rule, TaskPriority.HIGH, "morning", null))
        assertEquals(
            before,
            TaskMetadata.encode("my notes", rule, TaskPriority.HIGH, "morning", PurchaseInfo.EMPTY)
        )
        assertEquals("", TaskMetadata.encode(null, null, TaskPriority.NORMAL, null, PurchaseInfo.EMPTY))
    }

    @Test
    fun `encode puts purchase tags after the existing tags and before the user notes`() {
        val rule = RecurrenceRule(RecurrenceFrequency.DAILY, 1, null)
        val result = TaskMetadata.encode(
            "my notes", rule, TaskPriority.MEDIUM, "evening",
            PurchaseInfo(category = "Hardware", ordered = true)
        )
        assertEquals(
            "||RECUR:daily:1:||||PRIORITY:medium||||PREFERRED:evening||||CAT:Hardware||||STATE:ordered||my notes",
            result
        )
    }

    @Test
    fun `encode replaces a pipe in the title or category so the tag stays whole`() {
        val purchase = PurchaseInfo(
            link = PurchaseLink.ToList("L1", "Car | truck"),
            category = "A|B"
        )
        val decoded = roundTrip(purchase, "notes")
        assertEquals(PurchaseLink.ToList("L1", "Car   truck"), decoded.purchase.link)
        assertEquals("A B", decoded.purchase.category)
        assertEquals("notes", decoded.cleanNotes)
    }

    // ── round trip ──────────────────────────────────────────────────────────

    @Test
    fun `each field round trips alone`() {
        val cases = listOf(
            PurchaseInfo(link = PurchaseLink.ToList("L1", "Car repair")),
            PurchaseInfo(link = PurchaseLink.ToTask("L1", "T9", "Replace front pads")),
            PurchaseInfo(category = "Groceries/Health"),
            PurchaseInfo(kind = PurchaseKind.WISH),
            PurchaseInfo(ordered = true),
            PurchaseInfo(quantity = 1),
            PurchaseInfo(quantity = 12),
            PurchaseInfo(processed = true),
            PurchaseInfo(manuallySet = true)
        )
        for (purchase in cases) {
            val decoded = roundTrip(purchase)
            assertEquals(purchase, decoded.purchase)
            assertNull(decoded.cleanNotes)
        }
    }

    @Test
    fun `all fields round trip together with user notes`() {
        val purchase = PurchaseInfo(
            link = PurchaseLink.ToTask("L1", "T9", "Replace front pads"),
            category = "Hardware",
            kind = PurchaseKind.WISH,
            ordered = true,
            quantity = 2,
            processed = true,
            manuallySet = true
        )
        val decoded = roundTrip(purchase, "M8 x 1.25, 30 mm long")
        assertEquals(purchase, decoded.purchase)
        assertEquals("M8 x 1.25, 30 mm long", decoded.cleanNotes)
    }

    @Test
    fun `purchase tags mix with recurrence priority and preferred time`() {
        val rule = RecurrenceRule(RecurrenceFrequency.MONTHLY, 1, "15")
        val purchase = PurchaseInfo(category = "Hardware", quantity = 3, ordered = true)
        val encoded = TaskMetadata.encode("note", rule, TaskPriority.HIGH, "morning", purchase)
        val decoded = TaskMetadata.decode(encoded)
        assertEquals(rule, decoded.recurrenceRule)
        assertEquals(TaskPriority.HIGH, decoded.priority)
        assertEquals("morning", decoded.preferredTime)
        assertEquals(purchase, decoded.purchase)
        assertEquals("note", decoded.cleanNotes)
    }

    @Test
    fun `tags decode in any order`() {
        val decoded = TaskMetadata.decode(
            "||QTY:2||||PRIORITY:high||||CAT:Hardware||||PREFERRED:evening||||STATE:ordered||" +
                "||RECUR:daily:1:||||KIND:wish||words"
        )
        assertEquals(TaskPriority.HIGH, decoded.priority)
        assertEquals("evening", decoded.preferredTime)
        assertEquals(RecurrenceFrequency.DAILY, decoded.recurrenceRule?.frequency)
        assertEquals(
            PurchaseInfo(category = "Hardware", kind = PurchaseKind.WISH, ordered = true, quantity = 2),
            decoded.purchase
        )
        assertEquals("words", decoded.cleanNotes)
    }

    @Test
    fun `a link title with colons survives`() {
        val list = PurchaseLink.ToList("L1", "Car: front brakes: pads")
        val task = PurchaseLink.ToTask("L1", "T9", "Fix: this: now")
        assertEquals(list, roundTrip(PurchaseInfo(link = list)).purchase.link)
        assertEquals(task, roundTrip(PurchaseInfo(link = task)).purchase.link)
    }

    @Test
    fun `a link with an empty title still decodes`() {
        val decoded = TaskMetadata.decode("||FOR:list:L1:||||FOR:task:L1:T2:||")
        // The second FOR replaces the first, as with any repeated tag
        assertEquals(PurchaseLink.ToTask("L1", "T2", ""), decoded.purchase.link)
    }

    // ── decode edge cases ───────────────────────────────────────────────────

    @Test
    fun `decode with no tags gives EMPTY`() {
        assertEquals(PurchaseInfo.EMPTY, TaskMetadata.decode("just notes").purchase)
        assertEquals(PurchaseInfo.EMPTY, TaskMetadata.decode(null).purchase)
        assertEquals(PurchaseInfo.EMPTY, TaskMetadata.decode("").purchase)
        assertEquals(PurchaseInfo.EMPTY, TaskMetadata.decode("||PRIORITY:high||x").purchase)
    }

    @Test
    fun `decode reads purchase values case-insensitively`() {
        val decoded = TaskMetadata.decode(
            "||KIND:WISH||||STATE:Ordered||||FOR:LIST:L1:Car||||FOR:Task:L1:T2:Pads||"
        )
        assertEquals(PurchaseKind.WISH, decoded.purchase.kind)
        assertTrue(decoded.purchase.ordered)
        // The second FOR wins; ids and titles keep their case
        assertEquals(PurchaseLink.ToTask("L1", "T2", "Pads"), decoded.purchase.link)
    }

    @Test
    fun `malformed purchase tags are dropped from the notes and change nothing`() {
        val malformed = listOf(
            "||FOR:||", "||FOR:list||", "||FOR:list:||", "||FOR:task:L1||", "||FOR:task:L1:||",
            "||FOR:shelf:L1:x||", "||CAT:||", "||CAT:   ||", "||KIND:maybe||", "||KIND:||",
            "||STATE:||", "||STATE:lost||", "||QTY:||", "||QTY:abc||", "||QTY:0||", "||QTY:-3||",
            "||QTY:2.5||", "||PROCESSED:0||", "||PROCESSED:yes||", "||MANUAL:||"
        )
        for (tag in malformed) {
            val decoded = TaskMetadata.decode("${tag}keep me")
            assertEquals(tag, PurchaseInfo.EMPTY, decoded.purchase)
            assertEquals(tag, "keep me", decoded.cleanNotes)
        }
    }

    @Test
    fun `a malformed tag does not disturb a good one`() {
        val decoded = TaskMetadata.decode("||QTY:0||||QTY:5||||KIND:maybe||||KIND:wish||x")
        assertEquals(5, decoded.purchase.quantity)
        assertEquals(PurchaseKind.WISH, decoded.purchase.kind)
        assertEquals("x", decoded.cleanNotes)
    }

    @Test
    fun `KIND need decodes as need`() {
        assertEquals(PurchaseKind.NEED, TaskMetadata.decode("||KIND:need||").purchase.kind)
    }

    @Test
    fun `unknown non-purchase tags are still left in the notes`() {
        val decoded = TaskMetadata.decode("||CAT:Hardware||||COLOUR:red||||FUTURE:1||text")
        assertEquals("Hardware", decoded.purchase.category)
        assertEquals("||COLOUR:red||||FUTURE:1||text", decoded.cleanNotes)
    }

    @Test
    fun `purchase tags only decode from the front or middle without touching user text`() {
        val decoded = TaskMetadata.decode("||CAT:Hardware||line one\nline two")
        assertEquals("line one\nline two", decoded.cleanNotes)
        assertFalse(decoded.purchase.ordered)
    }
}
