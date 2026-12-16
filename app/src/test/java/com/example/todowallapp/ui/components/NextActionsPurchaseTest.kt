package com.example.todowallapp.ui.components

import com.example.todowallapp.data.model.Task
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextActionsPurchaseTest {

    private val none = emptyMap<String, Pair<Int, Int>>()

    @Test
    fun `a purchase is never the next action even when it is the most urgent`() {
        val overduePurchase = Task(id = "buy", title = "Brake pads", dueDate = LocalDate.now().minusDays(3))
        val plain = Task(id = "plain", title = "Sort the garage")

        val next = computeNextAction(listOf("Purchases" to overduePurchase, "Home" to plain), none)

        assertEquals("plain", next?.task?.id)
    }

    @Test
    fun `the purchases list title matches whatever its capitals and spacing`() {
        val buy = Task(id = "buy", title = "Oil")

        assertNull(computeNextAction(listOf(" purchases " to buy), none))
        assertEquals(emptyList<SpotlightTask>(), computeNextActions(listOf("PURCHASES" to buy), none, limit = 3))
    }

    @Test
    fun `purchases do not take a place in the list of several next actions`() {
        val tasks = listOf(
            "Purchases" to Task(id = "buy", title = "Oil", dueDate = LocalDate.now()),
            "Home" to Task(id = "a", title = "A"),
            "Home" to Task(id = "b", title = "B")
        )

        val next = computeNextActions(tasks, none, limit = 3)

        assertEquals(setOf("a", "b"), next.map { it.task.id }.toSet())
    }
}
