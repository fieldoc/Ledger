package com.example.todowallapp.capture

import com.example.todowallapp.capture.DraftDestination.Calendar
import com.example.todowallapp.capture.DraftDestination.ExistingList
import com.example.todowallapp.capture.DraftDestination.NewList
import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.NewListOffer
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.ParsedVoiceTaskItem
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class DraftDestinationsTest {

    private val home = TaskListWithTasks(TaskList("home", "Home"))
    private val errands = TaskListWithTasks(
        TaskList("errands", "Errands"),
        listOf(Task(id = "groceries", title = "Go to grocery store"))
    )
    private val lists = listOf(home, errands)

    private fun item(
        title: String,
        targetListId: String? = null,
        newListName: String? = null,
        parentTaskId: String? = null,
        sharedParentName: String? = null,
        startTime: LocalTime? = null,
        suggested: String? = null,
    ) = ParsedVoiceTaskItem(
        title = title,
        dueDate = null,
        preferredTime = null,
        targetListId = targetListId,
        newListName = newListName,
        parentTaskId = parentTaskId,
        confidence = 1f,
        duplicateOf = null,
        sharedParentName = sharedParentName,
        startTime = startTime,
        suggestedListName = suggested,
    )

    private fun draft(
        vararg items: ParsedVoiceTaskItem,
        intent: VoiceIntent = VoiceIntent.ADD,
        offer: NewListOffer? = null,
    ) = ParsedVoiceResponse(intent, items.toList(), clarification = null, rawTranscript = "", newListOffer = offer)

    @Test
    fun `claude's list, a new list, and the first list as the fallback`() {
        val result = draftDestinations(
            draft(item("Buy milk", targetListId = "errands"), item("Pack tent", newListName = "Camping"), item("Call mum")),
            lists, calendarAvailable = true
        )
        assertEquals(ExistingList("errands", "Errands"), result[0])
        assertEquals(NewList("Camping"), result[1])
        assertEquals(ExistingList("home", "Home"), result[2])
    }

    @Test
    fun `a picked list wins over claude's, but not over the calendar`() {
        val result = draftDestinations(
            draft(item("Buy milk", targetListId = "errands"), item("Drinks", startTime = LocalTime.of(17, 0))),
            lists, calendarAvailable = true, overrideListId = "home"
        )
        assertEquals(ExistingList("home", "Home"), result[0])
        assertEquals(Calendar, result[1])
    }

    @Test
    fun `a timed item without calendar access goes to a list`() {
        val result = draftDestinations(
            draft(item("Drinks", startTime = LocalTime.of(17, 0))), lists, calendarAvailable = false
        )
        assertEquals(ExistingList("home", "Home"), result[0])
    }

    @Test
    fun `the new list offer counts only while it is on`() {
        val on = draft(item("Pack tent", suggested = "Camping"), item("Buy stove", suggested = "Camping"),
            offer = NewListOffer("Camping", enabled = true))
        assertEquals(NewList("Camping"), draftDestinations(on, lists, true)[0])
        val off = on.copy(newListOffer = NewListOffer("Camping", enabled = false))
        assertEquals(ExistingList("home", "Home"), draftDestinations(off, lists, true)[0])
    }

    @Test
    fun `a subtask goes to its open parent's list, even with a list picked`() {
        val result = draftDestinations(
            draft(item("Buy bananas", sharedParentName = "Go to grocery store")),
            lists, calendarAvailable = true, overrideListId = "home"
        )
        assertEquals(ExistingList("errands", "Errands"), result[0])
    }

    @Test
    fun `a child follows its parent from the same draft`() {
        val result = draftDestinations(
            draft(item("Renovation", targetListId = "errands"), item("Buy paint", sharedParentName = "Renovation")),
            lists, calendarAvailable = true
        )
        assertEquals(ExistingList("errands", "Errands"), result[1])
    }

    @Test
    fun `commands on existing tasks show no destination`() {
        assertTrue(draftDestinations(draft(item("Buy milk"), intent = VoiceIntent.DELETE), lists, true).isEmpty())
    }

    @Test
    fun `the line names each place once and leaves out the calendar`() {
        assertEquals("Goes to Home", draftDestinationLine(mapOf(0 to ExistingList("home", "Home"), 1 to Calendar)))
        assertEquals(
            "Goes to Home and a new list, Camping",
            draftDestinationLine(mapOf(0 to ExistingList("home", "Home"), 1 to NewList("Camping"), 2 to ExistingList("home", "Home")))
        )
        assertNull(draftDestinationLine(mapOf(0 to Calendar)))
    }

    // ---- spoken purchases ----

    private val purchasesList = TaskListWithTasks(TaskList("purchases", "Purchases"))
    private val withPurchases = listOf(home, errands, purchasesList)

    private fun purchaseDraft(
        existing: Boolean,
        enabled: Boolean = true,
    ): ParsedVoiceResponse {
        val capture = detectPurchase("I need to buy 2 brake pads")!!.copy(enabled = enabled)
        val refs = if (existing) listOf(ExistingListRef("purchases", "Purchases")) else emptyList()
        return buildPurchaseDraft(capture, refs, "I need to buy 2 brake pads")
    }

    @Test
    fun `a purchase that is on goes to the Purchases list`() {
        val result = draftDestinations(purchaseDraft(existing = true), withPurchases, calendarAvailable = true)
        assertEquals(ExistingList("purchases", "Purchases"), result[0])
        assertEquals("Goes to Purchases", draftDestinationLine(result))
    }

    @Test
    fun `a purchase that is on with no Purchases list goes to a new list called Purchases`() {
        val result = draftDestinations(purchaseDraft(existing = false), lists, calendarAvailable = true)
        assertEquals(NewList("Purchases"), result[0])
        assertEquals("Goes to a new list, Purchases", draftDestinationLine(result))
    }

    @Test
    fun `a purchase that is switched off goes where an ordinary task would`() {
        val result = draftDestinations(
            purchaseDraft(existing = true, enabled = false), withPurchases, calendarAvailable = true
        )
        assertEquals(ExistingList("home", "Home"), result[0])
        assertEquals("Goes to Home", draftDestinationLine(result))

        val noList = draftDestinations(
            purchaseDraft(existing = false, enabled = false), lists, calendarAvailable = true
        )
        assertEquals(ExistingList("home", "Home"), noList[0])
    }

    @Test
    fun `another list picked on the phone wins over a purchase that is on`() {
        val result = draftDestinations(
            purchaseDraft(existing = true), withPurchases, calendarAvailable = true, overrideListId = "errands"
        )
        assertEquals(ExistingList("errands", "Errands"), result[0])
        assertEquals("Goes to Errands", draftDestinationLine(result))
    }

    @Test
    fun `picking the Purchases list itself still reads as Purchases`() {
        val result = draftDestinations(
            purchaseDraft(existing = true), withPurchases, calendarAvailable = true, overrideListId = "purchases"
        )
        assertEquals("Goes to Purchases", draftDestinationLine(result))
    }
}
