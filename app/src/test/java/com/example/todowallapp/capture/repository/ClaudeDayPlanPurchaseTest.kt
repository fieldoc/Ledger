package com.example.todowallapp.capture.repository

import com.example.todowallapp.data.model.PurchaseCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** What the day plan prompt says about purchases, and that it says it once, in the system prompt. */
class ClaudeDayPlanPurchaseTest {

    private val date = LocalDate.parse("2026-12-12")
    private val context = "Things to buy: Hardware 4, Groceries/Health 2, Unsorted 3.\nOn order: 2."

    private fun prompt(
        purchaseContext: String? = null,
        tasks: List<ExistingTaskRef> = emptyList()
    ) = createDayPlanClaudePrompt(
        rawTranscription = "plan my day",
        existingEvents = emptyList(),
        existingTasks = tasks,
        targetDate = date,
        currentTime = LocalTime.of(8, 0),
        purchaseContext = purchaseContext
    )

    private fun String.occurrences(part: String) = windowed(part.length).count { it == part }

    @Test
    fun `the block and the rules appear once in the system prompt when given`() {
        val system = prompt(context).systemInstruction
        assertEquals(1, system.occurrences("PURCHASES:"))
        assertEquals(1, system.occurrences(context))
        assertTrue(system, system.contains("Never schedule a purchase as its own block."))
        assertTrue(system, system.contains("\"Store run: <categories>\""))
        assertTrue(system, system.contains("category ERRAND, 30 to 60 minutes"))
        assertTrue(system, system.contains("A task waiting only on ordered parts is held up."))
        assertTrue(system, system.contains("unless the user asks for it by name"))
        assertTrue(system, system.contains("the parts are on order"))
        assertTrue(system, system.contains("If the user asks for a store run, plan one"))
    }

    @Test
    fun `the purchase text is in the system prompt and not in the request`() {
        val p = prompt(context)
        assertFalse(p.userContent, p.userContent.contains("PURCHASES:"))
        assertFalse(p.userContent, p.userContent.contains("Things to buy"))
    }

    @Test
    fun `with no context nothing about purchases is added`() {
        val without = prompt(null)
        assertFalse(without.systemInstruction.contains("PURCHASES"))
        assertFalse(without.systemInstruction.contains("Store run"))
        assertEquals(without.systemInstruction, prompt("   ").systemInstruction)
        // The old prompt, byte for byte, apart from the new section.
        val with = prompt(context).systemInstruction
        assertTrue(with.length > without.systemInstruction.length)
        assertEquals(
            without.systemInstruction,
            with.replace(Regex("\nPURCHASES:.*?(?=\nCLARIFYING QUESTION:)", RegexOption.DOT_MATCHES_ALL), "")
        )
    }

    @Test
    fun `the same inputs give the same system prompt every time, so the cache holds`() {
        assertEquals(prompt(context).systemInstruction, prompt(context).systemInstruction)
    }

    @Test
    fun `a task that waits on parts gets a short marker on its line`() {
        val tasks = listOf(
            ExistingTaskRef("pads", "Replace front pads", "car", "Car repair", waitingOn = PurchaseCount(2, 1)),
            ExistingTaskRef("oil", "Change oil", "car", "Car repair", waitingOn = PurchaseCount(3, 0)),
            ExistingTaskRef("shelf", "Hang shelf", "home", "Home", waitingOn = PurchaseCount(0, 2)),
            ExistingTaskRef("bank", "Call the bank", "errands", "Errands")
        )
        val user = prompt(context, tasks).userContent
        assertTrue(user, user.contains("- Replace front pads [id=pads, listId=car] (list: Car repair) [waiting on parts: 2 to buy, 1 ordered]"))
        assertTrue(user, user.contains("- Change oil [id=oil, listId=car] (list: Car repair) [waiting on parts: 3 to buy]"))
        assertTrue(user, user.contains("- Hang shelf [id=shelf, listId=home] (list: Home) [waiting on parts: 2 ordered]"))
        assertTrue(user, user.contains("- Call the bank [id=bank, listId=errands] (list: Errands)"))
        assertFalse(user, user.contains("(list: Errands) [waiting"))
    }

    @Test
    fun `an empty count gives no marker`() {
        assertEquals(null, waitingOnPartsMarker(PurchaseCount(0, 0)))
    }
}
