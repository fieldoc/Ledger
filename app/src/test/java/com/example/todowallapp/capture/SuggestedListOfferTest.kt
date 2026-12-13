package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.NewListOffer
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.ParsedVoiceTaskItem
import com.example.todowallapp.capture.repository.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class SuggestedListOfferTest {

    private fun item(
        title: String,
        suggested: String? = null,
        targetListId: String? = null,
        newListName: String? = null,
        sharedParentName: String? = null,
        startTime: LocalTime? = null,
    ) = ParsedVoiceTaskItem(
        title = title,
        dueDate = null,
        preferredTime = null,
        targetListId = targetListId,
        newListName = newListName,
        parentTaskId = null,
        confidence = 1f,
        duplicateOf = null,
        sharedParentName = sharedParentName,
        startTime = startTime,
        suggestedListName = suggested
    )

    private fun add(vararg items: ParsedVoiceTaskItem) =
        ParsedVoiceResponse(VoiceIntent.ADD, items.toList(), clarification = null, rawTranscript = "")

    private val lists = listOf(ExistingListRef("home", "Home"), ExistingListRef("work", "Work"))

    @Test
    fun `a group of three gets an offer that starts on`() {
        val result = decideNewListOffer(
            add(
                item("Buy tent", "Camping trip"),
                item("Pack stove", "camping trip"),
                item("Book site", "Camping Trip"),
                item("Call mom")
            ),
            lists
        )

        assertEquals(NewListOffer("Camping trip", enabled = true), result.newListOffer)
        assertEquals(
            listOf("Camping trip", "Camping trip", "Camping trip", null),
            result.tasks.map { it.suggestedListName }
        )
        assertEquals(result.newListOffer, result.visibleNewListOffer())
    }

    @Test
    fun `a group of two gets no offer and loses its hints`() {
        val result = decideNewListOffer(
            add(item("Buy tent", "Camping trip"), item("Pack stove", "Camping trip"), item("Call mom")),
            lists
        )

        assertNull(result.newListOffer)
        assertTrue(result.tasks.all { it.suggestedListName == null })
        assertTrue(result.tasks.all { it.targetListId == null })
    }

    @Test
    fun `a name matching an existing list routes there with no offer`() {
        val result = decideNewListOffer(
            add(item("Report", "work"), item("Slides", "Work"), item("Email Sam", "Work")),
            lists
        )

        assertNull(result.newListOffer)
        assertEquals(listOf("work", "work", "work"), result.tasks.map { it.targetListId })
        assertTrue(result.tasks.all { it.suggestedListName == null })
    }

    @Test
    fun `only the biggest group is offered`() {
        val result = decideNewListOffer(
            add(
                item("Paint", "Garage"),
                item("Shelves", "Garage"),
                item("Sweep", "Garage"),
                item("Tent", "Camping trip"),
                item("Stove", "Camping trip"),
                item("Site", "Camping trip"),
                item("Maps", "Camping trip")
            ),
            lists
        )

        assertEquals("Camping trip", result.newListOffer?.name)
        assertEquals(
            listOf(null, null, null, "Camping trip", "Camping trip", "Camping trip", "Camping trip"),
            result.tasks.map { it.suggestedListName }
        )
        // The smaller group is not routed anywhere: it falls back as it would today.
        assertTrue(result.tasks.all { it.targetListId == null })
    }

    @Test
    fun `non-ADD intents get nothing`() {
        for (intent in VoiceIntent.values().filter { it != VoiceIntent.ADD }) {
            val response = ParsedVoiceResponse(
                intent,
                List(3) { item("Task $it", "Camping trip") },
                clarification = null,
                rawTranscript = ""
            )

            val result = decideNewListOffer(response, lists)

            assertNull(result.newListOffer)
            assertTrue(result.tasks.all { it.suggestedListName == null })
        }
    }

    @Test
    fun `tasks Claude already placed, or asked a list for, never join a group`() {
        val result = decideNewListOffer(
            add(
                item("Tent", "Camping trip"),
                item("Stove", "Camping trip"),
                item("Site", "Camping trip", targetListId = "home"),
                item("Maps", "Camping trip", newListName = "Trips")
            ),
            lists
        )

        assertNull(result.newListOffer)
    }

    @Test
    fun `children of a grouped parent follow the parent`() {
        val result = decideNewListOffer(
            add(
                item("Pack the car", "Camping trip"),
                item("Sleeping bags", sharedParentName = "Pack the car"),
                item("Cooler", sharedParentName = "Pack the car"),
                item("Book site", "Camping trip")
            ),
            lists
        )

        assertEquals("Camping trip", result.newListOffer?.name)
        assertTrue(result.tasks.all { it.suggestedListName == "Camping trip" })
    }

    @Test
    fun `items with a clock time do not count toward the three`() {
        val result = decideNewListOffer(
            add(
                item("Tent", "Camping trip"),
                item("Stove", "Camping trip"),
                item("Pick up van", "Camping trip", startTime = LocalTime.of(9, 0))
            ),
            lists
        )

        assertNull(result.newListOffer)
    }

    @Test
    fun `applying an offer that is on names the new list on its tasks only`() {
        val decided = decideNewListOffer(
            add(
                item("Tent", "Camping trip"),
                item("Stove", "Camping trip"),
                item("Site", "Camping trip"),
                item("Call mom")
            ),
            lists
        )

        val applied = decided.withNewListOfferApplied()

        assertEquals(listOf("Camping trip", "Camping trip", "Camping trip", null), applied.tasks.map { it.newListName })
        assertNull(applied.newListOffer)
        assertTrue(applied.tasks.all { it.suggestedListName == null })
    }

    @Test
    fun `an offer switched off leaves the tasks as they were`() {
        val decided = decideNewListOffer(
            add(item("Tent", "Camping trip"), item("Stove", "Camping trip"), item("Site", "Camping trip")),
            lists
        )

        val toggled = decided.withNewListOfferToggled()
        val applied = toggled.withNewListOfferApplied()

        assertEquals(false, toggled.newListOffer?.enabled)
        assertTrue(applied.tasks.all { it.newListName == null && it.targetListId == null })
        assertEquals(true, toggled.withNewListOfferToggled().newListOffer?.enabled)
    }

    @Test
    fun `a draft put back with only unsaved tasks shows no offer`() {
        val decided = decideNewListOffer(
            add(item("Tent", "Camping trip"), item("Stove", "Camping trip"), item("Site", "Camping trip")),
            lists
        )
        val putBack = decided.copy(tasks = listOf(item("Stove", targetListId = "list-Camping trip")))

        assertNull(putBack.visibleNewListOffer())
        assertEquals(putBack, putBack.withNewListOfferToggled())
    }
}
